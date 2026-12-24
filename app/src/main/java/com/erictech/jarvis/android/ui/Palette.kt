package com.erictech.jarvis.android.ui

import android.graphics.Color

/**
 * Shared design tokens for the light DaxotronFry look (matching the DaxotronSD redesign): a warm
 * off-white canvas, white cards, near-black ink and a single purple accent. Used by MainActivity,
 * SettingsActivity and GitHubActivity so the screens never drift apart.
 */
object Palette {
    val BG = Color.parseColor("#F4F2EE")          // warm off-white canvas
    val CARD = Color.parseColor("#FFFFFF")        // cards / composer
    val CARD_SOFT = Color.parseColor("#FBFAF8")   // inset surfaces
    val INK = Color.parseColor("#1B1B1B")         // primary text
    val MUTED = Color.parseColor("#8A8580")       // secondary text
    val FAINT = Color.parseColor("#B4AFA9")       // hints / placeholders
    val BORDER = Color.parseColor("#E7E4DF")      // hairlines

    val ACCENT = Color.parseColor("#5B4FE9")      // purple brand accent
    val ACCENT_SOFT = Color.parseColor("#EDEBFD")
    val ACCENT_DARK = Color.parseColor("#4A3FD6")

    val GREEN = Color.parseColor("#12B76A")
    val GREEN_SOFT = Color.parseColor("#E7F7EF")
    val AMBER = Color.parseColor("#B54708")
    val AMBER_SOFT = Color.parseColor("#FDF3E2")
    val DANGER = Color.parseColor("#D92D20")
    val DANGER_SOFT = Color.parseColor("#FDECEA")
}
