package com.erictech.jarvis.android.ui

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.text.InputType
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
import com.erictech.jarvis.android.core.ProviderError
import com.erictech.jarvis.android.core.ProviderFactory
import com.erictech.jarvis.android.core.Turn

class SettingsActivity : AppCompatActivity() {
    private lateinit var providerSpin: Spinner
    private lateinit var model: EditText
    private lateinit var key: EditText
    private lateinit var keyState: TextView
    private lateinit var baseUrl: EditText
    private lateinit var localUrl: EditText
    private lateinit var custom: EditText
    private lateinit var maxTokens: EditText
    private lateinit var temperature: EditText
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
    private lateinit var ghToken: EditText
    private lateinit var ghState: TextView
    private lateinit var ghRepo: EditText
    private lateinit var ghBranch: EditText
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
        title = "DaxotronQa settings"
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
        col.addView(note("Keys are stored encrypted on this phone (Android Keystore), only sent to the provider you chose, and never written to logs. Providers charge for usage or limit free tiers; DaxotronQa doesn't make any of them free."))
        col.addView(Button(this).apply { text = "Test connection"; isAllCaps = false; setOnClickListener { testConnection() } })

        col.addView(label("Custom endpoint (optional)"))
        baseUrl = edit("leave blank to use the provider's default"); col.addView(baseUrl)
        col.addView(note("Advanced / self-hosting: send this provider to a proxy, gateway or self-hosted server. Applies to whichever provider is selected above."))

        col.addView(label("Local server (Local provider only)"))
        localUrl = edit("http://192.168.0.10:11434/v1"); localUrl.setText(Prefs.localBaseUrl); col.addView(localUrl)
        col.addView(note("An OpenAI-compatible server on your network (Ollama, LM Studio). The model must handle images and tool calls. This phone is too small to run one itself."))

        col.addView(label("Customization"))
        custom = EditText(this).apply {
            hint = "Extra instructions for DaxotronQa (optional)"; setHintTextColor(Color.GRAY); setTextColor(Color.WHITE)
            setText(Prefs.customInstructions); minLines = 2; maxLines = 5
            background = null; setPadding(0, dp(6), 0, dp(6))
        }; col.addView(custom)
        col.addView(note("Added to DaxotronQa's standing instructions, e.g. 'always answer in Bengali' or 'call me boss'."))
        col.addView(label("Max reply length (tokens, 0 = provider default)"))
        maxTokens = edit("0"); maxTokens.inputType = InputType.TYPE_CLASS_NUMBER
        maxTokens.setText(Prefs.maxTokens.takeIf { it > 0 }?.toString() ?: ""); col.addView(maxTokens)
        col.addView(label("Temperature (-1 = provider default, 0-2)"))
        temperature = edit("-1"); temperature.inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or InputType.TYPE_NUMBER_FLAG_DECIMAL
        temperature.setText(Prefs.temperature.takeIf { it >= 0f }?.toString() ?: ""); col.addView(temperature)
        col.addView(note("Lower = more focused, higher = more creative. Leave blank/-1 to let the provider decide."))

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
        allow = SwitchCompat(this).apply { text = "Allow DaxotronQa to act on my phone"; setTextColor(Color.WHITE); isChecked = Prefs.allowActions }; col.addView(allow)
        col.addView(note("Needs DaxotronQa turned on in Android Accessibility settings. Off by default."))
        col.addView(Button(this).apply { text = "Open Accessibility settings"; isAllCaps = false; setOnClickListener { startActivity(PhoneTools.accessibilitySettingsIntent()) } })
        skip = SwitchCompat(this).apply { text = "Don't ask before delete / send / pay taps"; setTextColor(Color.WHITE); isChecked = Prefs.skipAllow }; col.addView(skip)
        col.addView(note("Not recommended. Money apps, password fields and password managers stay protected either way."))

        col.addView(label("Screen sharing cost"))
        intervalSpin = Spinner(this).apply { adapter = ArrayAdapter(this@SettingsActivity, android.R.layout.simple_spinner_dropdown_item, intervals.map { it.second }) }
        intervalSpin.setSelection(intervals.indexOfFirst { it.first == Prefs.frameIntervalMs }.coerceAtLeast(0)); col.addView(intervalSpin)
        qualitySpin = Spinner(this).apply { adapter = ArrayAdapter(this@SettingsActivity, android.R.layout.simple_spinner_dropdown_item, qualities.map { it.second }) }
        qualitySpin.setSelection(qualities.indexOfFirst { it.first == Prefs.frameMaxDim }.coerceAtLeast(0)); col.addView(qualitySpin)
        col.addView(note("Live mode only sends a picture when the screen visibly changed, and slows down when nothing changes."))

