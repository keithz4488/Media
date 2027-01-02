# Textris

Formerly Parlor: the folder and the app id (`com.kzaller.parlor`) keep that name so updates install over it.

One Android inbox for texts, Messenger, Discord and (switch it on in Settings) Teams.

## How messages get here

| Source | Reading | Replying |
|---|---|---|
| SMS / MMS | The phone's own message store, including history | As a normal text, group text or picture message |
| RCS, Messenger, Discord, Teams | Their notifications, from install onwards; older Messenger and Discord chats from an export file | Through the notification's own inline reply |

There are no logins. Messenger and Teams offer no usable API for personal chats, and Discord bans
accounts used through unofficial clients, so Textris mostly uses what Android already shows you. The one
exception is [a Discord server of yours](#your-discord-server).

## What goes online

Only Discord, only if you set it up, and only to read and react. Everything else stays on the phone. That is held to in three places:
`network_security.xml` has Android itself refuse a secure connection to anyone else and every unencrypted one,
`DiscordApi` turns down any other address, and it turns down any request that is neither a `GET` nor the bot adding or taking back its own reaction.

What follows from that:

- Chats from apps other than texts start empty and fill up as notifications arrive, or from an export (below).
- Muted chats, and messages you read in the original app before it notifies you, do not appear.
- What you write in the original apps usually does not appear here.
- You can start new texts and group texts here, but a Messenger, Discord or Teams chat can only be answered. After a
  restart, an old chat can be answered again once its next message arrives.
- RCS groups can only be answered through their notification, because the phone does not list who is in them.
- Where Textris cannot send by itself, the message box opens the other app with your words ready to go.
- Textris can alert you itself (Settings > Alerts). The original apps must keep notifying, silently if
  you like: switched off completely, their messages never reach Textris.

On an unfolded phone, a chat's ⋮ menu has **Open Messenger beside** (or Discord, and so on). It puts the real app in the other half of the screen, for reactions, edits, calls and anything else only it can do.

## Your Discord server

Settings > Your Discord server shows one server's channels with their history, pictures, GIFs, edits and reactions, and new messages as
they are written while Textris is open. It reads through a bot that you make yourself, so its token is the only
thing needed; it is kept encrypted on the phone. The bot asks only for View Channels, Read Message History and Add Reactions.

With a server connected, the rest of Discord stays out of Textris unless you turn off "Only show this server", and channels can be switched off one by one.

Discord has no way for another app to react as you, so reactions made here are your bot's: give it your name and picture. **React in Discord as you** opens the message there instead.

The bot never writes. Replies go through Discord's own notification while there is one, as you. Otherwise your words are copied and Discord opens
at that channel. Alerts still come from Discord's notifications. Direct messages are out of a bot's reach and work as before.

## Older messages

Settings > Older messages reads, entirely on the phone, zipped or not:

| File | Holds |
|---|---|
| Messenger's download of encrypted chats | Both sides |
| Facebook's "Export your information", Messages, JSON | Both sides, unencrypted chats |
| Discord's data package | Only what you wrote; direct chats only |
| [DiscordChatExporter](https://github.com/Tyrrrz/DiscordChatExporter) JSON | Both sides, but using that tool on your account is against Discord's terms |

Photos in exports show as `[Photo]`. Importing a file twice adds nothing twice.

## New messages

The pencil starts a text: pick someone, type a number, or choose **New group text** (or hold a name) to gather several.
It finds the thread you already have with exactly those people. Sharing words or a picture from another app into
Textris asks who it is for, in any chat, and leaves it in the message box for you to send.

## Themes

Twenty-two, from a 1972 paddle game to a 2022 open world; Vapor Arcade is the default. Each is one `Look` in
`ui/Themes.kt` or `ui/MoreThemes.kt`, with its backdrop in `ui/Scenes.kt`. A few are always dark.

## Reactions

Hold a message to react, or double-tap for a heart. Other apps do not let anything outside them attach a real
reaction, so the emoji goes out by itself as a message. Textris shows it as a badge on the message it was for, and
does the same with the sentences iPhones and Google Messages send.

## Pictures, GIFs and files

The + button, or a GIF from the keyboard. If the other app's notification reply takes pictures, it goes out from
here. Photos to texts always go out from here, shrunk to your carrier's limit. Otherwise that app opens with the file
attached, and you press send there. A GIF someone sends you shows up
when their app puts it in the notification, and offers to open that app when it does not.

Texts show everything that came with them: every picture, videos, recordings, contact cards and files. Other apps only
ever put pictures in a notification.

## Voice messages

With nothing typed, Send is a microphone. Hold it while you talk, or tap to start and tap to stop, then listen before you
send. In texts it goes out from here as AMR speech in a 3GPP file, which phones of every kind play, for as long as your
carrier's size limit allows. For other apps it is clearer AAC, and that app opens to send it.

## Sending later

Hold Send to pick a time. What is waiting shows outlined at the end of the chat; tap it to change, cancel or send it.

- The time is approximate. Textris uses alarms that need no special permission: usually within ten minutes, up to an hour
  while the phone lies unused.
- Messenger, Discord and Teams can only be answered while their last notification is still there. If it is gone, nothing
  is sent, the message stays in the chat marked "Not sent", and Textris notifies you.
- A message more than two hours late, because the phone was off, is not sent without asking you.
- Nothing is sent twice. If Textris is stopped in the middle of sending, it says so and leaves the choice to you.

## Replies and the rest

Swipe a message to answer it. Like a reaction, a true reply belongs to the app that owns the chat, so it goes out as
`> their words` above yours, which Discord draws as a quote. Textris shows the quote, and tapping it goes to the message.

Also here: double-tap for a heart, forward, delete (from Textris only), search in a chat, photos, nicknames, mute,
mark as unread, drafts, and Discord's formatting. Not possible from outside the other apps: typing and read status,
editing or unsending, calls, who is online, and Discord channels that do not notify you.

## In the car

Textris's own alerts follow [Android Auto's rules for messages](https://developer.android.com/training/cars/communication/notification-messaging):
shown, read aloud, and answered or marked as read by voice. Android Auto ignores apps from outside the Play Store until **Unknown sources** is switched on in its
developer settings; Settings > In the car has the steps and a test alert.

## Names and fun

Tap a group's name at the top of its chat, or hold the chat in the inbox, to rename it. Only you see the name.

Certain words set something off when they arrive or are sent, a few things can be typed into the search box, and the
title is worth tapping more than once. Settings > Fun > Playful extras turns the animations off, as does Android's own
"Remove animations".

## RCS groups

Google Messages files RCS groups in the phone's store under a code instead of names. `data/RcsGroups.kt` names
them from notifications. Until one arrives, a group shows who wrote in it, or just "Group chat".

## Installing

Android blocks sensitive access for apps installed outside the Play Store. If "Allow" is greyed out:
Settings > Apps > Textris > three dots > **Allow restricted settings**, then try again.

## Building

`gradle testDebugUnitTest` runs the tests and draws the screens into `app/build/screens`.
`.github/workflows/parlor-apk.yml` builds a signed APK using the same secrets as Media Shelf.

## Borrowed with thanks

- [Haze](https://github.com/chrisbanes/haze) by Chris Banes, the glass blur (Apache 2.0)
- [swipe](https://github.com/saket/swipe) and [Telephoto](https://github.com/saket/telephoto) by Saket Narayan, swiping to reply and zooming photos (Apache 2.0)
- [android-smsmms](https://github.com/klinker41/android-smsmms) by Jacob Klinker, packing group texts and pictures (Apache 2.0)
- [Coil](https://github.com/coil-kt/coil), image loading and video thumbnails (Apache 2.0)
- [Media3 ExoPlayer](https://github.com/androidx/media), playing videos and recordings (Apache 2.0)
- [OkHttp](https://github.com/square/okhttp) by Square, the line to Discord (Apache 2.0), used as [Discord's documentation](https://github.com/discord/discord-api-docs) describes
- [Konfetti](https://github.com/DanielMartinus/Konfetti) by Dion Segijn, everything that rains down (ISC)
- [compose-tetris](https://github.com/vitaviva/compose-tetris) by fundroid, the rules of the hidden game (MIT)
- [Retro Grid](https://magicui.design/docs/components/retro-grid) from Magic UI, redrawn for Compose (MIT)
- [Pixelarticons](https://github.com/halfmage/pixelarticons) by Gerrit Halfmann, the sprites (MIT)
- [Tabler Icons](https://github.com/tabler/tabler-icons) by Paweł Kuna, the bubble in the app icon and the theme pictures (MIT)
- [Instrument Sans](https://github.com/Instrument/instrument-sans), Audiowide, Pixelify Sans, Press Start 2P, VT323, Silkscreen, Jersey 10, Bangers, Bungee, Chakra Petch, Lilita One, Luckiest Guy (Apache), Marcellus SC, Metal Mania, Michroma, Quantico, Racing Sans One, Sniglet and Zen Dots, from [Google Fonts](https://github.com/google/fonts) (OFL, see `licenses/`)
- [msgvault](https://github.com/kenn-io/msgvault) and [discord-data](https://pypi.org/project/discord-data/), for what the export files look like
- [Simple Icons](https://simpleicons.org) for the app marks (CC0) and [Material icons](https://github.com/google/material-design-icons) (Apache 2.0)
