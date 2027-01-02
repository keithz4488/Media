package com.kzaller.parlor.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.util.Log
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.PhoneLookup

data class Contact(val name: String, val photo: String?)

class Contacts(private val context: Context) {
    private val cache = HashMap<String, Contact>()

    fun forget() = synchronized(cache) { cache.clear() }

    fun lookup(address: String): Contact = synchronized(cache) {
        cache.getOrPut(address) { query(address) ?: Contact(prettyNumber(address), null) }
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

    /**
     * The numbers of whoever a notification is about: [links] are what it says of them, a number or a contact.
     * Failing that, by [name], if just one contact has it.
     */
    fun numbers(name: String, links: List<String>): List<String> {
        val uris = links.map(Uri::parse)
        uris.filter { it.scheme == "tel" || it.scheme == "sms" || it.scheme == "smsto" }.mapNotNull { it.schemeSpecificPart }.ifEmpty { null }?.let { return it }
        typedNumber(name)?.let { return listOf(it) }
        if (context.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return emptyList()
        return runCatching {
            val ids = uris.filter { it.authority == ContactsContract.AUTHORITY }.mapNotNull { uri ->
                context.contentResolver.query(uri, arrayOf(ContactsContract.Contacts._ID), null, null, null)?.use { if (it.moveToFirst()) it.getLong(0) else null }
            }.toSet()
            val found = HashMap<Long, MutableList<String>>()
            context.contentResolver.query(Phone.CONTENT_URI, arrayOf(Phone.CONTACT_ID, Phone.DISPLAY_NAME_PRIMARY, Phone.NUMBER), null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    if (if (ids.isEmpty()) plain(c.getString(1).orEmpty()) == plain(name) else id in ids) c.getString(2)?.let { found.getOrPut(id) { mutableListOf() } += it }
                }
            }
            found.values.singleOrNull().orEmpty()
        }.onFailure { Log.w("Parlor", "Could not look up a contact", it) }.getOrDefault(emptyList())
    }

    /** Every number in the phone's contacts, by name. */
    fun people(): List<Person> {
        if (context.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return emptyList()
        val columns = arrayOf(Phone.DISPLAY_NAME_PRIMARY, Phone.NUMBER, Phone.NORMALIZED_NUMBER, Phone.TYPE, Phone.LABEL, Phone.PHOTO_THUMBNAIL_URI)
        val found = ArrayList<Person>()
        // The same number often comes from two accounts, written differently.
        val seen = HashSet<Pair<String, String>>()
        runCatching {
            context.contentResolver.query(Phone.CONTENT_URI, columns, null, null, Phone.SORT_KEY_PRIMARY)?.use { c ->
                while (c.moveToNext()) {
                    val number = c.getString(1)?.takeIf { it.any(Char::isDigit) } ?: continue
                    val name = c.getString(0)?.takeIf(String::isNotBlank) ?: prettyNumber(number)
                    // Both, since not every copy has the full form.
                    val new = listOfNotNull(c.getString(2), number.filter(Char::isDigit)).map { seen.add(name to it) }
                    if (false in new) continue
                    val kind = Phone.getTypeLabel(context.resources, c.getInt(3), c.getString(4))?.toString()
                    found += Person(name, number, kind, c.getString(5))
                }
            }
        }.onFailure { Log.w("Parlor", "Could not read contacts", it) }
        return found
    }
}
