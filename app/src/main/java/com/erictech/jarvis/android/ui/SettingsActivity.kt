package com.erictech.jarvis.android.ui

import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.view.WindowCompat
import com.erictech.jarvis.android.control.PhoneTools
import com.erictech.jarvis.android.core.History
import com.erictech.jarvis.android.core.Prefs
import com.erictech.jarvis.android.core.Provider
import com.erictech.jarvis.android.core.ProviderFactory
import com.erictech.jarvis.android.core.Turn
import com.erictech.jarvis.android.voice.PcmPlayer
import kotlin.math.PI
import kotlin.math.sin

class SettingsActivity : AppCompatActivity() {
    private lateinit var providerSpin: Spinner
    private lateinit var model: EditText
    private lateinit var key: EditText
    private lateinit var keyState: TextView
    private lateinit var localUrl: EditText
    private lateinit var liveModel: EditText
    private lateinit var liveVoice: EditText
    private lateinit var liveKey: EditText
    private lateinit var liveKeyState: TextView
    private lateinit var volume: SeekBar
    private lateinit var volumeState: TextView
    private lateinit var boostSpin: Spinner
    private lateinit var langSpin: Spinner
    private lateinit var rate: SeekBar
    private lateinit var pitch: SeekBar
    private lateinit var conv: SwitchCompat
    private lateinit var allow: SwitchCompat
    private lateinit var skip: SwitchCompat
    private lateinit var intervalSpin: Spinner
    private lateinit var qualitySpin: Spinner
    private lateinit var endpoint: EditText
    private lateinit var custom: EditText
    private lateinit var maxTokens: EditText
    private lateinit var temperature: EditText
    private lateinit var ghToken: EditText
    private lateinit var ghRepo: EditText
    private lateinit var ghWrite: SwitchCompat
    private var current = Prefs.provider

    private val langs = listOf("" to "Automatic (follows the phone; Bengali text is detected)", "en-US" to "English", "bn-BD" to "Bengali (বাংলা)")
    private val intervals = listOf(1000L to "Every 1 s (more data and battery)", 2000L to "Every 2 s (default)", 4000L to "Every 4 s (saves data)")
    private val qualities = listOf(480 to "Small (480 px, lowest data)", 640 to "Medium (640 px, default)", 800 to "Large (800 px, reads small text better)")
    private val boosts = listOf(
        1.0f to "Off (normal loudness)",
        1.8f to "Loud (\u00d71.8)",
        2.5f to "Very loud (\u00d72.5)",
        4.0f to "Extremely loud (\u00d74, may distort)",
    )
    private var testPlayer: PcmPlayer? = null

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun surface(fill: Int, radius: Int, stroke: Int = 0): GradientDrawable =
        Palette.surface(resources.displayMetrics.density, fill, radius, stroke)

    /** A big grouping header, e.g. "AI provider". */
    private fun section(t: String) = TextView(this).apply {
        text = t
        setTextColor(Palette.INK)
        textSize = 16f
        typeface = android.graphics.Typeface.DEFAULT_BOLD
        setPadding(0, dp(22), 0, dp(4))
    }

    /** A small caption sitting above a control. */
    private fun label(t: String) = TextView(this).apply { text = t; setTextColor(Palette.MUTED); textSize = 12f; setPadding(0, dp(12), 0, dp(3)) }
    private fun note(t: String) = TextView(this).apply { text = t; setTextColor(Palette.FAINT); textSize = 12f; setPadding(0, dp(4), 0, 0) }

    private fun edit(hint: String) = EditText(this).apply {
        this.hint = hint
        setHintTextColor(Palette.FAINT)
        setTextColor(Palette.INK)
        textSize = 14f
        setSingleLine(true)
        setPadding(dp(12), dp(10), dp(12), dp(10))
        background = surface(Palette.CARD, 14, Palette.BORDER)
    }

