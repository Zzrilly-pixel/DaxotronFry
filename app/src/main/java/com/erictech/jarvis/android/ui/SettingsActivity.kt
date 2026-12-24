package com.erictech.jarvis.android.ui

import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.view.WindowCompat
import com.erictech.jarvis.android.R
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

    private fun round(color: Int, radius: Int, strokeWidth: Int = 0, strokeColor: Int = 0) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
        if (strokeWidth > 0) setStroke(dp(strokeWidth), strokeColor)
    }

    private fun field(t: String) = TextView(this).apply {
        text = t
        setTextColor(Palette.INK)
        textSize = 14f
        setPadding(0, dp(14), 0, dp(4))
    }

    private fun note(t: String) = TextView(this).apply {
        text = t
        setTextColor(Palette.MUTED)
        textSize = 12f
        setLineSpacing(dp(2).toFloat(), 1f)
    }

    private fun edit(hint: String) = EditText(this).apply {
        this.hint = hint
        setHintTextColor(Palette.FAINT)
        setTextColor(Palette.INK)
        textSize = 15f
        setSingleLine(true)
        background = round(Palette.CARD_SOFT, 14, 1, Palette.BORDER)
        setPadding(dp(14), dp(11), dp(14), dp(11))
    }

    private fun filledButton(text: String, bg: Int, fg: Int, stroke: Int = 0, onClick: () -> Unit) = TextView(this).apply {
        this.text = text
        setTextColor(fg)
        textSize = 14f
        gravity = Gravity.CENTER
        background = round(bg, 100, if (stroke != 0) 1 else 0, stroke)
        setPadding(dp(18), dp(12), dp(18), dp(12))
        isClickable = true
        setOnClickListener { onClick() }
    }

    private fun switch(text: String, checked: Boolean) = SwitchCompat(this).apply {
        this.text = text
        setTextColor(Palette.INK)
        textSize = 14f
        isChecked = checked
        setPadding(0, dp(10), 0, dp(2))
    }

    private fun section(title: String, build: (LinearLayout) -> Unit): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(18))
            background = round(Palette.CARD, 22, 1, Palette.BORDER)
        }
        card.addView(TextView(this).apply {
            text = title
            textSize = 15f
            setTextColor(Palette.INK)
            typeface = Typeface.DEFAULT_BOLD
        })
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        build(body)
        card.addView(body)
        return card
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = true
            isAppearanceLightNavigationBars = true
        }

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(14), dp(20), dp(28))
            setBackgroundColor(Palette.BG)
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(ImageButton(this).apply {
            setImageResource(R.drawable.ic_back)
            setColorFilter(Palette.INK)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            background = round(Palette.CARD, 22, 1, Palette.BORDER)
            setPadding(dp(9), dp(9), dp(9), dp(9))
            setOnClickListener { finish() }
        }, LinearLayout.LayoutParams(dp(44), dp(44)))
        col.addView(header)

        col.addView(TextView(this).apply {
            text = "Settings"
            textSize = 30f
            setTextColor(Palette.INK)
            typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(18) })
        col.addView(note("Shape DaxotronFry to fit your phone."), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })

        col.addView(section("AI provider") { body ->
            body.addView(field("Provider"))
            providerSpin = Spinner(this).apply {
                adapter = ArrayAdapter(this@SettingsActivity, android.R.layout.simple_spinner_dropdown_item, Provider.values().map { it.label })
            }
            providerSpin.setSelection(Provider.values().indexOf(current))
            body.addView(providerSpin)
            body.addView(field("Model"))
            model = edit("model name"); body.addView(model)
            body.addView(note("You pick the model; names change over time, so edit this if a provider renames it."))
            body.addView(field("API key"))
            key = edit("paste your key").apply { inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD }
            body.addView(key)
            keyState = note(""); body.addView(keyState)
            body.addView(filledButton("Get a key", Palette.CARD, Palette.INK, Palette.BORDER) {
                val l = current.keyLink
                if (l.isNotEmpty()) startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(l)))
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
            body.addView(note("Keys are stored encrypted on this phone (Android Keystore), only sent to the provider you chose, and never written to logs. Providers charge for usage or limit free tiers; DaxotronFry doesn't make any of them free."))
            body.addView(field("Custom endpoint (optional)"))
            endpoint = edit("blank = the provider's own URL"); body.addView(endpoint)
            body.addView(note("Override the base URL for the selected provider: a proxy, a self-hosted gateway or a regional endpoint. Gemini and Claude use their native APIs and ignore this."))
            val testBtn = filledButton("Test connection", Palette.ACCENT_SOFT, Palette.ACCENT) {
                saveProviderFields()
                val (prov, err) = ProviderFactory.create(current)
                if (prov == null) { Toast.makeText(this, err ?: "No provider configured.", Toast.LENGTH_LONG).show(); return@filledButton }
                Toast.makeText(this, "Testing\u2026", Toast.LENGTH_SHORT).show()
                Thread {
                    val msg = try {
                        val reply = prov.complete("You are a connection test. Reply with the single word OK.", listOf(Turn.User("Say OK.")), emptyList())
                        "Connected to ${current.label}: \"${reply.text.take(80)}\""
                    } catch (e: Exception) { "Test failed: ${e.message ?: e.javaClass.simpleName}" }
                    runOnUiThread { Toast.makeText(this, msg, Toast.LENGTH_LONG).show() }
                }.start()
            }
            body.addView(testBtn, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
            body.addView(field("Local server (Local provider only)"))
            localUrl = edit("http://192.168.0.10:11434/v1"); localUrl.setText(Prefs.localBaseUrl); body.addView(localUrl)
            body.addView(note("An OpenAI-compatible server on your network (Ollama, LM Studio). The model must handle images and tool calls. This phone is too small to run one itself."))
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(20) })

        col.addView(section("Customization") { body ->
            custom = EditText(this).apply {
                hint = "e.g. Always answer in Bengali. Keep replies under three sentences."
                setHintTextColor(Palette.FAINT); setTextColor(Palette.INK); textSize = 14f
                minLines = 2; gravity = Gravity.TOP or Gravity.START
                background = round(Palette.CARD_SOFT, 14, 1, Palette.BORDER)
                setPadding(dp(14), dp(11), dp(14), dp(11))
                setText(Prefs.customInstructions)
            }
            body.addView(custom, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })
            body.addView(note("Added to the system prompt for every provider. Good for tone, language and house rules."))
            body.addView(field("Max reply length (tokens \u00b7 0 = provider default)"))
            maxTokens = edit("0").apply { inputType = InputType.TYPE_CLASS_NUMBER; setText(Prefs.maxTokens.toString()) }
            body.addView(maxTokens)
            body.addView(field("Temperature (-1 = provider default \u00b7 0 focused \u2026 2 creative)"))
            temperature = edit("-1").apply {
                inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED
                setText(Prefs.temperature.toString())
            }
            body.addView(temperature)
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })

        col.addView(section("GitHub") { body ->
            ghToken = edit("personal-access token").apply { inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD }
            body.addView(ghToken, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })
            body.addView(note("Stored encrypted like your AI keys, and only ever sent to api.github.com. Browsing needs read access; committing needs write access plus the switch below."))
            ghRepo = edit("owner/name"); ghRepo.setText(Prefs.githubRepo)
            body.addView(ghRepo, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
            ghWrite = switch("Allow GitHub write (commit / delete / branch / pull request)", Prefs.githubAllowWrite)
            body.addView(ghWrite)
            body.addView(filledButton("Open GitHub workspace", Palette.CARD, Palette.INK, Palette.BORDER) {
                startActivity(Intent(this@SettingsActivity, GitHubActivity::class.java))
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })

        col.addView(section("Live voice (Gemini Live)") { body ->
            body.addView(field("Live model"))
            liveModel = edit("Live model"); liveModel.setText(Prefs.liveModel); body.addView(liveModel)
            body.addView(field("Voice name"))
            liveVoice = edit("Voice name"); liveVoice.setText(Prefs.liveVoice); body.addView(liveVoice)
            body.addView(note("Uses your Gemini key. Model default is what the desktop Jarvis uses; change it if Google renames or retires it."))
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })

        col.addView(section("Voice (classic mode)") { body ->
            body.addView(field("Language"))
            langSpin = Spinner(this).apply {
                adapter = ArrayAdapter(this@SettingsActivity, android.R.layout.simple_spinner_dropdown_item, langs.map { it.second })
            }
            langSpin.setSelection(langs.indexOfFirst { it.first == Prefs.language }.coerceAtLeast(0))
            body.addView(langSpin)
            body.addView(field("Speech rate"))
            rate = SeekBar(this).apply { max = 20; progress = ((Prefs.speechRate - 0.5f) * 10).toInt().coerceIn(0, 20) }; body.addView(rate)
            body.addView(field("Pitch"))
            pitch = SeekBar(this).apply { max = 20; progress = ((Prefs.speechPitch - 0.5f) * 10).toInt().coerceIn(0, 20) }; body.addView(pitch)
            conv = switch("Keep listening after each answer", Prefs.conversationMode); body.addView(conv)
            body.addView(note("Classic voice is turn-by-turn (listen, think, speak) and uses Android's own speech services. Bengali needs a Bengali voice installed in Android's text-to-speech settings."))
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })

        col.addView(section("Phone control") { body ->
            allow = switch("Allow DaxotronFry to act on my phone", Prefs.allowActions); body.addView(allow)
            body.addView(note("Needs DaxotronFry turned on in Android Accessibility settings. Off by default."))
            body.addView(filledButton("Open Accessibility settings", Palette.CARD, Palette.INK, Palette.BORDER) {
                startActivity(PhoneTools.accessibilitySettingsIntent())
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
            skip = switch("Don't ask before delete / send / pay taps", Prefs.skipAllow); body.addView(skip)
            body.addView(note("Not recommended. Money apps, password fields and password managers stay protected either way."))
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })

        col.addView(section("Screen sharing cost") { body ->
            intervalSpin = Spinner(this).apply {
                adapter = ArrayAdapter(this@SettingsActivity, android.R.layout.simple_spinner_dropdown_item, intervals.map { it.second })
            }
            intervalSpin.setSelection(intervals.indexOfFirst { it.first == Prefs.frameIntervalMs }.coerceAtLeast(0)); body.addView(intervalSpin)
            qualitySpin = Spinner(this).apply {
                adapter = ArrayAdapter(this@SettingsActivity, android.R.layout.simple_spinner_dropdown_item, qualities.map { it.second })
            }
            qualitySpin.setSelection(qualities.indexOfFirst { it.first == Prefs.frameMaxDim }.coerceAtLeast(0)); body.addView(qualitySpin)
            body.addView(note("Live mode only sends a picture when the screen visibly changed, and slows down when nothing changes."))
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })

        col.addView(section("History") { body ->
            body.addView(filledButton("Clear conversation history", Palette.DANGER_SOFT, Palette.DANGER) {
                History.clear(); Toast.makeText(this@SettingsActivity, "History cleared", Toast.LENGTH_SHORT).show()
            }, LinearLayout.LayoutParams(-1, -2))
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })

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
