package com.erictech.jarvis.android.ui

import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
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
import com.erictech.jarvis.android.control.DaxotronNotifications
import com.erictech.jarvis.android.control.JarvisAccessibilityService
import com.erictech.jarvis.android.control.PhoneTools
import com.erictech.jarvis.android.core.History
import com.erictech.jarvis.android.core.Prefs
import com.erictech.jarvis.android.core.Provider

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
    private lateinit var notifState: TextView
    private var current = Prefs.provider

    private val langs = listOf("" to "Automatic (follows the phone; Bengali text is detected)", "en-US" to "English", "bn-BD" to "Bengali (বাংলা)")
    private val intervals = listOf(1000L to "Every 1 s (more data and battery)", 2000L to "Every 2 s (default)", 4000L to "Every 4 s (saves data)")
    private val qualities = listOf(480 to "Small (480 px, lowest data)", 640 to "Medium (640 px, default)", 800 to "Large (800 px, reads small text better)")

    private fun dp(v: Int) = Ui.dp(this, v)
    private fun label(t: String) = Ui.sectionLabel(this, t).apply { setPadding(0, dp(18), 0, dp(6)) }
    private fun note(t: String) = Ui.label(this, t).apply { setPadding(0, dp(6), 0, 0); textSize = 11.5f }
    private fun edit(hint: String) = EditText(this).apply {
        this.hint = hint
        setHintTextColor(Ui.MUTED)
        setTextColor(Ui.TEXT)
        textSize = 14f
        setSingleLine(true)
        background = Ui.surface(Ui.PANEL_RAISED, 14, Ui.BORDER, this@SettingsActivity)
        setPadding(dp(12), dp(8), dp(12), dp(8))
    }

    private fun primaryButton(text: String, onClick: () -> Unit) = Button(this).apply {
        this.text = text; isAllCaps = false; textSize = 14f; typeface = Typeface.DEFAULT_BOLD
        setTextColor(Ui.BG_TOP); minHeight = dp(46)
        background = Ui.surface(Ui.ACCENT, 14, 0, this@SettingsActivity)
        setOnClickListener { onClick() }
    }

    private fun ghostButton(text: String, onClick: () -> Unit) = Button(this).apply {
        this.text = text; isAllCaps = false; textSize = 14f; typeface = Typeface.DEFAULT_BOLD
        setTextColor(Ui.TEXT); minHeight = dp(46)
        background = Ui.surface(Ui.PANEL_RAISED, 14, Ui.BORDER, this@SettingsActivity)
        setOnClickListener { onClick() }
    }

    private fun card(block: LinearLayout.() -> Unit) = Ui.card(this).apply { block() }

    private fun spinner(options: List<String>) = Spinner(this).apply {
        adapter = ArrayAdapter(this@SettingsActivity, android.R.layout.simple_spinner_dropdown_item, options)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "DaxotronG settings"
        window.statusBarColor = Ui.BG_TOP
        window.navigationBarColor = Ui.BG_TOP

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(28))
            background = Ui.backdrop(this@SettingsActivity)
        }

        val titleRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        titleRow.addView(OrbView(this).apply { setState("off") }, LinearLayout.LayoutParams(dp(28), dp(28)))
        titleRow.addView(Ui.title(this, "Settings", 20f, Ui.TEXT).apply { setPadding(dp(10), 0, 0, 0) }, LinearLayout.LayoutParams(0, -2, 1f))
        col.addView(titleRow)

        // ---------------------------------------------------------------- AI provider
        col.addView(card {
            addView(Ui.title(this@SettingsActivity, "AI provider", 15f, Ui.TEXT))
            addView(label("PROVIDER"))
            providerSpin = spinner(Provider.values().map { it.label })
            providerSpin.setSelection(Provider.values().indexOf(current))
            addView(providerSpin)
            addView(label("MODEL"))
            model = edit("model name"); addView(model)
            addView(note("You pick the model; names change over time, so edit this if a provider renames it."))
            addView(label("API KEY"))
            key = edit("paste your key").apply { inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD }
            addView(key)
            keyState = note(""); addView(keyState)
            addView(primaryButton("Get a key") {
                val l = current.keyLink
                if (l.isNotEmpty()) startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(l)))
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
            addView(note("Keys are stored encrypted on this phone (Android Keystore), only sent to the provider you chose, and never written to logs. Providers charge for usage or limit free tiers; DaxotronG doesn't make any of them free."))
        }.apply { setPadding(dp(16), dp(16), dp(16), dp(16)) }, fullWidth())

        // ---------------------------------------------------------------- Local server
        col.addView(card {
            addView(Ui.title(this@SettingsActivity, "Local server", 15f, Ui.TEXT))
            addView(label("LOCAL PROVIDER ONLY"))
            localUrl = edit("http://192.168.0.10:11434/v1"); localUrl.setText(Prefs.localBaseUrl); addView(localUrl)
            addView(note("An OpenAI-compatible server on your network (Ollama, LM Studio). The model must handle images and tool calls. This phone is too small to run one itself."))
        }, fullWidth(12))

        // ---------------------------------------------------------------- Live voice
        col.addView(card {
            addView(Ui.title(this@SettingsActivity, "Live voice (Gemini Live)", 15f, Ui.TEXT))
            addView(label("LIVE MODEL"))
            liveModel = edit("Live model"); liveModel.setText(Prefs.liveModel); addView(liveModel)
            addView(label("VOICE NAME"))
            liveVoice = edit("Voice name"); liveVoice.setText(Prefs.liveVoice); addView(liveVoice)
            addView(note("Uses your Gemini key. Model default is what the desktop Jarvis uses; change it if Google renames or retires it."))
        }, fullWidth(12))

        // ---------------------------------------------------------------- Classic voice
        col.addView(card {
            addView(Ui.title(this@SettingsActivity, "Voice (classic mode)", 15f, Ui.TEXT))
            addView(label("LANGUAGE"))
            langSpin = spinner(langs.map { it.second })
            langSpin.setSelection(langs.indexOfFirst { it.first == Prefs.language }.coerceAtLeast(0))
            addView(langSpin)
            addView(label("SPEECH RATE"))
            rate = SeekBar(this@SettingsActivity).apply { max = 20; progress = ((Prefs.speechRate - 0.5f) * 10).toInt().coerceIn(0, 20) }; addView(rate)
            addView(label("PITCH"))
            pitch = SeekBar(this@SettingsActivity).apply { max = 20; progress = ((Prefs.speechPitch - 0.5f) * 10).toInt().coerceIn(0, 20) }; addView(pitch)
            conv = SwitchCompat(this@SettingsActivity).apply { text = "Keep listening after each answer"; setTextColor(Ui.TEXT); isChecked = Prefs.conversationMode }; addView(conv)
            addView(note("Classic voice is turn-by-turn (listen, think, speak) and uses Android's own speech services. Bengali needs a Bengali voice installed in Android's text-to-speech settings."))
        }, fullWidth(12))

        // ---------------------------------------------------------------- Phone control
        col.addView(card {
            addView(Ui.title(this@SettingsActivity, "Phone control", 15f, Ui.TEXT))
            allow = SwitchCompat(this@SettingsActivity).apply {
                text = "Allow DaxotronG to act on my phone"; setTextColor(Ui.TEXT); isChecked = Prefs.allowActions
                setPadding(0, dp(10), 0, 0)
            }; addView(allow)
            addView(note("Needs DaxotronG turned on in Android Accessibility settings. Off by default."))
            addView(ghostButton("Open Accessibility settings") { startActivity(PhoneTools.accessibilitySettingsIntent()) }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
            skip = SwitchCompat(this@SettingsActivity).apply {
                text = "Don't ask before delete / send / pay taps"; setTextColor(Ui.TEXT); isChecked = Prefs.skipAllow
                setPadding(0, dp(10), 0, 0)
            }; addView(skip)
            addView(note("Not recommended. Money apps, password fields and password managers stay protected either way."))
        }, fullWidth(12))

        // ---------------------------------------------------------------- Notifications
        col.addView(card {
            addView(Ui.title(this@SettingsActivity, "Notifications", 15f, Ui.TEXT))
            notifState = note(""); addView(notifState)
            addView(note("Lets you ask DaxotronG \"what did I miss?\". It only reads notifications after you turn on access here; the phone still shows every notification normally."))
            addView(ghostButton("Open notification access") {
                startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        }, fullWidth(12))

        // ---------------------------------------------------------------- Screen sharing cost
        col.addView(card {
            addView(Ui.title(this@SettingsActivity, "Screen sharing cost", 15f, Ui.TEXT))
            addView(label("HOW OFTEN"))
            intervalSpin = spinner(intervals.map { it.second })
            intervalSpin.setSelection(intervals.indexOfFirst { it.first == Prefs.frameIntervalMs }.coerceAtLeast(0)); addView(intervalSpin)
            addView(label("IMAGE SIZE"))
            qualitySpin = spinner(qualities.map { it.second })
            qualitySpin.setSelection(qualities.indexOfFirst { it.first == Prefs.frameMaxDim }.coerceAtLeast(0)); addView(qualitySpin)
            addView(note("Live mode only sends a picture when the screen visibly changed, and slows down when nothing changes."))
        }, fullWidth(12))

        // ---------------------------------------------------------------- History
        col.addView(card {
            addView(Ui.title(this@SettingsActivity, "History", 15f, Ui.TEXT))
            addView(ghostButton("Clear conversation history") {
                History.clear(); Toast.makeText(this@SettingsActivity, "History cleared", Toast.LENGTH_SHORT).show()
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        }, fullWidth(12))

        setContentView(ScrollView(this).apply { addView(col) })

        providerSpin.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                saveProviderFields(); current = Provider.values()[pos]; loadProviderFields()
            }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
        loadProviderFields()
    }

    private fun fullWidth(topMargin: Int = 0) = LinearLayout.LayoutParams(-1, -2).apply { this.topMargin = dp(topMargin) }

    override fun onResume() {
        super.onResume()
        refreshStates()
    }

    /** Re-checks Android-level toggles (accessibility + notification access) every time the screen returns. */
    private fun refreshStates() {
        val control = if (JarvisAccessibilityService.enabled()) "Accessibility access: ON" else "Accessibility access: off"
        val notif = if (DaxotronNotifications.enabled(this)) "Notification access: ON" else "Notification access: off"
        notifState.text = "$notif\n(Phone control — $control)"
        notifState.setTextColor(if (DaxotronNotifications.enabled(this)) Ui.ACCENT else Ui.MUTED)
    }

    private fun loadProviderFields() {
        model.setText(Prefs.model(current))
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
        super.onPause()
    }
}
