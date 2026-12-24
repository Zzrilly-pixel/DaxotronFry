package com.erictech.jarvis.android.ui

import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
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
import com.erictech.jarvis.android.control.PhoneTools
import com.erictech.jarvis.android.core.History
import com.erictech.jarvis.android.core.Prefs
import com.erictech.jarvis.android.core.Provider
import com.erictech.jarvis.android.core.ProviderFactory
import com.erictech.jarvis.android.core.Turn

class SettingsActivity : AppCompatActivity() {
    private lateinit var providerSpin: Spinner
    private lateinit var model: EditText
    private lateinit var key: EditText
    private lateinit var keyState: TextView
    private lateinit var localUrl: EditText
    private lateinit var liveModel: EditText
    private lateinit var liveVoice: EditText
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

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun label(t: String) = TextView(this).apply { text = t; setTextColor(Color.parseColor("#2EC4FF")); textSize = 14f; setPadding(0, dp(14), 0, dp(2)) }
    private fun note(t: String) = TextView(this).apply { text = t; setTextColor(Color.parseColor("#8FB4C7")); textSize = 12f }
    private fun edit(hint: String) = EditText(this).apply { this.hint = hint; setHintTextColor(Color.GRAY); setTextColor(Color.WHITE); setSingleLine(true) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "DaxotronFry settings"
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(24))
            setBackgroundColor(Color.parseColor("#080D17"))
        }

        col.addView(label("AI provider"))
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
        col.addView(Button(this).apply { text = "Get a key"; isAllCaps = false; setOnClickListener {
            val l = current.keyLink
            if (l.isNotEmpty()) startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(l)))
        } })
        col.addView(note("Keys are stored encrypted on this phone (Android Keystore), only sent to the provider you chose, and never written to logs. Providers charge for usage or limit free tiers; DaxotronFry doesn't make any of them free."))
        col.addView(label("Custom endpoint (optional)"))
        endpoint = edit("blank = the provider's own URL"); col.addView(endpoint)
        col.addView(note("Override the base URL for the selected provider: a proxy, a self-hosted gateway or a regional endpoint. Gemini and Claude use their native APIs and ignore this."))
        val testBtn = Button(this).apply { text = "Test connection"; isAllCaps = false }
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

        col.addView(label("Customization"))
        custom = EditText(this).apply {
            hint = "e.g. Always answer in Bengali. Keep replies under three sentences."
            setHintTextColor(Color.GRAY); setTextColor(Color.WHITE); textSize = 14f
            minLines = 2; gravity = Gravity.TOP or Gravity.START
            setPadding(dp(10), dp(10), dp(10), dp(10))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#0F1B2A")); cornerRadius = dp(14).toFloat(); setStroke(dp(1), Color.parseColor("#273D50"))
            }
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

        col.addView(label("Live voice (Gemini Live)"))
        liveModel = edit("Live model"); liveModel.setText(Prefs.liveModel); col.addView(liveModel)
        liveVoice = edit("Voice name"); liveVoice.setText(Prefs.liveVoice); col.addView(liveVoice)
        col.addView(note("Uses your Gemini key. Model default is what the desktop Jarvis uses; change it if Google renames or retires it."))

        col.addView(label("Voice (classic mode)"))
        langSpin = Spinner(this).apply { adapter = ArrayAdapter(this@SettingsActivity, android.R.layout.simple_spinner_dropdown_item, langs.map { it.second }) }
        langSpin.setSelection(langs.indexOfFirst { it.first == Prefs.language }.coerceAtLeast(0))
        col.addView(langSpin)
        col.addView(note("Speech rate"))
        rate = SeekBar(this).apply { max = 20; progress = ((Prefs.speechRate - 0.5f) * 10).toInt().coerceIn(0, 20) }; col.addView(rate)
        col.addView(note("Pitch"))
        pitch = SeekBar(this).apply { max = 20; progress = ((Prefs.speechPitch - 0.5f) * 10).toInt().coerceIn(0, 20) }; col.addView(pitch)
        conv = SwitchCompat(this).apply { text = "Keep listening after each answer"; setTextColor(Color.WHITE); isChecked = Prefs.conversationMode }; col.addView(conv)
        col.addView(note("Classic voice is turn-by-turn (listen, think, speak) and uses Android's own speech services. Bengali needs a Bengali voice installed in Android's text-to-speech settings."))

        col.addView(label("Phone control"))
        allow = SwitchCompat(this).apply { text = "Allow DaxotronFry to act on my phone"; setTextColor(Color.WHITE); isChecked = Prefs.allowActions }; col.addView(allow)
        col.addView(note("Needs DaxotronFry turned on in Android Accessibility settings. Off by default."))
        col.addView(Button(this).apply { text = "Open Accessibility settings"; isAllCaps = false; setOnClickListener { startActivity(PhoneTools.accessibilitySettingsIntent()) } })
        skip = SwitchCompat(this).apply { text = "Don't ask before delete / send / pay taps"; setTextColor(Color.WHITE); isChecked = Prefs.skipAllow }; col.addView(skip)
        col.addView(note("Not recommended. Money apps, password fields and password managers stay protected either way."))

        col.addView(label("GitHub"))
        ghToken = edit("personal-access token").apply { inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD }; col.addView(ghToken)
        col.addView(note("Stored encrypted like your AI keys, and only ever sent to api.github.com. Browsing needs read access; committing needs write access plus the switch below."))
        ghRepo = edit("owner/name"); ghRepo.setText(Prefs.githubRepo); col.addView(ghRepo)
        ghWrite = SwitchCompat(this).apply { text = "Allow GitHub write (commit / delete / branch / pull request)"; setTextColor(Color.WHITE); isChecked = Prefs.githubAllowWrite }; col.addView(ghWrite)
        col.addView(Button(this).apply { text = "Open GitHub workspace"; isAllCaps = false; setOnClickListener { startActivity(Intent(this@SettingsActivity, GitHubActivity::class.java)) } })

        col.addView(label("Screen sharing cost"))
        intervalSpin = Spinner(this).apply { adapter = ArrayAdapter(this@SettingsActivity, android.R.layout.simple_spinner_dropdown_item, intervals.map { it.second }) }
        intervalSpin.setSelection(intervals.indexOfFirst { it.first == Prefs.frameIntervalMs }.coerceAtLeast(0)); col.addView(intervalSpin)
        qualitySpin = Spinner(this).apply { adapter = ArrayAdapter(this@SettingsActivity, android.R.layout.simple_spinner_dropdown_item, qualities.map { it.second }) }
        qualitySpin.setSelection(qualities.indexOfFirst { it.first == Prefs.frameMaxDim }.coerceAtLeast(0)); col.addView(qualitySpin)
        col.addView(note("Live mode only sends a picture when the screen visibly changed, and slows down when nothing changes."))

        col.addView(label("History"))
        col.addView(Button(this).apply { text = "Clear conversation history"; isAllCaps = false; setOnClickListener { History.clear(); Toast.makeText(this@SettingsActivity, "History cleared", Toast.LENGTH_SHORT).show() } })

        setContentView(ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#080D17"))
            addView(col)
        })

        providerSpin.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                saveProviderFields(); current = Provider.values()[pos]; loadProviderFields()
            }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
        loadProviderFields()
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

    private fun saveProviderFields() {
        Prefs.setModel(current, model.text.toString())
        if (::endpoint.isInitialized) Prefs.setBaseUrl(current, endpoint.text.toString())
        val k = key.text.toString().trim()
        if (k.isNotEmpty() && !Prefs.setApiKey(current, k)) Toast.makeText(this, "Couldn't save the key: secure storage unavailable.", Toast.LENGTH_LONG).show()
    }

    override fun onPause() {
        saveProviderFields()
        Prefs.provider = current
        Prefs.localBaseUrl = localUrl.text.toString()
        Prefs.liveModel = liveModel.text.toString().ifBlank { "gemini-3.8-live" }
        Prefs.liveVoice = liveVoice.text.toString().ifBlank { "Charon" }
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
