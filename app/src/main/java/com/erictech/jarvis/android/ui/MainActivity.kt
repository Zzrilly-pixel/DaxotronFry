package com.erictech.jarvis.android.ui

import android.Manifest
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.erictech.jarvis.android.JarvisService
import com.erictech.jarvis.android.control.JarvisAccessibilityService
import com.erictech.jarvis.android.control.PhoneTools
import com.erictech.jarvis.android.core.History
import com.erictech.jarvis.android.core.Hub
import com.erictech.jarvis.android.core.Prefs

class MainActivity : AppCompatActivity(), Hub.Listener {
    private lateinit var orb: OrbView
    private lateinit var headline: TextView
    private lateinit var statusLine: TextView
    private lateinit var stateChip: TextView
    private lateinit var screenLine: TextView
    private lateinit var banner: TextView
    private lateinit var transcript: TextView
    private lateinit var scroll: ScrollView
    private lateinit var talk: Button
    private lateinit var liveVoice: Button
    private lateinit var liveScreen: Button
    private lateinit var pause: Button
    private lateinit var muteBtn: Button
    private lateinit var input: EditText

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
        if (ok) next?.invoke() else toast("DaxotronG needs microphone access to listen. You can still type.")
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

    private fun dp(value: Int) = Ui.dp(this, value)
    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()

    /** Filled = the accent button, ghost = outlined, danger = soft red. */
    private fun actionButton(text: String, filled: Boolean = false, danger: Boolean = false, onClick: () -> Unit) = Button(this).apply {
        this.text = text
        isAllCaps = false
        textSize = 14f
        typeface = Typeface.DEFAULT_BOLD
        minHeight = dp(50)
        setPadding(dp(8), dp(6), dp(8), dp(6))
        when {
            danger -> { setTextColor(Ui.WAKE); background = Ui.surface(Ui.DANGER_BG, 16, Color.rgb(118, 58, 62), this@MainActivity) }
            filled -> { setTextColor(Ui.BG_TOP); background = Ui.surface(Ui.ACCENT, 16, 0, this@MainActivity) }
            else -> { setTextColor(Ui.TEXT); background = Ui.surface(Ui.PANEL_RAISED, 16, Ui.BORDER, this@MainActivity) }
        }
        setOnClickListener { onClick() }
    }

    private fun styleChip(text: String, color: Int) {
        stateChip.text = text
        stateChip.setTextColor(color)
        stateChip.background = Ui.surface(Color.argb(38, Color.red(color), Color.green(color), Color.blue(color)), 100, Color.argb(140, Color.red(color), Color.green(color), Color.blue(color)), this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Ui.BG_TOP
        window.navigationBarColor = Ui.BG_TOP

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(12))
            background = Ui.backdrop(this@MainActivity)
        }

