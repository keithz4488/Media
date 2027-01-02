package com.kzaller.parlor

import com.kzaller.parlor.data.Route
import android.content.ClipData
import android.content.ClipboardManager
import com.kzaller.parlor.ui.DiscordActions
import androidx.lifecycle.lifecycleScope
import com.kzaller.parlor.data.Message
import com.kzaller.parlor.data.Part
import com.kzaller.parlor.data.parts
import com.kzaller.parlor.ui.LaterActions
import com.kzaller.parlor.data.Replies
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import android.Manifest
import android.app.ActivityOptions
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.provider.Telephony
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.IntentCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kzaller.parlor.data.Conversation
import com.kzaller.parlor.data.Source
import com.kzaller.parlor.data.isRcsGroup
import com.kzaller.parlor.notify.Alerts
import com.kzaller.parlor.notify.ParlorListenerService
import com.kzaller.parlor.ui.ChatActions
import com.kzaller.parlor.ui.ChatScreen
import com.kzaller.parlor.ui.ChatState
import com.kzaller.parlor.ui.Composing
import com.kzaller.parlor.ui.InboxActions
import com.kzaller.parlor.ui.InboxScreen
import com.kzaller.parlor.ui.LocalRoom
import com.kzaller.parlor.ui.NewMessageActions
import com.kzaller.parlor.ui.NewMessageScreen
import com.kzaller.parlor.ui.LocalPlay
import com.kzaller.parlor.ui.Play
import com.kzaller.parlor.ui.ParlorTheme
import com.kzaller.parlor.ui.ParlorViewModel
import com.kzaller.parlor.ui.SetupActions
import com.kzaller.parlor.ui.SetupScreen
import com.kzaller.parlor.ui.SetupState

