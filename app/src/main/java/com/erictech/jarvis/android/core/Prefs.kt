package com.erictech.jarvis.android.core

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.io.File

/** The wire format a provider speaks, which decides how a request is built. */
enum class ProviderKind { GEMINI, ANTHROPIC, OPENAI }

/**
 * Providers the app can talk to. Gemini and Claude speak their own native APIs; every other entry speaks the
 * OpenAI-compatible /chat/completions shape, so adding a provider is just one more line here. [baseUrl] is the
 * built-in endpoint (blank for the two native APIs); the user may override it per provider in Settings.
 */
enum class Provider(
    val id: String,
    val label: String,
    val defaultModel: String,
    val keyLink: String,
    val kind: ProviderKind = ProviderKind.OPENAI,
    val baseUrl: String = "",
) {
    GEMINI("gemini", "Google Gemini", "gemini-2.5-flash", "https://aistudio.google.com/apikey", ProviderKind.GEMINI),
    ANTHROPIC("anthropic", "Anthropic Claude", "claude-sonnet-4-5", "https://platform.claude.com/settings/keys", ProviderKind.ANTHROPIC),
    OPENAI("openai", "OpenAI", "gpt-4o-mini", "https://platform.openai.com/api-keys", baseUrl = "https://api.openai.com/v1"),
    OPENROUTER("openrouter", "OpenRouter", "anthropic/claude-3.5-sonnet", "https://openrouter.ai/keys", baseUrl = "https://openrouter.ai/api/v1"),
    GROQ("groq", "Groq", "llama-3.3-70b-versatile", "https://console.groq.com/keys", baseUrl = "https://api.groq.com/openai/v1"),
    DEEPSEEK("deepseek", "DeepSeek", "deepseek-chat", "https://platform.deepseek.com/api_keys", baseUrl = "https://api.deepseek.com/v1"),
    XAI("xai", "xAI Grok", "grok-2-latest", "https://console.x.ai", baseUrl = "https://api.x.ai/v1"),
    MISTRAL("mistral", "Mistral", "mistral-large-latest", "https://console.mistral.ai/api-keys", baseUrl = "https://api.mistral.ai/v1"),
    TOGETHER("together", "Together AI", "meta-llama/Llama-3.3-70B-Instruct-Turbo", "https://api.together.xyz/settings/api-keys", baseUrl = "https://api.together.xyz/v1"),
    FIREWORKS("fireworks", "Fireworks AI", "accounts/fireworks/models/llama-v3p3-70b-instruct", "https://fireworks.ai/account/api-keys", baseUrl = "https://api.fireworks.ai/inference/v1"),
    CEREBRAS("cerebras", "Cerebras", "llama-3.3-70b", "https://cloud.cerebras.ai", baseUrl = "https://api.cerebras.ai/v1"),
    PERPLEXITY("perplexity", "Perplexity", "sonar", "https://www.perplexity.ai/settings/api", baseUrl = "https://api.perplexity.ai"),
    LOCAL("local", "Local (Ollama / LM Studio)", "llama3.2-vision", "");

    companion object {
        fun of(id: String?): Provider = values().firstOrNull { it.id == id } ?: GEMINI
    }
}

/**
 * Settings and API keys. Keys live only in EncryptedSharedPreferences (AES-256, key held by the Android Keystore):
 * never in the APK, never in logs, never in plain preferences. If secure storage is unavailable we say so
 * instead of falling back to plaintext.
 */
object Prefs {
    private lateinit var app: Context
    private lateinit var plain: SharedPreferences
    private var secret: SharedPreferences? = null
    var secretError: String? = null
        private set

