package cz.hairmony.sync

import android.accounts.Account
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.GoogleAuthUtil
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Tasks
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import java.io.IOException
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** Chyba s českým vysvětlením pro uživatele. Opakovat pokus nepomůže. */
open class SyncException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** Google chce souhlas uživatele, [intent] ukáže jeho okno. */
class ConsentNeededException(val intent: PendingIntent?) : SyncException("Je potřeba znovu potvrdit přihlášení ke Googlu")

/** Přístup ke Google Disku. */
interface TokenSource {
    suspend fun token(): String

    /** Zahodí token, který Google odmítl, aby se příště vydal nový. */
    suspend fun invalidate(token: String)
}

/**
 * Přihlášení přes služby Google v telefonu. Google aplikaci pozná podle názvu balíčku a podpisu (klient typu
 * Android v Google Cloud), v aplikaci tedy není žádný klíč. Povolená je jen vlastní složka aplikace na Disku.
 */
class GoogleAuth(private val context: Context, private val device: DeviceStore) : TokenSource {

    override suspend fun token(): String {
        val request = AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(SCOPE))).apply {
            device.account?.let { setAccount(Account(it, "com.google")) }
        }.build()
        val result = try {
            runInterruptible(Dispatchers.IO) {
                Tasks.await(Identity.getAuthorizationClient(context).authorize(request), 30, TimeUnit.SECONDS)
            }
        } catch (e: ExecutionException) {
            throw explain(e.cause ?: e)
        } catch (e: TimeoutException) {
            throw IOException("Google neodpovídá", e)
        }
        if (result.hasResolution()) throw ConsentNeededException(result.pendingIntent)
        return result.accessToken ?: throw ConsentNeededException(null)
    }

    override suspend fun invalidate(token: String) {
        runInterruptible(Dispatchers.IO) { runCatching { GoogleAuthUtil.clearToken(context, token) } }
    }

    /** Výsledek okna se souhlasem. Vyhodí vysvětlení, když souhlas nepřišel. */
    fun finish(data: Intent?) {
        val result: AuthorizationResult = try {
            Identity.getAuthorizationClient(context).getAuthorizationResultFromIntent(data)
        } catch (e: ApiException) {
            throw explain(e)
        }
        if (result.accessToken == null) throw SyncException("Přístup ke Google Disku nebyl povolen")
    }

    private fun explain(e: Throwable): Exception = when ((e as? ApiException)?.statusCode) {
        null -> IOException(e.message ?: "Google neodpovídá", e)
        CommonStatusCodes.NETWORK_ERROR, CommonStatusCodes.TIMEOUT, CommonStatusCodes.INTERNAL_ERROR ->
            IOException("Není připojení ke Googlu", e)
        CommonStatusCodes.CANCELED -> SyncException("Přihlášení bylo zrušeno", e)
        CommonStatusCodes.DEVELOPER_ERROR ->
            SyncException("Google aplikaci nezná. Není dokončené nastavení v Google Cloud (klient typu Android).", e)
        else -> SyncException("Přihlášení ke Googlu se nepovedlo (${e.message})", e)
    }

    companion object {
        /** Jen vlastní složka aplikace, ostatní soubory na Disku aplikace nevidí. */
        const val SCOPE = "https://www.googleapis.com/auth/drive.appdata"
    }
}
