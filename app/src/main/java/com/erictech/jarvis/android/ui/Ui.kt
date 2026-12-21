package com.erictech.jarvis.android.ui

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Design tokens and small view builders for DaxotronG. Kept in one place so the home screen and settings share the
 * same modern, green "deep glass" look. Pure programmatic views (no extra UI library), so it stays light on a J4.
 */
object Ui {
    // ---- palette ----
    val BG_TOP = Color.rgb(4, 16, 11)
    val BG_BOTTOM = Color.rgb(7, 28, 21)
    val PANEL = Color.rgb(11, 31, 23)
    val PANEL_RAISED = Color.rgb(18, 44, 33)
    val BORDER = Color.rgb(30, 64, 50)
    val TEXT = Color.rgb(233, 251, 242)
    val MUTED = Color.rgb(131, 166, 151)
    val ACCENT = Color.rgb(37, 224, 138)
    val ACCENT_DEEP = Color.rgb(14, 107, 68)
    val MINT = Color.rgb(124, 247, 190)
    val WARN = Color.rgb(255, 194, 75)
    val WAKE = Color.rgb(255, 142, 142)
    val DANGER_BG = Color.rgb(52, 22, 24)

    fun dp(ctx: Context, v: Int) = (v * ctx.resources.displayMetrics.density).toInt()

    /** A rounded surface. [stroke] 0 means no outline. */
    fun surface(color: Int, radiusDp: Int, stroke: Int = 0, ctx: Context): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(ctx, radiusDp).toFloat()
            if (stroke != 0) setStroke(dp(ctx, 1).coerceAtLeast(1), stroke)
        }

    /** Full-screen background gradient. */
    fun backdrop(ctx: Context): GradientDrawable =
        GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(BG_TOP, BG_BOTTOM))

    fun title(ctx: Context, text: String, size: Float = 17f, color: Int = TEXT): TextView =
        TextView(ctx).apply {
            this.text = text
            textSize = size
            setTextColor(color)
            typeface = Typeface.DEFAULT_BOLD
        }

    fun label(ctx: Context, text: String, size: Float = 12f, color: Int = MUTED): TextView =
        TextView(ctx).apply {
            this.text = text
            textSize = size
            setTextColor(color)
        }

    /** A small pill/chip, e.g. the current session state. */
    fun chip(ctx: Context, text: String, color: Int): TextView =
        TextView(ctx).apply {
            this.text = text
            textSize = 11f
            setTextColor(color)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(ctx, 12), dp(ctx, 5), dp(ctx, 12), dp(ctx, 5))
            background = surface(colorWithAlpha(color, 0.14f), 100, colorWithAlpha(color, 0.5f), ctx)
        }

    /** A section header used above each card. */
    fun sectionLabel(ctx: Context, text: String): TextView =
        TextView(ctx).apply {
            this.text = text
            textSize = 10f
            letterSpacing = 0.16f
            setTextColor(MUTED)
            typeface = Typeface.DEFAULT_BOLD
        }

    fun card(ctx: Context, radiusDp: Int = 22): LinearLayout =
        LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(ctx, 16), dp(ctx, 14), dp(ctx, 16), dp(ctx, 14))
            background = surface(PANEL, radiusDp, BORDER, ctx)
        }

    private fun colorWithAlpha(color: Int, alpha: Float): Int =
        Color.argb((alpha * 255).toInt(), Color.red(color), Color.green(color), Color.blue(color))
}
