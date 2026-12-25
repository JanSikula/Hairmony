package cz.hairmony.print

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import cz.hairmony.core.EscPosSender
import cz.hairmony.core.MonoImage
import cz.hairmony.core.PrintException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

/** Spárované zařízení, které jde vybrat jako tiskárnu. */
data class PrinterDevice(val address: String, val name: String, val looksLikePrinter: Boolean)

/** Otevřené spojení s tiskárnou. */
interface PrinterLink : Closeable {
    val input: InputStream
    val output: OutputStream
}

/** Spojení s tiskárnou, v testech nahrazené. */
interface PrinterBluetooth {
    val permitted: Boolean
    val enabled: Boolean
    fun paired(): List<PrinterDevice>

    @Throws(IOException::class)
    fun connect(address: String): PrinterLink
}

/**
 * Přímý tisk na Bluetooth tiskárně. Vybraná tiskárna platí jen pro tento telefon, protože spárovaná je taky jen s ním.
 * Proto se nezálohuje ani nesynchronizuje (viz `res/xml/zaloha_*.xml`).
 */
class ReceiptPrinter(
    context: Context,
    private val bluetooth: PrinterBluetooth = AndroidPrinterBluetooth(context),
    private val sender: EscPosSender = EscPosSender(),
    prefs: String = PREFS,
) {
    private val p = context.getSharedPreferences(prefs, Context.MODE_PRIVATE)

    // Rozběhnutý tisk se dokončí, i když se mezitím zavře okno.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val oneAtATime = Mutex()

    private val chosenState = MutableStateFlow(
        p.getString("address", null)?.let { PrinterDevice(it, p.getString("name", null) ?: it, true) },
    )

    /** Vybraná tiskárna, null = žádná a účtenka se tiskne jen přes systém. */
    val chosen: StateFlow<PrinterDevice?> = chosenState.asStateFlow()

    val permitted: Boolean get() = bluetooth.permitted
    val enabled: Boolean get() = bluetooth.enabled

    fun choose(device: PrinterDevice?) {
        p.edit().putString("address", device?.address).putString("name", device?.name).apply()
        chosenState.value = device
    }

    /** Spárovaná zařízení, tiskárny první. */
    fun paired(): List<PrinterDevice> =
        if (!permitted) emptyList() else bluetooth.paired().sortedWith(compareBy({ !it.looksLikePrinter }, { it.name.lowercase() }))

    /** Vytiskne obrázek. Při neúspěchu vyhodí [PrintException] s textem pro uživatelku. */
    suspend fun print(image: () -> MonoImage) {
        scope.async { oneAtATime.withLock { printNow(image()) } }.await()
    }

    private fun printNow(image: MonoImage) {
        val printer = chosen.value ?: throw PrintException("Tiskárna není vybraná. Vyberte ji v Nastavení → Tiskárna účtenek.")
        if (!permitted) throw PrintException("Chybí povolení Zařízení v okolí. Povolte ho v Nastavení → Tiskárna účtenek.")
        if (!enabled) throw PrintException("V telefonu je vypnuté Bluetooth. Zapněte ho a zkuste to znovu.")
        val link = try {
            bluetooth.connect(printer.address)
        } catch (e: IOException) {
            throw PrintException("Tiskárna ${printer.name} neodpovídá. Zkontrolujte, že je zapnutá, nabitá a blízko telefonu.", e)
        }
        // Zaseknuté spojení by drželo tisk navždy, zavření ho ukončí chybou.
        val guard = scope.launch {
            delay(MAX_PRINT_MS)
            runCatching { link.close() }
        }
        try {
            sender.send(link.output, link.input, image)
        } finally {
            guard.cancel()
            runCatching { link.close() }
        }
    }

    companion object {
        const val PREFS = "printer"
        private const val MAX_PRINT_MS = 60_000L
    }
}

/** Klasické Bluetooth se sériovým profilem (SPP), jaké mají 58mm pokladní tiskárny. */
@SuppressLint("MissingPermission") // Oprávnění hlídá [ReceiptPrinter] přes [permitted].
class AndroidPrinterBluetooth(private val context: Context) : PrinterBluetooth {
    private val adapter get() = context.getSystemService(BluetoothManager::class.java)?.adapter

    override val permitted: Boolean
        get() = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    override val enabled: Boolean get() = adapter?.isEnabled == true

    override fun paired(): List<PrinterDevice> = adapter?.bondedDevices.orEmpty()
        // Čistě BLE zařízení (hodinky, náramky) sériový profil nemají.
        .filter { it.type != BluetoothDevice.DEVICE_TYPE_LE }
        .map {
            PrinterDevice(
                it.address,
                it.name ?: it.address,
                it.bluetoothClass?.majorDeviceClass == BluetoothClass.Device.Major.IMAGING,
            )
        }

    override fun connect(address: String): PrinterLink {
        val device = adapter?.getRemoteDevice(address) ?: throw IOException("Telefon nemá Bluetooth")
        // Některé levné tiskárny šifrované spojení odmítnou, proto druhý pokus bez něj.
        val socket = try {
            open(device.createRfcommSocketToServiceRecord(SPP))
        } catch (_: IOException) {
            open(device.createInsecureRfcommSocketToServiceRecord(SPP))
        }
        return object : PrinterLink {
            override val input = socket.inputStream
            override val output = socket.outputStream
            override fun close() = socket.close()
        }
    }

    private fun open(socket: BluetoothSocket): BluetoothSocket = try {
        socket.connect()
        socket
    } catch (e: IOException) {
        runCatching { socket.close() }
        throw e
    }

    private companion object {
        val SPP: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    }
}