    private fun button(text: String, fill: Int = Palette.CARD_SOFT, textColor: Int = Palette.INK, onClick: () -> Unit) = Button(this).apply {
        this.text = text
        isAllCaps = false
        textSize = 14f
        setTextColor(textColor)
        minHeight = dp(48)
        setPadding(dp(10), dp(6), dp(10), dp(6))
        val bordered = fill == Palette.CARD_SOFT || fill == Palette.CARD
        background = surface(fill, 15, if (bordered) Palette.BORDER else 0)
        setOnClickListener { onClick() }
    }

    private fun switch(text: String, checked: Boolean) = SwitchCompat(this).apply {
        this.text = text
        setTextColor(Palette.INK)
        isChecked = checked
        setPadding(0, dp(8), 0, dp(8))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "DaxotronFry settings"
        window.statusBarColor = Palette.BG
        window.navigationBarColor = Palette.BG
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = true
            isAppearanceLightNavigationBars = true
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(8), dp(18), dp(32))
            setBackgroundColor(Palette.BG)
        }

        col.addView(section("AI provider"))
        providerSpin = Spinner(this).apply { adapter = ArrayAdapter(this@SettingsActivity, android.R.layout.simple_spinner_dropdown_item, Provider.values().map { it.label }) }
        providerSpin.setSelection(Provider.values().indexOf(current))
        col.addView(providerSpin)
        col.addView(label("Model"))
        model = edit("model name"); col.addView(model)
        col.addView(note("You pick the model; names change over time, so edit this if a provider renames it."))
        col.addView(label("API key"))
        key = edit("paste your key").apply { inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD }
        col.addView(key)
        keyState = note(""); col.addView(keyState)
        col.addView(button("Get a key") {
            val l = current.keyLink
            if (l.isNotEmpty()) startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(l)))
        })
        col.addView(note("Keys are stored encrypted on this phone (Android Keystore), only sent to the provider you chose, and never written to logs. Providers charge for usage or limit free tiers; DaxotronFry doesn't make any of them free."))
        col.addView(label("Custom endpoint (optional)"))
        endpoint = edit("blank = the provider's own URL"); col.addView(endpoint)
        col.addView(note("Override the base URL for the selected provider: a proxy, a self-hosted gateway or a regional endpoint. Gemini and Claude use their native APIs and ignore this."))
        val testBtn = button("Test connection") {}
        testBtn.setOnClickListener {
            saveProviderFields()
            val (prov, err) = ProviderFactory.create(current)
            if (prov == null) { Toast.makeText(this, err ?: "No provider configured.", Toast.LENGTH_LONG).show(); return@setOnClickListener }
            testBtn.isEnabled = false; testBtn.text = "Testing\u2026"
            Thread {
                val msg = try {
                    val reply = prov.complete("You are a connection test. Reply with the single word OK.", listOf(Turn.User("Say OK.")), emptyList())
                    "Connected to ${current.label}: \"${reply.text.take(80)}\""
                } catch (e: Exception) { "Test failed: ${e.message ?: e.javaClass.simpleName}" }
                runOnUiThread { testBtn.isEnabled = true; testBtn.text = "Test connection"; Toast.makeText(this, msg, Toast.LENGTH_LONG).show() }
            }.start()
        }
        col.addView(testBtn)
        col.addView(label("Local server (Local provider only)"))
        localUrl = edit("http://192.168.0.10:11434/v1"); localUrl.setText(Prefs.localBaseUrl); col.addView(localUrl)
        col.addView(note("An OpenAI-compatible server on your network (Ollama, LM Studio). The model must handle images and tool calls. This phone is too small to run one itself."))

        col.addView(section("Customization"))
        custom = EditText(this).apply {
            hint = "e.g. Always answer in Bengali. Keep replies under three sentences."
            setHintTextColor(Palette.FAINT); setTextColor(Palette.INK); textSize = 14f
            minLines = 2; gravity = Gravity.TOP or Gravity.START
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = surface(Palette.CARD, 14, Palette.BORDER)
            setText(Prefs.customInstructions)
        }
        col.addView(custom)
        col.addView(note("Added to the system prompt for every provider. Good for tone, language and house rules."))
        col.addView(label("Max reply length (tokens \u00b7 0 = provider default)"))
        maxTokens = edit("0").apply { inputType = InputType.TYPE_CLASS_NUMBER; setText(Prefs.maxTokens.toString()) }
        col.addView(maxTokens)
        col.addView(label("Temperature (-1 = provider default \u00b7 0 focused \u2026 2 creative)"))
        temperature = edit("-1").apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED
            setText(Prefs.temperature.toString())
        }
        col.addView(temperature)

        col.addView(section("Live voice (Gemini Live)"))
        liveModel = edit("Live model"); liveModel.setText(Prefs.liveModel); col.addView(liveModel)
        liveVoice = edit("Voice name"); liveVoice.setText(Prefs.liveVoice); col.addView(liveVoice)
        col.addView(label("Gemini Live API key (optional)"))
        liveKey = edit("leave blank to use your Gemini key").apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        col.addView(liveKey)
        liveKeyState = note(""); col.addView(liveKeyState)
        col.addView(note("Live voice can run on its own dedicated Gemini key \u2014 handy to use a second Google account or a separate free quota. Leave it blank and Live falls back to the Gemini key from the AI provider section. Stored encrypted like every other key."))
        col.addView(note("Model default is what the desktop Jarvis uses; change it if Google renames or retires it."))

        col.addView(section("Voice volume"))
        col.addView(note("How loud DaxotronFry speaks \u2014 applied to both Live voice and the classic text-to-speech."))
        volumeState = label("Voice volume \u2014 ${(Prefs.voiceVolume * 100).toInt()}%")
        col.addView(volumeState)
        volume = SeekBar(this).apply {
            max = 100
            progress = (Prefs.voiceVolume * 100).toInt().coerceIn(0, 100)
        }
        volume.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                volumeState.text = "Voice volume \u2014 $progress%"
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })
        col.addView(volume)

        col.addView(section("Voice loudness boost"))
        col.addView(note("The single best fix if the Live Gemini voice is too quiet: Live now plays through the loud media/loudspeaker path instead of the quiet voice-call path, and this boost amplifies it further past the normal volume ceiling."))
        col.addView(label("Loudness boost for the Live voice"))
        boostSpin = Spinner(this).apply { adapter = ArrayAdapter(this@SettingsActivity, android.R.layout.simple_spinner_dropdown_item, boosts.map { it.second }) }
        boostSpin.setSelection(boosts.indexOfFirst { it.first == Prefs.voiceBoost }.coerceAtLeast(0))
        col.addView(boostSpin)
        col.addView(note("Software gain applied to the voice. Turn it up until the voice is clearly loud; the very top setting is deliberately extreme and may sound a little distorted. Also make the phone's own media volume loud with the volume buttons."))
        col.addView(button("Test voice loudness") { playTestTone() })

        col.addView(section("Voice (classic mode)"))
        langSpin = Spinner(this).apply { adapter = ArrayAdapter(this@SettingsActivity, android.R.layout.simple_spinner_dropdown_item, langs.map { it.second }) }
        langSpin.setSelection(langs.indexOfFirst { it.first == Prefs.language }.coerceAtLeast(0))
        col.addView(langSpin)
        col.addView(label("Speech rate"))
        rate = SeekBar(this).apply { max = 20; progress = ((Prefs.speechRate - 0.5f) * 10).toInt().coerceIn(0, 20) }; col.addView(rate)
        col.addView(label("Pitch"))
        pitch = SeekBar(this).apply { max = 20; progress = ((Prefs.speechPitch - 0.5f) * 10).toInt().coerceIn(0, 20) }; col.addView(pitch)
        conv = switch("Keep listening after each answer", Prefs.conversationMode); col.addView(conv)
        col.addView(note("Classic voice is turn-by-turn (listen, think, speak) and uses Android's own speech services. Bengali needs a Bengali voice installed in Android's text-to-speech settings."))

        col.addView(section("Phone control"))
        allow = switch("Allow DaxotronFry to act on my phone", Prefs.allowActions); col.addView(allow)
        col.addView(note("Needs DaxotronFry turned on in Android Accessibility settings. Off by default."))
        col.addView(button("Open Accessibility settings") { startActivity(PhoneTools.accessibilitySettingsIntent()) })
        skip = switch("Don't ask before delete / send / pay taps", Prefs.skipAllow); col.addView(skip)
        col.addView(note("Not recommended. Money apps, password fields and password managers stay protected either way."))

        col.addView(section("GitHub"))
        ghToken = edit("personal-access token").apply { inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD }; col.addView(ghToken)
        col.addView(note("Stored encrypted like your AI keys, and only ever sent to api.github.com. Browsing needs read access; committing needs write access plus the switch below."))
        ghRepo = edit("owner/name"); ghRepo.setText(Prefs.githubRepo); col.addView(ghRepo)
        ghWrite = switch("Allow GitHub write (commit / delete / branch / pull request)", Prefs.githubAllowWrite); col.addView(ghWrite)
        col.addView(button("Open GitHub workspace") { startActivity(Intent(this@SettingsActivity, GitHubActivity::class.java)) })

        col.addView(section("Screen sharing cost"))
        intervalSpin = Spinner(this).apply { adapter = ArrayAdapter(this@SettingsActivity, android.R.layout.simple_spinner_dropdown_item, intervals.map { it.second }) }
        intervalSpin.setSelection(intervals.indexOfFirst { it.first == Prefs.frameIntervalMs }.coerceAtLeast(0)); col.addView(intervalSpin)
        qualitySpin = Spinner(this).apply { adapter = ArrayAdapter(this@SettingsActivity, android.R.layout.simple_spinner_dropdown_item, qualities.map { it.second }) }
        qualitySpin.setSelection(qualities.indexOfFirst { it.first == Prefs.frameMaxDim }.coerceAtLeast(0)); col.addView(qualitySpin)
        col.addView(note("Live mode only sends a picture when the screen visibly changed, and slows down when nothing changes."))

        col.addView(section("History"))
        col.addView(button("Clear conversation history", Palette.DANGER_SOFT, Palette.DANGER) { History.clear(); Toast.makeText(this@SettingsActivity, "History cleared", Toast.LENGTH_SHORT).show() })

        setContentView(ScrollView(this).apply {
            setBackgroundColor(Palette.BG)
            addView(col)
        })

        providerSpin.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                saveProviderFields(); current = Provider.values()[pos]; loadProviderFields()
            }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
        loadProviderFields()
        refreshLiveKeyState()
    }

    private fun loadProviderFields() {
        model.setText(Prefs.model(current))
        endpoint.setText(Prefs.baseUrlOverride(current))
        key.setText("")
        keyState.text = when {
            current == Provider.LOCAL -> "No key needed for most local servers (optional)."
            Prefs.apiKey(current).isNotBlank() -> "A key is saved (hidden). Paste a new one to replace it."
            Prefs.secretError != null -> Prefs.secretError
            else -> "No key saved yet."
        }
    }

    /** Explains where Live voice gets its key from, given what is saved right now. */
    private fun refreshLiveKeyState() {
        liveKeyState.text = when {
            Prefs.liveApiKey().isNotBlank() -> "A dedicated Live key is saved (hidden). Paste a new one to replace it."
            Prefs.apiKey(Provider.GEMINI).isNotBlank() -> "No dedicated Live key \u2014 Live is using your Gemini key above."
            Prefs.secretError != null -> Prefs.secretError
            else -> "No Live key yet. Live voice needs a Gemini key."
        }
    }

    private fun saveProviderFields() {
        Prefs.setModel(current, model.text.toString())
        if (::endpoint.isInitialized) Prefs.setBaseUrl(current, endpoint.text.toString())
        val k = key.text.toString().trim()
        if (k.isNotEmpty() && !Prefs.setApiKey(current, k)) Toast.makeText(this, "Couldn't save the key: secure storage unavailable.", Toast.LENGTH_LONG).show()
    }

    /** Plays a short beep through the same Live voice path (media/loudspeaker + gain) so the user can hear the loudness now. */
    private fun playTestTone() {
        testPlayer?.stop()
        val p = PcmPlayer(
            rate = 24000,
            volume = { volume.progress / 100f },
            boost = { boosts[boostSpin.selectedItemPosition].first },
        )
        testPlayer = p
        p.start()
        p.play(testTone())
        Handler(Looper.getMainLooper()).postDelayed({
            p.stop()
            if (testPlayer === p) testPlayer = null
        }, 1700)
    }

    /** A short rising three-note tone at 24 kHz, 16-bit mono, with short fades so it never clicks. */
    private fun testTone(): ByteArray {
        val rate = 24000
        val notes = listOf(523.25, 659.25, 783.99) // C5, E5, G5
        val noteMs = 380
        val gapMs = 40
        val totalMs = notes.size * (noteMs + gapMs)
        val n = rate * totalMs / 1000
        val out = ByteArray(n * 2)
        val fade = rate / 200 // 5 ms
        for (i in 0 until n) {
            val ms = i * 1000L / rate
            val slot = (ms / (noteMs + gapMs)).toInt()
            val inSlot = ms - slot.toLong() * (noteMs + gapMs)
            var sample = 0f
            if (slot < notes.size && inSlot < noteMs) {
                val pos = (inSlot * rate / 1000).toInt()
                val noteLen = rate * noteMs / 1000
                val env = when {
                    pos < fade -> pos.toFloat() / fade
                    pos > noteLen - fade -> (noteLen - pos).toFloat() / fade
                    else -> 1f
                }
                sample = sin(2.0 * PI * notes[slot] * (pos.toDouble() / rate)).toFloat() * env * 20000f
            }
            val s = sample.toInt().coerceIn(-32768, 32767)
            out[i * 2] = (s and 0xFF).toByte()
            out[i * 2 + 1] = ((s shr 8) and 0xFF).toByte()
        }
        return out
    }

    override fun onPause() {
        testPlayer?.stop(); testPlayer = null
        saveProviderFields()
        Prefs.provider = current
        Prefs.localBaseUrl = localUrl.text.toString()
        Prefs.liveModel = liveModel.text.toString().ifBlank { "gemini-3.8-live" }
        Prefs.liveVoice = liveVoice.text.toString().ifBlank { "Charon" }
        val lk = liveKey.text.toString().trim()
        if (lk.isNotEmpty() && !Prefs.setLiveApiKey(lk)) Toast.makeText(this, "Couldn't save the Live key: secure storage unavailable.", Toast.LENGTH_LONG).show()
        Prefs.voiceVolume = volume.progress / 100f
        Prefs.voiceBoost = boosts[boostSpin.selectedItemPosition].first
        Prefs.language = langs[langSpin.selectedItemPosition].first
        Prefs.speechRate = 0.5f + rate.progress / 10f
        Prefs.speechPitch = 0.5f + pitch.progress / 10f
        Prefs.conversationMode = conv.isChecked
        Prefs.allowActions = allow.isChecked
        Prefs.skipAllow = skip.isChecked
        Prefs.frameIntervalMs = intervals[intervalSpin.selectedItemPosition].first
        Prefs.frameMaxDim = qualities[qualitySpin.selectedItemPosition].first
        Prefs.customInstructions = custom.text.toString().trim()
        Prefs.maxTokens = maxTokens.text.toString().trim().toIntOrNull() ?: 0
        Prefs.temperature = temperature.text.toString().trim().toFloatOrNull() ?: -1f
        val ght = ghToken.text.toString().trim()
        if (ght.isNotEmpty()) Prefs.setGithubToken(ght)
        Prefs.githubRepo = ghRepo.text.toString().trim()
        Prefs.githubAllowWrite = ghWrite.isChecked
        super.onPause()
    }
}
