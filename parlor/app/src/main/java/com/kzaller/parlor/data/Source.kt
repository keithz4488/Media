package com.kzaller.parlor.data

/** Somewhere messages come from. [packages] are the apps whose notifications belong to it. */
enum class Source(val label: String, val packages: Set<String>, val onByDefault: Boolean) {
    TEXTS("Texts", setOf("com.google.android.apps.messaging", "com.samsung.android.messaging"), true),
    MESSENGER("Messenger", setOf("com.facebook.orca"), true),
    DISCORD("Discord", setOf("com.discord"), true),
    TEAMS("Teams", setOf("com.microsoft.teams"), false);

    companion object {
        fun ofPackage(pkg: String, defaultSmsPackage: String?): Source? =
            entries.firstOrNull { pkg in it.packages } ?: TEXTS.takeIf { pkg == defaultSmsPackage }
    }
}
