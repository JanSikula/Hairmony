package cz.hairmony.data

import android.Manifest
import android.content.ContentProviderOperation
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import androidx.core.content.ContextCompat

/**
 * Uloží novou klientku do Google Kontaktů v telefonu. Kontakt se založí v Google účtu
 * vybraného kalendáře, takže se sám synchronizuje do contacts.google.com.
 */
class ContactsWriter(private val context: Context) {

    fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CONTACTS) == PackageManager.PERMISSION_GRANTED

    /** Vrací chybu, nebo null při úspěchu. [googleAccount] je e-mail Google účtu, null = účet telefonu. */
    fun insert(name: String, phone: String, googleAccount: String?): String? {
        if (!hasPermission()) return "aplikace nemá povolení zapisovat do kontaktů"
        val account = googleAccount?.takeIf { it.contains("@") }
        val ops = arrayListOf(
            ContentProviderOperation.newInsert(ContactsContract.RawContacts.CONTENT_URI)
                .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, if (account != null) "com.google" else null)
                .withValue(ContactsContract.RawContacts.ACCOUNT_NAME, account)
                .build(),
            ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE)
                .withValue(ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, name)
                .build(),
        )
        if (phone.isNotBlank()) {
            ops += ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE)
                .withValue(ContactsContract.CommonDataKinds.Phone.NUMBER, phone)
                .withValue(ContactsContract.CommonDataKinds.Phone.TYPE, ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE)
                .build()
        }
        return runCatching { context.contentResolver.applyBatch(ContactsContract.AUTHORITY, ops) }
            .exceptionOrNull()?.let { it.message ?: "kontakt se nepodařilo uložit" }
    }
}
