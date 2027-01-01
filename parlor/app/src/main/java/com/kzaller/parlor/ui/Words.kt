package com.kzaller.parlor.ui

import android.util.Patterns
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import java.text.BreakIterator

private val linkStyle = TextLinkStyles(SpanStyle(textDecoration = TextDecoration.Underline))

internal fun linked(text: String): AnnotatedString = linked(AnnotatedString(text))

private fun linked(text: AnnotatedString): AnnotatedString = buildAnnotatedString {
    append(text)
    val m = Patterns.WEB_URL.matcher(text)
    while (m.find()) {
        // Skip the domain half of an email address.
        if (m.start() > 0 && text[m.start() - 1] == '@') continue
        val url = m.group()
        // Android counts "kiss.\uD83D\uDE18" as an address.
        val ending = url.substringBefore('/').substringBefore('?').substringBefore(':').substringAfterLast('.')
        if ("://" !in url && !ending.all { it.isLetterOrDigit() }) continue
        // A link inside a spoiler stays covered.
        if (text.getLinkAnnotations(m.start(), m.end()).isNotEmpty()) continue
        val full = if (url.contains("://")) url else "https://$url"
        addLink(LinkAnnotation.Url(full, linkStyle), m.start(), m.end())
    }
}

// Code first, so that nothing inside it is read as anything else. Addresses are left whole.
private val marks = Regex(
    "```(?:[a-z0-9+#-]*\\n)?(.+?)```|`([^`\\n]+)`|(https?://\\S+)|\\|\\|(.+?)\\|\\||\\*\\*(.+?)\\*\\*|__(.+?)__|~~(.+?)~~" +
        "|(?<![*\\w])\\*(?![*\\s])([^*]+?)(?<!\\s)\\*(?![*\\w])|(?<!\\w)_(?![_\\s])([^_]+?)(?<!\\s)_(?!\\w)|<a?(:\\w+:)\\d+>",
    RegexOption.DOT_MATCHES_ALL,
)
private val codeStyle = SpanStyle(fontFamily = FontFamily.Monospace)
private val styles = mapOf(
    5 to SpanStyle(fontWeight = FontWeight.Bold), 6 to SpanStyle(textDecoration = TextDecoration.Underline),
    7 to SpanStyle(textDecoration = TextDecoration.LineThrough), 8 to SpanStyle(fontStyle = FontStyle.Italic), 9 to SpanStyle(fontStyle = FontStyle.Italic),
)

/** Discord's formatting. [onReveal] is null once its spoilers may be seen. */
internal fun discord(text: String, ink: Color, onReveal: (() -> Unit)?): AnnotatedString = linked(marked(text, ink, onReveal))

private fun marked(text: String, ink: Color, onReveal: (() -> Unit)?): AnnotatedString = buildAnnotatedString {
    var at = 0
    for (m in marks.findAll(text)) {
        append(text, at, m.range.first)
        at = m.range.last + 1
        val kind = (1..10).first { m.groups[it] != null }
        val inner = m.groupValues[kind]
        val start = length
        when (kind) {
            1, 2 -> { append(inner.trim('\n')); addStyle(codeStyle, start, length) }
            3, 10 -> append(inner)
            4 -> {
                if (onReveal == null) append(marked(inner, ink, null))
                else {
                    append(inner)
                    addLink(LinkAnnotation.Clickable("spoiler", TextLinkStyles(SpanStyle(color = Color.Transparent, background = ink.copy(alpha = 0.85f)))) { onReveal() }, start, length)
                }
            }
            else -> { append(marked(inner, ink, onReveal)); addStyle(styles.getValue(kind), start, length) }
        }
    }
    append(text, at, text.length)
}

private val emojiOnly = Regex("[\\p{So}\\p{Sk}\\p{Cs}\\u200D\\uFE0F\\u20E3\\x{1F000}-\\x{1FAFF}\\x{E0020}-\\x{E007F}\\s]+")

/** One to three emoji and nothing else, which every messaging app draws large. */
internal fun justEmoji(text: String): Boolean {
    if (text.isBlank() || text.length > 48 || !emojiOnly.matches(text)) return false
    val it = BreakIterator.getCharacterInstance().apply { setText(text.filterNot(Char::isWhitespace)) }
    var n = 0
    while (it.next() != BreakIterator.DONE) n++
    return n <= 3
}