    fun init(ctx: Context) {
        app = ctx.applicationContext
        plain = app.getSharedPreferences("jarvis_prefs", Context.MODE_PRIVATE)
        try {
            val key = MasterKey.Builder(app).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
            secret = EncryptedSharedPreferences.create(
                app, "jarvis_secrets", key,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
        } catch (e: Exception) {
            secret = null
            secretError = "Secure key storage is not available on this phone (${e.javaClass.simpleName}). Keys cannot be saved."
        }
    }

    // ---- keys ----
    fun apiKey(p: Provider): String = secret?.getString("key_${p.id}", "") ?: ""
    fun setApiKey(p: Provider, key: String): Boolean {
        val s = secret ?: return false
        s.edit().putString("key_${p.id}", key.trim()).apply()
        return true
    }
    fun hasKey(p: Provider) = p == Provider.LOCAL || apiKey(p).isNotBlank()

    /**
     * An optional, dedicated key for Gemini Live (speech-to-speech). When set, Live uses this instead of the main
     * Gemini provider key — handy to run Live on a different Google account, or on its own separate free quota,
     * without touching the Gemini key used for the normal chat provider. Stored encrypted like every other key.
     */
    fun liveApiKey(): String = secret?.getString("key_live", "") ?: ""
    fun setLiveApiKey(key: String): Boolean {
        val s = secret ?: return false
        s.edit().putString("key_live", key.trim()).apply()
        return true
    }
    /** The key Live actually connects with: the dedicated Live key when present, otherwise the Gemini provider key. */
    fun liveKey(): String = liveApiKey().takeIf { it.isNotBlank() } ?: apiKey(Provider.GEMINI)
    fun hasLiveKey() = liveApiKey().isNotBlank() || apiKey(Provider.GEMINI).isNotBlank()

    /** A personal-access token for the GitHub REST API. Stored encrypted, exactly like the AI keys. */
    fun githubToken(): String = secret?.getString("github_token", "") ?: ""
    fun setGithubToken(t: String): Boolean {
        val s = secret ?: return false
        s.edit().putString("github_token", t.trim()).apply()
        return true
    }
    fun hasGithubToken() = githubToken().isNotBlank()

    // ---- settings ----
    var provider: Provider
        get() = Provider.of(plain.getString("provider", Provider.GEMINI.id))
        set(v) = plain.edit().putString("provider", v.id).apply()

    fun model(p: Provider): String = plain.getString("model_${p.id}", null)?.takeIf { it.isNotBlank() } ?: p.defaultModel
    fun setModel(p: Provider, m: String) = plain.edit().putString("model_${p.id}", m.trim()).apply()

    /** An optional per-provider endpoint override (blank = use the provider's built-in URL). */
    fun baseUrlOverride(p: Provider): String = plain.getString("base_${p.id}", "") ?: ""
    fun setBaseUrl(p: Provider, v: String) = plain.edit().putString("base_${p.id}", v.trim()).apply()
    /** The endpoint the provider will actually be called on. */
    fun baseUrl(p: Provider): String =
        baseUrlOverride(p).takeIf { it.isNotBlank() } ?: if (p == Provider.LOCAL) localBaseUrl else p.baseUrl

    /** Base URL for the "Local" provider, e.g. http://192.168.0.10:11434/v1 (Ollama) or :1234/v1 (LM Studio). */
    var localBaseUrl: String
        get() = plain.getString("local_url", "http://192.168.0.10:11434/v1") ?: ""
        set(v) = plain.edit().putString("local_url", v.trim()).apply()

    /** Gemini Live model. Default is the name the original Jarvis uses (voicemode.mjs); editable if Google renames it. */
    var liveModel: String
        get() = plain.getString("live_model", "gemini-3.8-live")?.takeIf { it.isNotBlank() } ?: "gemini-3.8-live"
        set(v) = plain.edit().putString("live_model", v.trim()).apply()
    var liveVoice: String
        get() = plain.getString("live_voice", "Charon") ?: "Charon"
        set(v) = plain.edit().putString("live_voice", v.trim()).apply()

    /** "en-US", "bn-BD" or "" (follow the phone). Used by speech recognition and text-to-speech. */
    var language: String
        get() = plain.getString("language", "") ?: ""
        set(v) = plain.edit().putString("language", v).apply()
    var speechRate: Float
        get() = plain.getFloat("rate", 1.0f)
        set(v) = plain.edit().putFloat("rate", v).apply()
    var speechPitch: Float
        get() = plain.getFloat("pitch", 1.0f)
        set(v) = plain.edit().putFloat("pitch", v).apply()
    /** How loud the assistant speaks, 0.0 (silent) .. 1.0 (full). Applied to Live PCM playback and classic TTS. */
    var voiceVolume: Float
        get() = plain.getFloat("voice_volume", 1.0f).coerceIn(0f, 1f)
        set(v) = plain.edit().putFloat("voice_volume", v.coerceIn(0f, 1f)).apply()

    /**
     * Extra software gain for the Live voice, on top of [voiceVolume]: 1.0 = off, up to 4.0 = extremely loud.
     * Needed because AudioTrack.setVolume() caps at 1.0; this amplifies the raw PCM past that ceiling.
     */
    var voiceBoost: Float
        get() = plain.getFloat("voice_boost", 1.0f).coerceIn(1f, 4f)
        set(v) = plain.edit().putFloat("voice_boost", v.coerceIn(1f, 4f)).apply()
    /** Keep listening after each spoken reply in classic mode. */
    var conversationMode: Boolean
        get() = plain.getBoolean("conv", true)
        set(v) = plain.edit().putBoolean("conv", v).apply()

    // ---- customization ----
    /** A standing instruction the user adds to the system prompt (their own tweaks, tone, rules). */
    var customInstructions: String
        get() = plain.getString("custom_instructions", "") ?: ""
        set(v) = plain.edit().putString("custom_instructions", v).apply()
    /** Longest reply the model may give. 0 = let the provider decide. */
    var maxTokens: Int
        get() = plain.getInt("max_tokens", 0).coerceIn(0, 100000)
        set(v) = plain.edit().putInt("max_tokens", v.coerceIn(0, 100000)).apply()
    /** Randomness. -1 = provider default; 0 is focused, higher is more varied. */
    var temperature: Float
        get() = plain.getFloat("temperature", -1f).coerceIn(-1f, 2f)
        set(v) = plain.edit().putFloat("temperature", v.coerceIn(-1f, 2f)).apply()

    // ---- safety (defaults match the original README: risky things start off) ----
    var allowActions: Boolean
        get() = plain.getBoolean("allowActions", false)
        set(v) = plain.edit().putBoolean("allowActions", v).apply()
    var skipAllow: Boolean
        get() = plain.getBoolean("skipAllow", false)
        set(v) = plain.edit().putBoolean("skipAllow", v).apply()
    fun policy() = Safety.Policy(allowActions, skipAllow)

    // ---- GitHub ----
    /** "owner/name" of the repository the user is working on. */
    var githubRepo: String
        get() = plain.getString("gh_repo", "") ?: ""
        set(v) = plain.edit().putString("gh_repo", v.trim()).apply()
    /** The branch to read from and commit to (blank = the repository's default branch). */
    var githubBranch: String
        get() = plain.getString("gh_branch", "") ?: ""
        set(v) = plain.edit().putString("gh_branch", v.trim()).apply()
    /** Off by default: reading is free, but committing/deleting is the user's explicit choice. */
    var githubAllowWrite: Boolean
        get() = plain.getBoolean("gh_write", false)
        set(v) = plain.edit().putBoolean("gh_write", v).apply()

    // ---- screen sharing cost controls ----
    var frameIntervalMs: Long
        get() = plain.getLong("frameMs", 2000L)
        set(v) = plain.edit().putLong("frameMs", v).apply()
    var frameMaxDim: Int
        get() = plain.getInt("frameDim", 640)
        set(v) = plain.edit().putInt("frameDim", v).apply()
    var jpegQuality: Int
        get() = plain.getInt("jpegQ", 50)
        set(v) = plain.edit().putInt("jpegQ", v).apply()

    fun historyFile(): File = File(app.filesDir, "history.jsonl")
}
