package com.erictech.jarvis.android.ui

import android.Manifest
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.GradientDrawable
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
import androidx.core.view.WindowCompat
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
    private lateinit var talk: Button
    private lateinit var liveVoice: Button
    private lateinit var liveScreen: Button
    private lateinit var pause: Button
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

    private fun surface(color: Int, radius: Int = 20, stroke: Int = 0): GradientDrawable =
        Palette.surface(resources.displayMetrics.density, color, radius, stroke)

    private fun label(text: String, color: Int = Palette.MUTED, size: Float = 12f) = TextView(this).apply {
        this.text = text
        setTextColor(color)
        textSize = size
    }

    private fun button(
        text: String,
        fill: Int = Palette.CARD_SOFT,
        textColor: Int = Palette.INK,
        onClick: () -> Unit,
    ) = Button(this).apply {
        this.text = text
        isAllCaps = false
        textSize = 14f
        setTextColor(textColor)
        minHeight = dp(48)
        setPadding(dp(10), dp(6), dp(10), dp(6))
        val needsBorder = fill == Palette.CARD_SOFT || fill == Palette.CARD
        background = surface(fill, 15, if (needsBorder) Palette.BORDER else 0)
        setOnClickListener { onClick() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Palette.BG
        window.navigationBarColor = Palette.BG
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = true
            isAppearanceLightNavigationBars = true
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(12), dp(18), dp(10))
            setBackgroundColor(Palette.BG)
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val brand = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        brand.addView(TextView(this).apply {
            text = "DAXOTRONFRY"
            textSize = 21f
            letterSpacing = 0.1f
            setTextColor(Palette.ACCENT)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        })
        brand.addView(label("YOUR POCKET AI COMPANION", Palette.MUTED, 10f))
        header.addView(brand, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(button("GitHub") { startActivity(Intent(this, GitHubActivity::class.java)) },
            LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(6) })
        header.addView(button("Settings") { startActivity(Intent(this, SettingsActivity::class.java)) })
        root.addView(header)

        val hero = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(8), dp(16), dp(8))
            background = surface(Palette.CARD, 22, Palette.BORDER)
        }
        orb = OrbView(this)
        hero.addView(orb, LinearLayout.LayoutParams(dp(112), dp(112)))
        val heroCopy = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), 0, 0, 0)
        }
        heroCopy.addView(TextView(this).apply {
            text = "Ready when you are"
            textSize = 17f
            setTextColor(Palette.INK)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        })
        status = label("Ask, speak, or share your screen", Palette.MUTED, 13f).apply {
            setPadding(0, dp(5), 0, 0)
        }
        heroCopy.addView(status)
        hero.addView(heroCopy, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(hero, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) })

        val sessionCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(15), dp(12), dp(15), dp(12))
            background = surface(Palette.CARD, 18, Palette.BORDER)
        }
        sessionCard.addView(label("ACTIVE SESSION", Palette.MUTED, 10f))
        screenLine = TextView(this).apply {
            text = "Screen not shared"
            textSize = 14f
            setTextColor(Palette.INK)
            setPadding(0, dp(5), 0, 0)
        }
        sessionCard.addView(screenLine)
        root.addView(sessionCard, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })

        banner = TextView(this).apply {
            textSize = 12f
            setTextColor(Palette.AMBER)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = surface(Palette.AMBER_SOFT, 14, Palette.BORDER)
            visibility = View.GONE
        }
        root.addView(banner, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })

        val historyCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(8))
            background = surface(Palette.CARD, 18, Palette.BORDER)
        }
        historyCard.addView(label("CONVERSATION", Palette.MUTED, 10f))
        transcript = TextView(this).apply {
            textSize = 14f
            setTextColor(Palette.INK)
            setTextIsSelectable(true)
            setPadding(0, dp(10), 0, dp(8))
            setLineSpacing(dp(2).toFloat(), 1f)
        }
        scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(transcript)
        }
        historyCard.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(historyCard, LinearLayout.LayoutParams(-1, 0, 1f).apply {
            topMargin = dp(10)
            bottomMargin = dp(10)
        })

        val voiceRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        talk = button("Talk", Palette.ACCENT, Palette.CARD) { onTalk() }
        liveVoice = button("Live voice", Palette.ACCENT_SOFT, Palette.ACCENT_DARK) { onLiveVoice() }
        voiceRow.addView(talk, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(6) })
        voiceRow.addView(liveVoice, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(6) })
        root.addView(voiceRow)

        val screenRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(7), 0, dp(5))
        }
        liveScreen = button("Share screen") { onLiveScreen() }
        pause = button("Pause") { onPause2() }
        screenRow.addView(liveScreen, LinearLayout.LayoutParams(0, -2, 1.5f).apply { rightMargin = dp(6) })
        screenRow.addView(pause, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(6) })
        root.addView(screenRow)

        val inputRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        input = EditText(this).apply {
            hint = "Write a message..."
            setHintTextColor(Palette.FAINT)
            setTextColor(Palette.INK)
            textSize = 14f
            maxLines = 2
            imeOptions = EditorInfo.IME_ACTION_SEND
            background = surface(Palette.CARD, 15, Palette.BORDER)
            setPadding(dp(13), dp(5), dp(13), dp(5))
            setOnEditorActionListener { _, action, _ ->
                if (action == EditorInfo.IME_ACTION_SEND) { send(); true } else false
            }
        }
        inputRow.addView(input, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(8) })
        inputRow.addView(button("Send", Palette.ACCENT, Palette.CARD) { send() })
        root.addView(inputRow)
        root.addView(button("Stop all sessions", Palette.DANGER_SOFT, Palette.DANGER) {
            JarvisService.send(this, JarvisService.A_STOP_ALL)
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })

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
        screenLine.setTextColor(if (screen == "active") Palette.GREEN else Palette.INK)
        liveScreen.text = if (screen == "off") "Share screen" else "Stop screen share"
        pause.text = if (screen == "paused") "Resume" else "Pause"
        pause.isEnabled = screen != "off"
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
