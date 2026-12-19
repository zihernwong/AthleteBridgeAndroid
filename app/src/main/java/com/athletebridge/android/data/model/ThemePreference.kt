package com.athletebridge.android.data.model

/**
 * Light or dark look the user picked in Profile > Appearance. [SYSTEM] follows the phone's own setting.
 * [code] is what's stored in the user's coaches/{uid} or clients/{uid} document, under `ThemePreference`.
 */
enum class ThemePreference(val code: String, val label: String) {
    SYSTEM("system", "System"),
    LIGHT("light", "Light"),
    DARK("dark", "Dark");

    companion object {
        /** The preference stored as [code], or null if nothing (or something unknown) is stored. */
        fun fromCode(code: String?): ThemePreference? =
            entries.firstOrNull { it.code.equals(code?.trim(), ignoreCase = true) }
    }
}
