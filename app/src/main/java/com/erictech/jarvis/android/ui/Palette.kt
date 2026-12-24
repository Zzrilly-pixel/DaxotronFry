package com.erictech.jarvis.android.ui

import android.graphics.Color
import android.graphics.drawable.GradientDrawable

/**
 * The DaxotronFry light theme, matching the DaxotronSD look: a warm off-white canvas, white cards with a soft
 * hairline border, near-black ink, a single indigo accent and a small set of semantic tints. Every screen pulls its
 * colours from here so the app stays consistent. Pure data — safe to read from any thread.
 */
object Palette {
    /** Page background — a warm off-white, never pure white. */
    val BG = Color.parseColor("#F4F2EE")

    /** Raised cards and inputs. */
    val CARD = Color.parseColor("#FFFFFF")

    /** Recessed inner surfaces. */
    val CARD_SOFT = Color.parseColor("#FBFAF8")

    /** Primary text. */
    val INK = Color.parseColor("#1B1B1B")

    /** Secondary text. */
    val MUTED = Color.parseColor("#8A8580")

    /** Tertiary / placeholder text. */
    val FAINT = Color.parseColor("#B4AFA9")

    /** Hairline borders. */
    val BORDER = Color.parseColor("#E7E4DF")

    /** The single brand accent. */
    val ACCENT = Color.parseColor("#5B4FE9")
    val ACCENT_SOFT = Color.parseColor("#EDEBFD")
    val ACCENT_DARK = Color.parseColor("#4A3FD6")

    /** Positive state. */
    val GREEN = Color.parseColor("#12B76A")
    val GREEN_SOFT = Color.parseColor("#E7F7EF")

    /** Warning state. */
    val AMBER = Color.parseColor("#B54708")
    val AMBER_SOFT = Color.parseColor("#FDF3E2")

    /** Destructive state. */
    val DANGER = Color.parseColor("#D92D20")
    val DANGER_SOFT = Color.parseColor("#FDECEA")

    /**
     * A filled rounded rectangle. [stroke] of 0 draws no border; any other value adds a 1 dp hairline in that colour.
     */
    fun surface(density: Float, fill: Int, radiusDp: Int, stroke: Int = 0): GradientDrawable =
        GradientDrawable().apply {
            setColor(fill)
            cornerRadius = radiusDp * density
            if (stroke != 0) setStroke((density).toInt().coerceAtLeast(1), stroke)
        }
}