class MainActivity : ComponentActivity() {
    private val vm: ParlorViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // A share is for once: not again after Android has restarted us.
        if (savedInstanceState == null || intent.action != Intent.ACTION_SEND) openFrom(intent)
        setContent {
            val theme by vm.prefs.theme.collectAsStateWithLifecycle()
            val extras by vm.prefs.extras.collectAsStateWithLifecycle()
            val best by vm.prefs.best.collectAsStateWithLifecycle()
            ParlorTheme(theme = theme) { CompositionLocalProvider(LocalPlay provides remember(extras, best) { Play(extras, best, vm.prefs::scored) }) { Root() } }
        }
    }

    override fun onStart() {
        super.onStart()
        vm.discord.live(true)
        // Perhaps just back from allowing it.
        if (vm.discord.state.value.run { invite != null && server != null && !canReact }) vm.discord.check()
    }

    override fun onStop() {
        vm.discord.live(false)
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openFrom(intent)
    }

    /** From one of our own alerts. Used once, so turning the phone does not open it again. */
    private fun openFrom(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND) return takeShare(intent)
        val chat = intent?.getStringExtra(Alerts.CHAT) ?: return
        intent.removeExtra(Alerts.CHAT)
        settings = false
        vm.open(chat)
    }

    /** Something shared from another app: pick who gets it. */
    private fun takeShare(intent: Intent) {
        // Reopened from the recent apps list, which repeats the whole intent.
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        // Only from the other app's own provider. A plain path could name one of our private files.
        val file = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)?.takeIf { it.scheme == "content" }
        val text = (intent.getCharSequenceExtra(Intent.EXTRA_TEXT) ?: intent.getCharSequenceExtra(Intent.EXTRA_SUBJECT))?.toString().orEmpty()
        intent.action = Intent.ACTION_MAIN
        if (file == null && text.isBlank()) return
        settings = false
        vm.compose(text, file)
    }

    private var settings by mutableStateOf(false)

    @Composable
    private fun Root() {
        val onboarded by vm.prefs.onboarded.collectAsStateWithLifecycle()
        val sources by vm.prefs.sources.collectAsStateWithLifecycle()
        val clearOriginals by vm.prefs.clearOriginals.collectAsStateWithLifecycle()
        val theme by vm.prefs.theme.collectAsStateWithLifecycle()
        val alerts by vm.prefs.alerts.collectAsStateWithLifecycle()
        val hideOriginals by vm.prefs.hideOriginals.collectAsStateWithLifecycle()
        val discord by vm.discord.state.collectAsStateWithLifecycle()
        val history by vm.history.state.collectAsStateWithLifecycle()
        var alertsAllowed by remember { mutableStateOf(alertsAllowed()) }
        var texts by remember { mutableStateOf(textsAllowed()) }
        var notifications by remember { mutableStateOf(notificationsAllowed()) }
        LifecycleResumeEffect(Unit) {
            val had = texts
            texts = textsAllowed()
            notifications = notificationsAllowed()
            alertsAllowed = alertsAllowed()
            if (texts && !had) vm.permissionsChanged()
            onPauseOrDispose { }
        }
        val askTexts = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
            texts = textsAllowed()
            if (texts) vm.permissionsChanged()
            // Android stops showing the prompt after two refusals; App info is then the only way.
            else if (results.keys.any { results[it] == false && !shouldShowRequestPermissionRationale(it) }) openAppInfo()
        }
        val askAlerts = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
            alertsAllowed = alertsAllowed()
            if (ok) vm.prefs.setAlerts(true)
            else if (Build.VERSION.SDK_INT < 33 || !shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)) openAlertSettings()
        }
        val pickHistory = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { vm.importHistory(it) }

        if (!onboarded || settings) {
            BackHandler(settings) { settings = false }
            SetupScreen(
                SetupState(!onboarded, texts, notifications, sources, clearOriginals, theme, alertsAllowed, alerts, hideOriginals, history, LocalPlay.current.on, discord),
                SetupActions(
                    done = { if (onboarded) settings = false else vm.prefs.finishOnboarding() },
                    allowTexts = { askTexts.launch(textPermissions) },
                    allowNotifications = ::openNotificationAccess,
                    appInfo = ::openAppInfo,
                    setSource = vm::setSource,
                    setClearOriginals = vm.prefs::setClearOriginals,
                    forget = { vm.forgetEverything() },
                    setTheme = vm.prefs::setTheme,
                    allowAlerts = { if (Build.VERSION.SDK_INT >= 33) askAlerts.launch(Manifest.permission.POST_NOTIFICATIONS) else openAlertSettings() },
                    setAlerts = vm.prefs::setAlerts,
                    setHideOriginals = vm.prefs::setHideOriginals, setExtras = vm.prefs::setExtras,
                    testAlert = { vm.testAlert(); Toast.makeText(this, "Coming in 5 seconds", Toast.LENGTH_SHORT).show() },
                    autoInfo = { launch { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", "com.google.android.projection.gearhead", null))) } },
                    pickHistory = { launch { pickHistory.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/json", "application/octet-stream")) } },
                    discord = DiscordActions(
                        connect = { vm.discord.connect(it) }, disconnect = { vm.discord.disconnect() }, check = { vm.discord.check() },
                        choose = { vm.discord.choose(it) }, setRoom = { id, on -> vm.discord.setRoom(id, on) }, setRooms = { vm.discord.setRooms(it) }, setOnly = vm::setOnlyServer,
                        open = { launch { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(it))) } },
                    ),
                    dismissHistory = { vm.history.dismiss() },
                ),
            )
            return
        }

        val inbox by vm.inbox.collectAsStateWithLifecycle()
        val openId by vm.openChat.collectAsStateWithLifecycle()
        LifecycleResumeEffect(openId) {
            vm.watching(openId)
            onPauseOrDispose { vm.watching(null) }
        }
        val chat by vm.chat.collectAsStateWithLifecycle()
        val inboxActions = InboxActions(
            open = vm::open, query = vm::setQuery, showArchived = vm::setShowArchived,
            favorite = { id, on -> vm.setPinned(id, on) }, archive = { id, on -> vm.setArchived(id, on) },
            markRead = { vm.markRead(it) }, markUnread = { vm.markUnread(it) }, mute = { id, until -> vm.mute(id, until) },
            rename = { id, name -> vm.rename(id, name) }, delete = { vm.deleteChat(it) }, settings = { settings = true },
            newText = if (texts && Source.TEXTS in sources) ({ vm.compose() }) else null,
        )
        val composing by vm.composing.collectAsStateWithLifecycle()
        // Stays up until the chosen chat is ready to take its place.
        val ready = chat?.takeIf { it.conversation.id == openId }
        LaunchedEffect(ready?.conversation?.id) { if (ready != null) vm.doneComposing() }
        val newMessage = @Composable { c: Composing ->
            NewMessageScreen(c.shared, NewMessageActions(
                back = vm::doneComposing, load = vm::everyone, chat = vm::startIn,
                start = if (texts && Source.TEXTS in sources) ({ vm.start(it) }) else null,
            ))
        }
        // Keeps your tab and place in the list while a chat is open, and when the phone folds.
        val kept = rememberSaveableStateHolder()
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val wide = maxWidth
            if (wide >= 600.dp) Row {
                // Unfolded: list and conversation side by side.
                BackHandler(openId != null) { vm.open(null) }
                Box(Modifier.width(if (wide >= 840.dp) 400.dp else wide * 0.44f).fillMaxHeight()) {
                    kept.SaveableStateProvider("inbox") { InboxScreen(inbox, inboxActions, openId) }
                }
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    val new = composing.takeIf { ready == null }
                    if (new != null) kept.SaveableStateProvider("new ${new.id}") { newMessage(new) }
                    else chat?.let { Chat(it, sideBySide = true) } ?: Box(Modifier.fillMaxSize().background(LocalRoom.current.raised), contentAlignment = Alignment.Center) {
                        Text("Pick a chat", style = MaterialTheme.typography.headlineSmall, color = LocalRoom.current.quiet)
                    }
                }
            } else {
                // Keeps drawing the chat while it slides away, after it has been closed.
                val shown: Any? = ready ?: composing
                AnimatedContent(
                    shown, contentKey = { (it as? ChatState)?.conversation?.id ?: (it as? Composing)?.id }, label = "chat",
                    transitionSpec = {
                        val move = spring<androidx.compose.ui.unit.IntOffset>(0.9f, Spring.StiffnessMediumLow)
                        if (targetState != null) (slideInHorizontally(move) { it } togetherWith slideOutHorizontally(move) { -it / 4 } + fadeOut())
                        else (slideInHorizontally(move) { -it / 4 } + fadeIn() togetherWith slideOutHorizontally(move) { it })
                            .apply { targetContentZIndex = -1f }
                    },
                ) { state ->
                    when (state) {
                        is Composing -> kept.SaveableStateProvider("new ${state.id}") { newMessage(state) }
                        is ChatState -> {
                            BackHandler { vm.open(null) }
                            Chat(state, sideBySide = false)
                        }
                        else -> kept.SaveableStateProvider("inbox") { InboxScreen(inbox, inboxActions) }
                    }
                }
            }
        }
    }

    @Composable
    private fun Chat(state: ChatState, sideBySide: Boolean) {
        val id = state.conversation.id
        val discord by vm.discord.state.collectAsStateWithLifecycle()
        key(id) {
            val mic = remember { if (packageManager.hasSystemFeature(PackageManager.FEATURE_MICROPHONE)) vm.mic(state.conversation) else null }
            ChatScreen(
                state,
                ChatActions(
                    back = if (sideBySide) null else ({ vm.open(null) }),
                    send = { if (state.route == Route.HAND_OVER) handOver(state.conversation, it, sideBySide) else vm.send(id, it) }, react = { m, emoji -> vm.react(id, m, emoji) }, attach = vm::attach,
                    sendFile = { text, file -> vm.sendFile(state.conversation, text, file)?.let { launch { startActivity(it) } } }, retry = { vm.retry(it) },
                    openOriginal = { openOriginal(state.conversation) }, openBeside = if (sideBySide) ({ openBeside(state.conversation) }) else null,
                    seen = { vm.markRead(id) }, favorite = { vm.setPinned(id, it) }, loadOlder = vm::loadOlder,
                    draft = { vm.saveDraft(id, it) }, carried = { vm.carriedTo(id) }, find = { vm.find(id, it) }, reach = { vm.reach(it) },
                    pictures = { vm.pictures(id) }, targets = { vm.targets(id) }, forward = { to, m -> vm.forward(to, m) },
                    share = ::share, save = ::saveToGallery, delete = { vm.delete(it) }, mute = { vm.mute(id, it) }, rename = { vm.rename(id, it) },
                    botReacts = discord.canReact, letBotReact = { discord.invite?.let { launch { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(it))) } } },
                    inDiscord = if (state.conversation.channel != null && discord.connected) ({ openChannel(state.conversation, it, sideBySide) }) else null,
                    openPart = ::openPart, mic = mic,
                    later = LaterActions(
                        { text, at -> vm.schedule(id, text, at) }, { which, text, at -> vm.reschedule(which, text, at) }, { vm.unschedule(it) },
                        // Once the other app has it, it is no longer ours to send.
                        { s -> if (state.route == Route.HAND_OVER) { if (handOver(state.conversation, s.text, sideBySide)) vm.unschedule(s.id) } else vm.sendNow(s.id) },
                    ),
                    call = state.conversation.address?.takeIf { state.conversation.source == Source.TEXTS && !state.conversation.isGroup && !isRcsGroup(it) }
                        ?.let { number -> { launch { startActivity(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null))) } } },
                ),
            )
        }
    }

    private val textPermissions = arrayOf(Manifest.permission.READ_SMS, Manifest.permission.SEND_SMS, Manifest.permission.READ_CONTACTS)

    private fun textsAllowed() = textPermissions.all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    private fun notificationsAllowed() = packageName in NotificationManagerCompat.getEnabledListenerPackages(this)

    private fun alertsAllowed() = NotificationManagerCompat.from(this).areNotificationsEnabled()

    private fun openAlertSettings() = launch {
        startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
    }

    private fun openNotificationAccess() {
        val me = ComponentName(this, ParlorListenerService::class.java)
        val direct = if (Build.VERSION.SDK_INT >= 30) Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
            .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, me.flattenToString()) else null
        val list = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        try {
            startActivity(direct ?: list)
        } catch (e: ActivityNotFoundException) {
            launch { startActivity(list) }
        }
    }

    private fun openAppInfo() = launch {
        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
    }

    /** Straight to the chat when its notification told us how, otherwise to the app itself. */
    private fun openOriginal(c: Conversation) {
        if (openChannel(c)) return
        val direct = vm.contentIntentFor(c.id)
        if (direct != null) {
            val options = if (Build.VERSION.SDK_INT >= 34) ActivityOptions.makeBasic()
                .setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED).toBundle() else null
            if (runCatching { direct.send(this, 0, null, null, null, null, options) }.isSuccess) return
        }
        launch {
            startActivity(texting(c) ?: appOf(c) ?: throw ActivityNotFoundException())
        }
    }

    private fun texting(c: Conversation) = c.address?.takeIf { c.source == Source.TEXTS && !c.isGroup && !isRcsGroup(it) }
        ?.let { Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", it, null)) }

    private fun appOf(c: Conversation): Intent? {
        val packages = c.source.packages.toList().let {
            if (c.source == Source.TEXTS) listOfNotNull(Telephony.Sms.getDefaultSmsPackage(this)) + it else it
        }
        return packages.firstNotNullOfOrNull { packageManager.getLaunchIntentForPackage(it) }
    }

    /**
     * In the other half of the screen. Where a notification leads cannot be told to open there, so the app itself goes
     * there first, and the chat then opens in it.
     */
    private fun openBeside(c: Conversation) { if (!openChannel(c, beside = true)) openAppBeside(c) }

    /** Discord, at this channel, or at one message in it. False if this is not a channel the bot reads. */
    private fun openChannel(c: Conversation, m: Message? = null, beside: Boolean = false): Boolean {
        val there = Intent(Intent.ACTION_VIEW, Uri.parse(vm.discord.link(c, m) ?: return false)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (beside) there.addFlags(Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT)
        return runCatching { startActivity(Intent(there).setPackage(Source.DISCORD.packages.first())) }.isSuccess || launch { startActivity(there) }
    }

    /** A channel's link cannot carry words, so they go by way of the clipboard. */
    private fun handOver(c: Conversation, text: String, beside: Boolean): Boolean {
        if (vm.discord.link(c) == null) return launch { startActivity(vm.handOver(c, text)) }
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Message", text))
        Toast.makeText(this, "Copied. Paste it in Discord to send.", Toast.LENGTH_LONG).show()
        return openChannel(c, beside = beside)
    }

    private fun openAppBeside(c: Conversation) = launch {
        val beside = Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT or Intent.FLAG_ACTIVITY_NEW_TASK
        val text = texting(c)
        startActivity((text ?: appOf(c) ?: throw ActivityNotFoundException()).addFlags(beside))
        if (text == null && vm.contentIntentFor(c.id) != null) lifecycleScope.launch {
            delay(900)
            openOriginal(c)
        }
    }

    /** Android's own share menu, for any app on the phone. */
    private fun share(m: Message) {
        lifecycleScope.launch {
            val a = m.parts.firstOrNull()?.let { vm.picture(it.uri) }
            val words = Replies.body(m.text)
            val out = Intent(Intent.ACTION_SEND).setType(a?.type ?: "text/plain")
            if (words.isNotEmpty()) out.putExtra(Intent.EXTRA_TEXT, words)
            if (a != null) vm.lend(a).let {
                out.putExtra(Intent.EXTRA_STREAM, it).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).clipData = ClipData.newRawUri(a.name, it)
            }
            this@MainActivity.launch { startActivity(Intent.createChooser(out, null)) }
        }
    }

    /** A contact card or file, in whichever app knows what to do with it. */
    private fun openPart(p: Part) {
        lifecycleScope.launch {
            val a = vm.picture(p.uri) ?: return@launch Toast.makeText(this@MainActivity, "Could not read that file", Toast.LENGTH_SHORT).show()
            this@MainActivity.launch {
                startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(vm.lend(a), if (p.isCard) "text/x-vcard" else p.type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
            }
        }
    }

    private fun saveToGallery(address: String) {
        lifecycleScope.launch {
            Toast.makeText(this@MainActivity, if (vm.saveToGallery(address)) "Saved to your gallery" else "Could not save that", Toast.LENGTH_SHORT).show()
        }
    }

    private fun launch(start: () -> Unit): Boolean {
        try {
            start()
            return true
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, "No app on this phone can do that", Toast.LENGTH_SHORT).show()
            return false
        }
    }
}
