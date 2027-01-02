package com.kzaller.parlor.notify

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.res.Resources
import android.graphics.drawable.Icon
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import com.kzaller.parlor.data.isStandIn
import androidx.core.app.NotificationCompat
import com.kzaller.parlor.data.Source

data class ParsedMessage(val sender: String?, val text: String, val at: Long, val fromMe: Boolean, val image: Uri?, val picture: Icon? = null)

data class ParsedNotification(
    /** Stable for a given chat, so later notifications land in the same place. */
    val chatKey: String,
    val title: String,
    val isGroup: Boolean,
    val avatar: Icon?,
    val messages: List<ParsedMessage>,
    /** Who it is from, as links to a number or a contact, if it says. */
    val links: List<String> = emptyList(),
)

/** What we need to answer a chat through the app that owns it. */
class ReplyHandle(
    val notificationKey: String,
    val action: PendingIntent?,
    val inputs: Array<RemoteInput>,
    val open: PendingIntent?,
    /** The owning app's id for this chat. */
    val chatId: String? = null,
) {
    /** Keys read "user|package|id|tag|uid". */
    val packageName: String? get() = notificationKey.split('|').getOrNull(1)?.takeIf { '.' in it }
}

object NotificationParser {
    private val countSuffix = Regex("""\s*\(\d+ (new )?messages?\)$""", RegexOption.IGNORE_CASE)
    private val ignoredCategories = setOf(
        Notification.CATEGORY_CALL, Notification.CATEGORY_SERVICE, Notification.CATEGORY_PROGRESS,
        Notification.CATEGORY_TRANSPORT, Notification.CATEGORY_MISSED_CALL,
    )

    /** What Android 15+ puts in place of texts it thinks hold a login code. */
    private val redacted: String? by lazy {
        val res = Resources.getSystem()
        val id = res.getIdentifier("redacted_notification_message", "string", "android")
        if (id != 0) res.getString(id) else null
    }

    fun parse(n: Notification, source: Source, postTime: Long): ParsedNotification? {
        if (n.flags and (Notification.FLAG_GROUP_SUMMARY or Notification.FLAG_ONGOING_EVENT or Notification.FLAG_FOREGROUND_SERVICE) != 0) return null
        if (n.category in ignoredCategories) return null

        val style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n)
        val extraTitle = n.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        val title = (style?.conversationTitle?.toString()?.takeIf { it.isNotBlank() } ?: extraTitle)
            ?.replace(countSuffix, "")?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val isGroup = style?.isGroupConversation == true || n.extras.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION)

        val messages = if (style != null) {
            val me = style.user
            (style.historicMessages + style.messages).mapNotNull { m ->
                val person = m.person
                // By convention a message with no sender is the phone's owner.
                val mine = person == null || (me.key != null && person.key == me.key)
                val image = m.dataUri?.takeIf { m.dataMimeType?.startsWith("image/") == true }
                val text = m.text?.toString().orEmpty()
                if (text.isBlank() && image == null) return@mapNotNull null
                ParsedMessage(if (mine) null else person?.name?.toString() ?: title, text, m.timestamp, mine, image)
            }
        } else {
            val text = (n.extras.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: n.extras.getCharSequence(Notification.EXTRA_TEXT))
                ?.toString()?.takeIf { it.isNotBlank() } ?: return null
            listOf(ParsedMessage(title, text, n.`when`.takeIf { it > 0 } ?: postTime, false, null))
        }.filter { it.text != redacted }.toMutableList()
        if (messages.isEmpty()) return null
        // A big picture belongs to the newest message.
        val last = messages.last()
        if (last.image == null && (style == null || isStandIn(last.text))) picture(n)?.let { messages[messages.lastIndex] = last.copy(picture = it) }

        // Texts are matched to the phone's own threads by name; elsewhere the app's own id is best.
        val chatKey = n.shortcutId?.takeIf { source != Source.TEXTS } ?: title
        val avatar = n.getLargeIcon()
            ?: style?.messages?.lastOrNull { it.person?.icon != null }?.person?.icon?.takeIf { !isGroup }?.let { runCatching { it.toIcon(null) }.getOrNull() }
        val links = if (isGroup) emptyList() else style?.messages.orEmpty().mapNotNull { it.person }.filter { it.key == null || it.key != style?.user?.key }.mapNotNull { it.uri }.distinct()
        return ParsedNotification(chatKey, title, isGroup, avatar, messages, links)
    }

    @Suppress("DEPRECATION")
    private fun picture(n: Notification): Icon? =
        (if (Build.VERSION.SDK_INT >= 31) n.extras.getParcelable<Icon>(Notification.EXTRA_PICTURE_ICON) else null)
            ?: (n.extras.get(Notification.EXTRA_PICTURE) as? Bitmap)?.let(Icon::createWithBitmap)

    fun replyHandle(key: String, n: Notification): ReplyHandle {
        val actions = n.actions.orEmpty().toList() + Notification.WearableExtender(n).actions
        val repliable = actions.filter { a -> a.remoteInputs.orEmpty().any { it.allowFreeFormInput } && a.actionIntent != null }
        val action = repliable.firstOrNull { it.semanticAction == Notification.Action.SEMANTIC_ACTION_REPLY } ?: repliable.firstOrNull()
        return ReplyHandle(key, action?.actionIntent, action?.remoteInputs ?: emptyArray(), n.contentIntent, n.shortcutId)
    }
}