        // ---------------------------------------------------------------- header
        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val logo = OrbView(this).apply { setState("off") }
        header.addView(logo, LinearLayout.LayoutParams(dp(34), dp(34)))
        val brandCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(10), 0, 0, 0) }
        brandCol.addView(Ui.title(this, "DaxotronG", 20f, Ui.TEXT))
        brandCol.addView(Ui.label(this, "POCKET AI  ·  VOICE · VISION · CONTROL", 8.5f, Ui.MUTED))
        header.addView(brandCol, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(actionButton("Settings") { startActivity(Intent(this, SettingsActivity::class.java)) }, LinearLayout.LayoutParams(-2, -2))
        root.addView(header)

        // ---------------------------------------------------------------- hero
        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(16), dp(10))
            background = Ui.surface(Ui.PANEL, 24, Ui.BORDER, this@MainActivity)
        }
        orb = OrbView(this)
        hero.addView(orb, LinearLayout.LayoutParams(dp(104), dp(104)))
        val heroCopy = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(10), 0, 0, 0) }
        headline = Ui.title(this, "Ready when you are", 18f, Ui.TEXT)
        statusLine = Ui.label(this, "Ask, speak, or share your screen", 13f, Ui.MUTED).apply { setPadding(0, dp(5), 0, dp(9)) }
        stateChip = Ui.chip(this, "IDLE", Ui.MUTED)
        val chipRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        chipRow.addView(stateChip)
        heroCopy.addView(headline)
        heroCopy.addView(statusLine)
        heroCopy.addView(chipRow)
        hero.addView(heroCopy, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(hero, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) })

        // ---------------------------------------------------------------- banner
        banner = TextView(this).apply {
            textSize = 12f
            setTextColor(Ui.WARN)
            setPadding(dp(13), dp(11), dp(13), dp(11))
            background = Ui.surface(Color.rgb(46, 38, 20), 16, Color.rgb(96, 76, 38), this@MainActivity)
            visibility = View.GONE
        }
        root.addView(banner, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })

        // ---------------------------------------------------------------- controls
        val controls = Ui.card(this)
        controls.addView(Ui.sectionLabel(this, "CONTROLS"))
        val row1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(10), 0, 0) }
        talk = actionButton("Talk") { onTalk() }
        liveVoice = actionButton("Live voice", filled = true) { onLiveVoice() }
        row1.addView(talk, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(6) })
        row1.addView(liveVoice, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(6) })
        controls.addView(row1)

        val row2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(8), 0, 0) }
        liveScreen = actionButton("Share screen") { onLiveScreen() }
        pause = actionButton("Pause") { onPause2() }
        row2.addView(liveScreen, LinearLayout.LayoutParams(0, -2, 1.4f).apply { rightMargin = dp(6) })
        row2.addView(pause, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(6) })
        controls.addView(row2)

        val row3 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(8), 0, 0) }
        muteBtn = actionButton("Mute mic") { JarvisService.send(this, JarvisService.A_MIC_TOGGLE) }
        val stopAll = actionButton("Stop all", danger = true) { JarvisService.send(this, JarvisService.A_STOP_ALL) }
        row3.addView(muteBtn, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(6) })
        row3.addView(stopAll, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(6) })
        controls.addView(row3)

        screenLine = Ui.label(this, "○  Screen not shared", 12.5f, Ui.MUTED).apply {
            setPadding(0, dp(12), 0, 0)
        }
        controls.addView(screenLine)
        root.addView(controls, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })

        // ---------------------------------------------------------------- conversation
        val historyCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(15), dp(13), dp(15), dp(10))
            background = Ui.surface(Ui.PANEL, 22, Ui.BORDER, this@MainActivity)
        }
        val convHeader = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        convHeader.addView(Ui.sectionLabel(this, "CONVERSATION"), LinearLayout.LayoutParams(0, -2, 1f))
        convHeader.addView(Ui.label(this, "Clear", 12f, Ui.ACCENT).apply {
            setPadding(dp(10), dp(4), dp(4), dp(4))
            setOnClickListener { History.clear(); committed.setLength(0); render() }
        })
        historyCard.addView(convHeader)
        transcript = TextView(this).apply {
            textSize = 14f
            setTextColor(Ui.TEXT)
            setTextIsSelectable(true)
            setPadding(0, dp(10), 0, dp(8))
            setLineSpacing(dp(3).toFloat(), 1f)
        }
        scroll = ScrollView(this).apply { isFillViewport = true; addView(transcript) }
        historyCard.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(historyCard, LinearLayout.LayoutParams(-1, 0, 1f).apply {
            topMargin = dp(12)
            bottomMargin = dp(10)
        })

        // ---------------------------------------------------------------- input
        val inputRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        input = EditText(this).apply {
            hint = "Write a message…"
            setHintTextColor(Ui.MUTED)
            setTextColor(Ui.TEXT)
            textSize = 14f
            maxLines = 2
            imeOptions = EditorInfo.IME_ACTION_SEND
            background = Ui.surface(Ui.PANEL, 16, Ui.BORDER, this@MainActivity)
            setPadding(dp(14), dp(6), dp(14), dp(6))
            setOnEditorActionListener { _, action, _ ->
                if (action == EditorInfo.IME_ACTION_SEND) { send(); true } else false
            }
        }
        inputRow.addView(input, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(8) })
        inputRow.addView(actionButton("Send", filled = true) { send() })
        root.addView(inputRow)

        setContentView(root)
        History.load(30).forEach {
            committed.append(if (it.who == "user") "You" else "DaxotronG")
                .append(": ").append(it.text).append("\n\n")
        }
        render()
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    override fun onStart() { super.onStart(); Hub.add(this) }
    override fun onStop() { Hub.remove(this); super.onStop() }
    override fun onResume() {
        super.onResume()
        pendingAfterOverlay?.let { action ->
            pendingAfterOverlay = null
            if (!Settings.canDrawOverlays(this)) toast("Floating ball permission wasn't enabled; continuing without it.")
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
            .setTitle("Enable the floating ball?")
            .setMessage("Allow DaxotronG to show a movable control ball over other apps during voice and screen-share sessions. Tap it for quick controls, drag it anywhere. You can continue without it.")
            .setPositiveButton("Allow floating ball") { _, _ ->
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
                .setTitle("Share your screen with DaxotronG?")
                .setMessage("DaxotronG can see everything on your screen, including notifications and private content, until you stop sharing. Images are sent to ${Prefs.provider.label} (or Gemini Live) to answer you. Android will show its own capture prompt next.")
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
        headline.text = when {
            voice == "listening" -> "Listening…"
            voice == "thinking" -> "Thinking…"
            voice == "speaking" -> "Speaking"
            voice == "live:connecting" -> "Connecting…"
            voice == "live:listening" -> "Live · listening"
            voice == "live:speaking" -> "Live · speaking"
            voice == "live:thinking" -> "Live · thinking"
            screen == "active" -> "Watching your screen"
            else -> "Ready when you are"
        }
        statusLine.text = detail.ifEmpty {
            when {
                voice == "listening" -> "Listening to you…"
                voice == "thinking" -> "Thinking through it…"
                voice == "speaking" -> "Tap Talk to interrupt"
                voice.startsWith("live:") -> "Gemini Live · you can interrupt anytime"
                screen == "active" -> "Screen sharing is on"
                else -> "Ask, speak, or share your screen"
            }
        }
        val live = voice.startsWith("live:")
        val chip = when {
            live -> when {
                voice.endsWith("connecting") -> "CONNECTING" to Ui.WARN
                voice.endsWith("thinking") -> "THINKING" to Ui.WARN
                voice.endsWith("speaking") -> "LIVE · SPEAKING" to Ui.MINT
                else -> "LIVE" to Ui.ACCENT
            }
            voice == "listening" -> "LISTENING" to Ui.ACCENT
            voice == "thinking" -> "THINKING" to Ui.WARN
            voice == "speaking" -> "SPEAKING" to Ui.MINT
            screen == "active" -> "SCREEN ON" to Ui.ACCENT
            screen == "paused" -> "PAUSED" to Ui.WARN
            else -> "IDLE" to Ui.MUTED
        }
        styleChip(chip.first, chip.second)
        screenLine.text = when (screen) {
            "active" -> "●  Screen sharing is on"
            "paused" -> "Ⅱ  Screen sharing is paused"
            else -> "○  Screen not shared"
        }
        screenLine.setTextColor(if (screen == "active") Ui.ACCENT else Ui.MUTED)
        liveScreen.text = if (screen == "off") "Share screen" else "Stop screen share"
        pause.text = if (screen == "paused") "Resume" else "Pause"
        pause.isEnabled = screen != "off"
        pause.alpha = if (pause.isEnabled) 1f else 0.45f
        liveVoice.text = if (live) "End live voice" else "Live voice"
        talk.text = if (voice == "listening" || voice == "speaking") "Stop / interrupt" else "Talk"
        muteBtn.text = if (Hub.muted) "Unmute mic" else "Mute mic"
        muteBtn.isEnabled = voice != "off"
        muteBtn.alpha = if (muteBtn.isEnabled) 1f else 0.45f
    }

    override fun onCaption(who: String, text: String, done: Boolean) {
        if (done) {
            committed.append(if (who == "user") "You" else "DaxotronG").append(": ").append(text).append("\n\n")
            if (who == "user") liveUser = "" else liveAssistant = ""
        } else if (who == "user") liveUser = text else liveAssistant = text
        render()
    }

    override fun onNotice(text: String) { toast(text); refreshBanner() }

    private fun render() {
        val content = StringBuilder(committed)
        if (liveUser.isNotEmpty()) content.append("You: ").append(liveUser).append("\n\n")
        if (liveAssistant.isNotEmpty()) content.append("DaxotronG: ").append(liveAssistant).append("\n\n")
        transcript.text = if (content.isEmpty()) {
            "Your conversation will appear here.\n\nTry a voice session or send a message."
        } else content.toString()
        scroll.post { scroll.fullScroll(ScrollView.FOCUS_DOWN) }
    }

    private fun refreshBanner() {
        val provider = Prefs.provider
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
                message = "Phone control is off. DaxotronG can talk and see, but won't tap or type."
                action = { startActivity(Intent(this, SettingsActivity::class.java)) }
            }
            else -> message = null
        }
        banner.visibility = if (message == null) View.GONE else View.VISIBLE
        banner.text = message.orEmpty()
        banner.setOnClickListener { action?.invoke() }
    }
}
