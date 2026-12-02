package cz.hairmony.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.provider.ContactsContract
import androidx.activity.result.contract.ActivityResultContract

data class PickedContact(val name: String, val phone: String, val lookupKey: String?)

/**
 * Výběr telefonního čísla z Kontaktů (Google Kontakty v telefonu).
 * Nepotřebuje oprávnění ke čtení všech kontaktů, aplikace vidí jen vybrané číslo.
 */
class PickPhoneContact : ActivityResultContract<Unit, PickedContact?>() {
    private var context: Context? = null

    override fun createIntent(context: Context, input: Unit): Intent {
        this.context = context.applicationContext
        return Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI)
    }

    override fun parseResult(resultCode: Int, intent: Intent?): PickedContact? {
        val uri = intent?.data ?: return null
        if (resultCode != Activity.RESULT_OK) return null
        val ctx = context ?: return null
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER,
            ContactsContract.CommonDataKinds.Phone.LOOKUP_KEY,
        )
        return ctx.contentResolver.query(uri, projection, null, null, null)?.use { c ->
            if (!c.moveToFirst()) null else PickedContact(
                name = c.getString(0) ?: "",
                phone = c.getString(1) ?: "",
                lookupKey = c.getString(2),
            )
        }
    }
}

/** Otevře Kontakty s předvyplněnou novou klientkou. */
fun newContactIntent(name: String, phone: String): Intent =
    Intent(ContactsContract.Intents.Insert.ACTION).apply {
        type = ContactsContract.RawContacts.CONTENT_TYPE
        putExtra(ContactsContract.Intents.Insert.NAME, name)
        putExtra(ContactsContract.Intents.Insert.PHONE, phone)
    }
