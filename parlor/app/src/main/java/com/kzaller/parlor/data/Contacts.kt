package com.kzaller.parlor.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract.PhoneLookup
import android.telephony.PhoneNumberUtils
import java.util.Locale

data class Contact(val name: String, val photo: String?)

class Contacts(private val context: Context) {
    private val cache = HashMap<String, Contact>()

    fun forget() = synchronized(cache) { cache.clear() }

    fun lookup(address: String): Contact = synchronized(cache) {
        cache.getOrPut(address) { query(address) ?: Contact(pretty(address), null) }
    }

    private fun query(address: String): Contact? {
        if (context.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return null
        if (address.none { it.isDigit() }) return null
        val uri = Uri.withAppendedPath(PhoneLookup.CONTENT_FILTER_URI, Uri.encode(address))
        return runCatching {
            context.contentResolver.query(uri, arrayOf(PhoneLookup.DISPLAY_NAME, PhoneLookup.PHOTO_URI), null, null, null)?.use {
                if (it.moveToFirst() && !it.isNull(0)) Contact(it.getString(0), it.getString(1)) else null
            }
        }.getOrNull()
    }

    private fun pretty(address: String): String =
        PhoneNumberUtils.formatNumber(address, Locale.getDefault().country) ?: address
}
