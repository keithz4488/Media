package com.kzaller.parlor.data

import android.telephony.PhoneNumberUtils
import java.text.Normalizer
import java.util.Locale

/** Someone who can be texted. A contact with two numbers is two of these. */
data class Person(
    val name: String,
    val number: String,
    /** "Mobile", "Work". */
    val kind: String? = null,
    val photo: String? = null,
    /** The chat you already have with them. */
    val chat: String? = null,
) {
    private val words = plain(name).split(' ', '-', '.', '(', ')').filter { it.isNotEmpty() }
    private val digits = number.filter(Char::isDigit)

    /** What they are filed under in a list. */
    val letter: String = plain(name).firstOrNull()?.takeIf { it.isLetter() }?.uppercase() ?: "#"

    /** By the start of any of their names, in any order, or by any part of the number. */
    fun matches(query: String): Boolean {
        val wanted = plain(query).split(' ').filter { it.isNotEmpty() }
        if (wanted.isEmpty()) return true
        if (wanted.all { w -> words.any { it.startsWith(w) } }) return true
        val typed = query.filter(Char::isDigit).removePrefix(if (query.trim().startsWith("+1")) "1" else "")
        return typed.length >= 2 && query.none(Char::isLetter) && typed in digits
    }
}

private val accents = Regex("\\p{M}+")

/** Lower case and without accents, so "jose" finds José. */
internal fun plain(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD).replace(accents, "").lowercase().trim()

// The replacement for this needs Android 12.
@Suppress("DEPRECATION")
fun sameNumber(a: String, b: String) = PhoneNumberUtils.compare(a, b)

/** Stricter: the check above is content with the last seven digits, which two area codes can share. */
fun sameLine(a: String, b: String): Boolean {
    val (x, y) = listOf(a, b).map { it.filter(Char::isDigit).takeLast(10) }
    return sameNumber(a, b) && (x.length < 10 || y.length < 10 || x == y)
}

fun prettyNumber(number: String): String = PhoneNumberUtils.formatNumber(number, Locale.getDefault().country) ?: number

/** [typed] if it can be texted as it stands: a phone number, or a short code such as a bank's. */
fun typedNumber(typed: String): String? {
    val s = typed.trim()
    val digits = s.count(Char::isDigit)
    return s.takeIf { digits in 3..15 && Regex("""\+?[\d\s().\-]+""").matches(it) }?.let { if (it.startsWith("+")) "+" else "" }?.plus(s.filter(Char::isDigit))
}

/** Everyone a new message can go to. */
class Everyone(
    /** By name. */
    val people: List<Person> = emptyList(),
    /** Whoever you texted with last, newest first. */
    val recent: List<Person> = emptyList(),
    /** Every chat, newest first, for sending something into one. */
    val chats: List<Conversation> = emptyList(),
) {
    /** Recent people first, and nobody twice. */
    fun find(query: String): List<Person> = (recent + people).filter { it.matches(query) }.distinctBy { it.name to it.number.filter(Char::isDigit) }
}

fun everyone(contacts: List<Person>, chats: List<Conversation>): Everyone {
    val texting = chats.filter { it.source == Source.TEXTS && !it.isGroup && it.address != null && !isRcsGroup(it.address) }
    val people = contacts.toMutableList()
    val recent = texting.mapNotNull { c ->
        val i = people.indexOfFirst { sameNumber(it.number, c.address!!) }
        if (i >= 0) people[i].copy(name = c.nickname ?: people[i].name, chat = c.id).also { people[i] = it }
        // Codes and lettered senders are not people.
        else if (c.address!!.none(Char::isLetter) && c.address.count(Char::isDigit) >= 7) Person(c.name, c.address, photo = c.avatar, chat = c.id)
        else null
    }.distinctBy { it.name to it.number }
    return Everyone(people, recent, chats)
}
