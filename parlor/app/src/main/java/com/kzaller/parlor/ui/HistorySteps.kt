package com.kzaller.parlor.ui

/** How to get each file. These menus belong to other companies and do move, so names are kept to what you look for. */
internal val historySteps = listOf(
    "Messenger: newer, encrypted chats" to
        "This one needs a computer.\n" +
        "1. Open Messenger in a web browser and click your profile photo.\n" +
        "2. Go to Privacy & safety, End-to-end encrypted chats, Message storage.\n" +
        "3. Choose to download your secure storage data, and enter your PIN if asked.\n" +
        "4. Copy the file to this phone and choose it below.\n" +
        "Only chats kept in secure storage are included.",
    "Messenger: older chats" to
        "1. In Facebook's settings, open Accounts Center.\n" +
        "2. Go to Your information and permissions, Export your information, Create export.\n" +
        "3. Pick your profile, then Export to device.\n" +
        "4. Choose only Messages, set the dates to All time, and set the format to JSON. HTML will not work here.\n" +
        "5. Facebook tells you when it is ready. Download it and choose it below. If it comes in several parts, choose them all together.",
    "Discord: what you wrote" to
        "1. In Discord's settings, open Data & Privacy.\n" +
        "2. Under Request your data, ask for your data.\n" +
        "3. Discord emails you a link, which can take up to 30 days. Download the file and choose it below.\n" +
        "Discord leaves out what other people wrote, so these chats come in one-sided. Server channels are skipped.",
    "Discord: both sides" to
        "Discord has no official way to do this. A free tool called DiscordChatExporter can save a chat as a JSON file, and those can be chosen below. " +
        "Be careful: it signs in as you, which is against Discord's rules and can get your account banned.",
)