        col.addView(label("GitHub"))
        ghToken = edit("personal access token").apply { inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD }
        col.addView(ghToken)
        ghState = note(""); col.addView(ghState)
        col.addView(Button(this).apply { text = "Save token & load my repositories"; isAllCaps = false; setOnClickListener {
            val t = ghToken.text.toString().trim()
            if (t.isNotEmpty() && !Prefs.setGithubToken(t)) { Toast.makeText(this@SettingsActivity, "Couldn't save the token: secure storage unavailable.", Toast.LENGTH_LONG).show(); return@setOnClickListener }
            Toast.makeText(this@SettingsActivity, if (Prefs.hasGithubToken()) "Token saved. Opening the GitHub workspace." else "No token saved yet.", Toast.LENGTH_SHORT).show()
            startActivity(Intent(this@SettingsActivity, GitHubActivity::class.java))
        } })
        col.addView(note("Create a token at github.com/settings/tokens: classic with the 'repo' scope, or a fine-grained token with Contents read & write. It is stored encrypted and only ever sent to GitHub."))
        ghRepo = edit("owner/name"); ghRepo.setText(Prefs.githubRepo); col.addView(ghRepo)
        ghBranch = edit("branch (blank = the repo's default)"); ghBranch.setText(Prefs.githubBranch); col.addView(ghBranch)
        ghWrite = SwitchCompat(this).apply { text = "Allow DaxotronQa to write to this repository"; setTextColor(Color.WHITE); isChecked = Prefs.githubAllowWrite }; col.addView(ghWrite)
        col.addView(note("Off by default. When on, DaxotronQa can commit its fixes to a branch (never a force push). You can still review every change in the workspace."))
        col.addView(Button(this).apply { text = "Open GitHub workspace"; isAllCaps = false; setOnClickListener { startActivity(Intent(this@SettingsActivity, GitHubActivity::class.java)) } })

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
        ghState.text = when {
            Prefs.hasGithubToken() -> "A token is saved (hidden). Paste a new one to replace it."
            Prefs.secretError != null -> Prefs.secretError
            else -> "No token saved yet."
        }
    }

    private fun loadProviderFields() {
        model.setText(Prefs.model(current))
        key.setText("")
        baseUrl.setText(Prefs.baseUrlOverride(current))
        keyState.text = when {
            current == Provider.LOCAL -> "No key needed for most local servers (optional)."
            Prefs.apiKey(current).isNotBlank() -> "A key is saved (hidden). Paste a new one to replace it."
            Prefs.secretError != null -> Prefs.secretError
            else -> "No key saved yet."
        }
    }

    private fun saveProviderFields() {
        Prefs.setModel(current, model.text.toString())
        Prefs.setBaseUrl(current, baseUrl.text.toString())
        val k = key.text.toString().trim()
        if (k.isNotEmpty() && !Prefs.setApiKey(current, k)) Toast.makeText(this, "Couldn't save the key: secure storage unavailable.", Toast.LENGTH_LONG).show()
    }

    /** Sends a tiny message to the chosen provider so the user can tell if the key, endpoint and network work. */
    private fun testConnection() {
        saveProviderFields()
        Prefs.provider = current
        val p = current
        val (chat, err) = ProviderFactory.create(p)
        if (chat == null) { Toast.makeText(this, err ?: "No provider set up.", Toast.LENGTH_LONG).show(); return }
        Toast.makeText(this, "Testing ${p.label}...", Toast.LENGTH_SHORT).show()
        Thread {
            val message = try {
                val reply = chat.complete("You are a connectivity test.", listOf(Turn.User("Reply with the single word: ready")), emptyList())
                "Connected to ${p.label}. It replied: \"${reply.text.take(80)}\""
            } catch (e: ProviderError) {
                "Failed: ${e.message}"
            } catch (e: Exception) {
                "Failed: ${e.message ?: e.javaClass.simpleName}"
            }
            runOnUiThread { Toast.makeText(this, message, Toast.LENGTH_LONG).show() }
        }.start()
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
        Prefs.customInstructions = custom.text.toString()
        Prefs.maxTokens = maxTokens.text.toString().trim().toIntOrNull() ?: 0
        Prefs.temperature = temperature.text.toString().trim().toFloatOrNull() ?: -1f
        Prefs.githubRepo = ghRepo.text.toString()
        Prefs.githubBranch = ghBranch.text.toString()
        Prefs.githubAllowWrite = ghWrite.isChecked
        val gt = ghToken.text.toString().trim()
        if (gt.isNotEmpty() && !Prefs.setGithubToken(gt)) Toast.makeText(this, "Couldn't save the GitHub token: secure storage unavailable.", Toast.LENGTH_LONG).show()
        super.onPause()
    }
}
