package com.erictech.jarvis.android.ui

import android.Manifest
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import com.erictech.jarvis.android.R
import com.erictech.jarvis.android.JarvisService
import com.erictech.jarvis.android.control.JarvisAccessibilityService
import com.erictech.jarvis.android.control.PhoneTools
import com.erictech.jarvis.android.core.History
import com.erictech.jarvis.android.core.Hub
import com.erictech.jarvis.android.core.Prefs

class MainActivity : AppCompatActivity(), Hub.Listener {
    private lateinit var orb: OrbView
    private lateinit var status: TextView
    private lateinit var screenLine: TextView
    private lateinit var banner: TextView
    private lateinit var transcript: TextView
    private lateinit var scroll: ScrollView
    private lateinit var talk: TextView
    private lateinit var liveVoice: TextView
    private lateinit var liveScreen: TextView
    private lateinit var pause: TextView
    private lateinit var input: EditText
    private lateinit var providerPill: TextView

    private val committed = StringBuilder()
    private var liveUser = ""
    private var liveAssistant = ""
    private var voiceState = "off"
    private var screenState = "off"
    private var pendingAfterMic: (() -> Unit)? = null
    private var pendingAfterOverlay: (() -> Unit)? = null

    private val micPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        val next = pendingAfterMic
        pendingAfterMic = null
        if (ok) next?.invoke() else toast("DaxotronFry needs microphone access to listen. You can still type.")
    }
    private val notifPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }
    private val capture = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data
        if (result.resultCode == RESULT_OK && data != null) {
            JarvisService.send(this, JarvisService.A_SCREEN_START) {
                it.putExtra(JarvisService.X_CODE, result.resultCode).putExtra(JarvisService.X_DATA, data)
            }
        } else toast("Screen sharing wasn't allowed.")
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    /** A rounded surface; pass [radius] 100 for a full pill / circle. */
    private fun round(color: Int, radius: Int, strokeWidth: Int = 0, strokeColor: Int = 0) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
        if (strokeWidth > 0) setStroke(dp(strokeWidth), strokeColor)
    }

    private fun sectionLabel(text: String) = TextView(this).apply {
        this.text = text
        setTextColor(Palette.FAINT)
        textSize = 11f
        letterSpacing = 0.14f
        typeface = Typeface.DEFAULT_BOLD
    }

    /** A tappable outline pill, used for the quick actions row. */
    private fun chip(text: String, onClick: () -> Unit) = TextView(this).apply {
        this.text = text
        setTextColor(Palette.INK)
        textSize = 14f
        background = round(Palette.CARD, 100, 1, Palette.BORDER)
        setPadding(dp(18), dp(11), dp(18), dp(11))
        isClickable = true
        setOnClickListener { onClick() }
    }

    /** A smaller filled pill for headers and labels. */
    private fun pill(text: String, bg: Int, fg: Int, stroke: Int = 0, onClick: (() -> Unit)? = null) = TextView(this).apply {
        this.text = text
        setTextColor(fg)
        textSize = 14f
        background = round(bg, 100, if (stroke != 0) 1 else 0, stroke)
        setPadding(dp(16), dp(9), dp(16), dp(9))
        if (onClick != null) { isClickable = true; setOnClickListener { onClick() } }
    }

    private fun circleIcon(iconRes: Int, size: Int, bg: Int, tint: Int, stroke: Int = 0, onClick: () -> Unit) =
        ImageButton(this).apply {
            setImageResource(iconRes)
            setColorFilter(tint)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            background = round(bg, size / 2, if (stroke != 0) 1 else 0, stroke)
            setPadding(dp(size / 5), dp(size / 5), dp(size / 5), dp(size / 5))
            setOnClickListener { onClick() }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = true
            isAppearanceLightNavigationBars = true
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Palette.BG)
            setPadding(dp(20), dp(14), dp(20), dp(12))
        }

        // ---- the scrolling top half (header, greeting, quick actions, conversation) ----
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val orbWrap = FrameLayout(this).apply { background = round(Palette.CARD, 24, 1, Palette.BORDER) }
        orb = OrbView(this)
        orbWrap.addView(orb, FrameLayout.LayoutParams(dp(48), dp(48)))
        orbWrap.setOnClickListener { startActivity(Intent(this, SettingsActivity::class.java)) }
        header.addView(orbWrap, LinearLayout.LayoutParams(dp(48), dp(48)))
        header.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        header.addView(pill("GitHub", Palette.CARD, Palette.INK, Palette.BORDER) {
            startActivity(Intent(this, GitHubActivity::class.java))
        }, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(8) })
        header.addView(pill("Settings", Palette.CARD, Palette.INK, Palette.BORDER) {
            startActivity(Intent(this, SettingsActivity::class.java))
        })
        column.addView(header, LinearLayout.LayoutParams(-1, -2))

        column.addView(TextView(this).apply {
            text = "Hey there\nTalk to DaxotronFry,"
            textSize = 30f
            setTextColor(Palette.INK)
            typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
            setLineSpacing(dp(3).toFloat(), 1f)
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(24) })

        status = TextView(this).apply {
            text = "Ask, speak, or share your screen"
            textSize = 15f
            setTextColor(Palette.MUTED)
            setLineSpacing(dp(2).toFloat(), 1f)
        }
        column.addView(status, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })

        banner = TextView(this).apply {
            textSize = 13f
            setTextColor(Palette.AMBER)
            setPadding(dp(14), dp(11), dp(14), dp(11))
            background = round(Palette.AMBER_SOFT, 16, 1, Palette.BORDER)
            visibility = View.GONE
        }
        column.addView(banner, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })

        val chipRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        chipRow.addView(chip("Control my phone") { onControlPhone() }, chipLp())
        talk = chip("Talk") { onTalk() }.also { chipRow.addView(it, chipLp()) }
        liveVoice = chip("Live voice") { onLiveVoice() }.also { chipRow.addView(it, chipLp()) }
        liveScreen = chip("Share screen") { onLiveScreen() }.also { chipRow.addView(it, chipLp()) }
        pause = chip("Pause") { onPause2() }.also { chipRow.addView(it, chipLp()) }
        column.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(chipRow)
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(20) })

        screenLine = TextView(this).apply {
            text = "Screen not shared"
            textSize = 13f
            setTextColor(Palette.MUTED)
            background = round(Palette.CARD_SOFT, 100, 1, Palette.BORDER)
            setPadding(dp(14), dp(8), dp(14), dp(8))
        }
        column.addView(screenLine, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(12) })

        val historyCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(10))
            background = round(Palette.CARD, 22, 1, Palette.BORDER)
        }
        historyCard.addView(sectionLabel("CONVERSATION"))
        transcript = TextView(this).apply {
            textSize = 15f
            setTextColor(Palette.INK)
            setTextIsSelectable(true)
            setPadding(0, dp(10), 0, dp(4))
            setLineSpacing(dp(3).toFloat(), 1f)
        }
        historyCard.addView(transcript, LinearLayout.LayoutParams(-1, -2))
        column.addView(historyCard, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })

        scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(column)
        }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        // ---- the pinned composer ----
        val composer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(6), dp(12), dp(12))
            background = round(Palette.CARD, 26, 1, Palette.BORDER)
        }
        input = EditText(this).apply {
            hint = "Type a message or hold to talk..."
            setHintTextColor(Palette.FAINT)
            setTextColor(Palette.INK)
            textSize = 15f
            maxLines = 3
            imeOptions = EditorInfo.IME_ACTION_SEND
            background = null
            setPadding(0, dp(10), 0, dp(10))
            setOnEditorActionListener { _, action, _ ->
                if (action == EditorInfo.IME_ACTION_SEND) { send(); true } else false
            }
        }
        composer.addView(input, LinearLayout.LayoutParams(-1, -2))
        val controlRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        providerPill = TextView(this).apply {
            text = Prefs.provider.label
            textSize = 13f
            setTextColor(Palette.MUTED)
            background = round(Palette.CARD_SOFT, 100, 1, Palette.BORDER)
            setPadding(dp(14), dp(8), dp(14), dp(8))
        }
        controlRow.addView(providerPill, LinearLayout.LayoutParams(-2, -2))
        controlRow.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        controlRow.addView(circleIcon(R.drawable.ic_mic, 44, Palette.CARD, Palette.INK, Palette.BORDER) { onTalk() },
            LinearLayout.LayoutParams(dp(44), dp(44)).apply { rightMargin = dp(8) })
        controlRow.addView(circleIcon(R.drawable.ic_send, 48, Palette.ACCENT, Color.WHITE) { send() },
            LinearLayout.LayoutParams(dp(48), dp(48)))
        composer.addView(controlRow, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        root.addView(composer, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })

        root.addView(TextView(this).apply {
            text = "Stop all sessions"
            textSize = 13f
            setTextColor(Palette.DANGER)
            gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, dp(2))
            isClickable = true
            setOnClickListener { JarvisService.send(this@MainActivity, JarvisService.A_STOP_ALL) }
        }, LinearLayout.LayoutParams(-1, -2))

        setContentView(root)
        History.load(30).forEach {
            committed.append(if (it.who == "user") "You" else "DaxotronFry")
                .append(": ").append(it.text).append("\n\n")
        }
        render()
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun chipLp() = LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(8) }

    override fun onStart() { super.onStart(); Hub.add(this) }
    override fun onStop() { Hub.remove(this); super.onStop() }
    override fun onResume() {
        super.onResume()
        pendingAfterOverlay?.let { action ->
            pendingAfterOverlay = null
            if (!Settings.canDrawOverlays(this)) toast("Floating orb permission wasn't enabled; continuing without it.")
            action()
        }
        refreshBanner()
    }

    private fun withOverlayPermission(action: () -> Unit) {
        if (Settings.canDrawOverlays(this)) {
            action()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Enable the floating orb?")
            .setMessage("Allow DaxotronFry to show a movable circle over other apps during voice and screen-share sessions. Tap it to return here. You can continue without the orb.")
            .setPositiveButton("Allow floating orb") { _, _ ->
                pendingAfterOverlay = action
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            }
            .setNegativeButton("Continue without it") { _, _ -> action() }
            .show()
    }

    private fun needMic(then: () -> Unit) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) then()
        else { pendingAfterMic = then; micPermission.launch(Manifest.permission.RECORD_AUDIO) }
    }

    private fun onControlPhone() {
        when {
            !Prefs.allowActions -> startActivity(Intent(this, SettingsActivity::class.java))
            !JarvisAccessibilityService.enabled() -> startActivity(PhoneTools.accessibilitySettingsIntent())
            else -> toast("Phone control is on. Ask DaxotronFry to tap or type for you.")
        }
    }

    private fun onTalk() = withOverlayPermission { needMic { JarvisService.send(this, JarvisService.A_LISTEN) } }

    private fun onLiveVoice() {
        if (voiceState.startsWith("live:")) JarvisService.send(this, JarvisService.A_LIVE_STOP)
        else withOverlayPermission { needMic { JarvisService.send(this, JarvisService.A_LIVE_START) } }
    }

    private fun onLiveScreen() {
        if (screenState != "off") {
            JarvisService.send(this, JarvisService.A_SCREEN_STOP)
            return
        }
        withOverlayPermission {
            AlertDialog.Builder(this)
                .setTitle("Share your screen with DaxotronFry?")
                .setMessage("DaxotronFry can see everything on your screen, including notifications and private content, until you stop sharing. Images are sent to ${Prefs.provider.label} (or Gemini Live) to answer you. Android will show its own capture prompt next.")
                .setPositiveButton("Continue") { _, _ ->
                    val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                    capture.launch(manager.createScreenCaptureIntent())
                }
                .setNegativeButton("Cancel", null)
                .show()
        }
    }

    private fun onPause2() {
        JarvisService.send(this, if (screenState == "paused") JarvisService.A_SCREEN_RESUME else JarvisService.A_SCREEN_PAUSE)
    }

    private fun send() {
        val text = input.text.toString().trim()
        if (text.isEmpty()) return
        input.setText("")
        JarvisService.send(this, JarvisService.A_ASK) { it.putExtra(JarvisService.X_TEXT, text) }
    }

    override fun onStatus(voice: String, screen: String, detail: String) {
        voiceState = voice
        screenState = screen
        orb.setState(voice)
        status.text = when {
            detail.isNotEmpty() -> detail
            voice == "listening" -> "Listening to you..."
            voice == "thinking" -> "Thinking through it..."
            voice == "speaking" -> "Speaking · tap Talk to interrupt"
            voice == "live:connecting" -> "Connecting to Gemini Live..."
            voice == "live:listening" -> "Live voice · listening"
            voice == "live:speaking" -> "Live voice · you can interrupt"
            voice == "live:thinking" -> "Live voice · thinking"
            else -> "Ask, speak, or share your screen"
        }
        screenLine.text = when (screen) {
            "active" -> "●  Screen sharing is on"
            "paused" -> "Ⅱ  Screen sharing is paused"
            else -> "○  Screen not shared"
        }
        screenLine.setTextColor(if (screen == "active") Palette.GREEN else Palette.MUTED)
        liveScreen.text = if (screen == "off") "Share screen" else "Stop screen share"
        pause.text = if (screen == "paused") "Resume" else "Pause"
        pause.isEnabled = screen != "off"
        pause.alpha = if (screen == "off") 0.45f else 1f
        liveVoice.text = if (voice.startsWith("live:")) "End live voice" else "Live voice"
        talk.text = if (voice == "listening" || voice == "speaking") "Stop / interrupt" else "Talk"
    }

    override fun onCaption(who: String, text: String, done: Boolean) {
        if (done) {
            committed.append(if (who == "user") "You" else "DaxotronFry").append(": ").append(text).append("\n\n")
            if (who == "user") liveUser = "" else liveAssistant = ""
        } else if (who == "user") liveUser = text else liveAssistant = text
        render()
    }

    override fun onNotice(text: String) { toast(text); refreshBanner() }

    private fun render() {
        val content = StringBuilder(committed)
        if (liveUser.isNotEmpty()) content.append("You: ").append(liveUser).append("\n\n")
        if (liveAssistant.isNotEmpty()) content.append("DaxotronFry: ").append(liveAssistant).append("\n\n")
        transcript.text = if (content.isEmpty()) {
            "Your conversation will appear here.\n\nTry a voice session or send a message."
        } else content.toString()
        scroll.post { scroll.fullScroll(ScrollView.FOCUS_DOWN) }
    }

    private fun refreshBanner() {
        val provider = Prefs.provider
        providerPill.text = provider.label
        val message: String?
        var action: (() -> Unit)? = null
        when {
            Prefs.secretError != null -> message = Prefs.secretError
            !Prefs.hasKey(provider) -> {
                message = "No ${provider.label} API key yet. Tap here to add one."
                action = { startActivity(Intent(this, SettingsActivity::class.java)) }
            }
            Prefs.allowActions && !JarvisAccessibilityService.enabled() -> {
                message = "Phone control is enabled, but Accessibility access is off. Tap to open its settings."
                action = { startActivity(PhoneTools.accessibilitySettingsIntent()) }
            }
            !Prefs.allowActions -> {
                message = "Phone control is off. DaxotronFry can talk and see, but won't tap or type."
                action = { startActivity(Intent(this, SettingsActivity::class.java)) }
            }
            else -> message = null
        }
        banner.visibility = if (message == null) View.GONE else View.VISIBLE
        banner.text = message.orEmpty()
        banner.setOnClickListener { action?.invoke() }
    }
}
