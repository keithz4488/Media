# Parlor

One Android inbox for texts, Messenger, Discord and (switch it on in Settings) Teams.

## How messages get here

| Source | Reading | Replying |
|---|---|---|
| SMS / MMS | The phone's own message store, including history | As a normal SMS (one-to-one) |
| RCS, Messenger, Discord, Teams | Their notifications, from install onwards | Through the notification's own inline reply |

There are no logins. Messenger and Teams offer no usable API for personal chats, and Discord bans
accounts used through unofficial clients, so Parlor only uses what Android already shows you.
It has no `INTERNET` permission: messages are stored on the phone and cannot be sent elsewhere by it.

What follows from that:

- Chats from apps other than texts start empty and fill up as notifications arrive.
- Muted chats, and messages you read in the original app before it notifies you, do not appear.
- What you write in the original apps usually does not appear here.
- You cannot start a new Messenger, Discord or Teams chat from here, only answer one. After a
  restart, an old chat can be answered again once its next message arrives.
- Group texts can only be answered through the notification.
- Parlor does not notify you itself; the original apps still do.

## Installing

Android blocks sensitive access for apps installed outside the Play Store. If "Allow" is greyed out:
Settings > Apps > Parlor > three dots > **Allow restricted settings**, then try again.

## Building

`gradle testDebugUnitTest` runs the tests and draws the screens into `app/build/screens`.
`.github/workflows/parlor-apk.yml` builds a signed APK using the same secrets as Media Shelf.

## Borrowed with thanks

- [Haze](https://github.com/chrisbanes/haze) by Chris Banes, the glass blur (Apache 2.0)
- [Coil](https://github.com/coil-kt/coil), image loading (Apache 2.0)
- [graphics-shapes](https://developer.android.com/jetpack/androidx/releases/graphics) by Google, the avatar shapes (Apache 2.0)
- [Unbounded](https://github.com/googlefonts/unbounded) and [Instrument Sans](https://github.com/Instrument/instrument-sans) (OFL, see `licenses/`)
- [Simple Icons](https://simpleicons.org) for the app marks (CC0) and [Material icons](https://github.com/google/material-design-icons) (Apache 2.0)
