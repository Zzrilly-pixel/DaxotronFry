package com.erictech.jarvis.android.control

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.Settings
import com.erictech.jarvis.android.core.Prefs
import com.erictech.jarvis.android.core.Safety
import com.erictech.jarvis.android.core.Safety.Level
import com.erictech.jarvis.android.core.ToolDecl
import kotlinx.coroutines.delay
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The agent's Android tools. Every one goes through [Safety] first (as every tool did through safety.mjs in the
 * desktop app), and a tool that can't do what was asked says so instead of pretending it worked.
 */
object PhoneTools {
    private fun obj(vararg props: Pair<String, String>, required: List<String> = emptyList()): JSONObject {
        val p = JSONObject()
        props.forEach { (k, d) ->
            p.put(k, JSONObject().put("type", if (d.startsWith("number:")) "number" else "string").put("description", d.removePrefix("number:")))
        }
        val o = JSONObject().put("type", "object").put("properties", p)
        if (required.isNotEmpty()) o.put("required", org.json.JSONArray(required))
        return o
    }

    val declarations: List<ToolDecl> = listOf(
        ToolDecl("read_screen", "Read what is on the phone screen right now as text: the app, visible labels, which are tappable/editable, and their positions (0-1000 across and down). Use before tapping and after each step to check it worked.", obj()),
        ToolDecl("tap", "Tap a visible button, link, tab or item by its text or description.", obj("text" to "The label as shown on screen", required = listOf("text"))),
        ToolDecl("tap_at", "Tap a spot by position when it has no label. x and y are 0-1000 across and down the screen (from read_screen or the shared screen picture).", obj("x" to "number:0-1000 across", "y" to "number:0-1000 down", required = listOf("x", "y"))),
        ToolDecl("long_press", "Press and hold a label, or a spot with x/y, to open a context menu or start a drag.", obj("text" to "The label to hold (or use x/y instead)", "x" to "number:0-1000 across", "y" to "number:0-1000 down")),
        ToolDecl("type_text", "Type text into the focused text field, or the first text field on screen. Never works on password fields.", obj("text" to "What to type", "replace" to "Set to \"true\" to replace the field's content instead of adding to it", required = listOf("text"))),
        ToolDecl("scroll", "Scroll the main list or page.", obj("direction" to "up, down, left or right", required = listOf("direction"))),
        ToolDecl("swipe", "Swipe the screen. Give a direction, or exact start and end points (0-1000) for a drag.", obj("direction" to "up, down, left or right", "x1" to "number:start X", "y1" to "number:start Y", "x2" to "number:end X", "y2" to "number:end Y")),
        ToolDecl("press_key", "Press a system key.", obj("key" to "back, home, recents or notifications", required = listOf("key"))),
        ToolDecl("open_app", "Open an installed app by name (e.g. \"YouTube\", \"Notes\", \"Chrome\").", obj("name" to "The app's name as on the home screen", required = listOf("name"))),
        ToolDecl("list_apps", "List the apps installed on the phone.", obj()),
        ToolDecl("open_url", "Open a web link (http or https) in the phone's browser.", obj("url" to "The full address", required = listOf("url"))),
        ToolDecl("open_settings", "Open an Android settings screen so the user can change something.", obj("which" to "wifi, bluetooth, sound, display, battery, apps, accessibility, location, date, airplane, data, storage, security or settings")),
        ToolDecl("set_volume", "Change a volume: media, ring, alarm or call.", obj("stream" to "media, ring, alarm or call", "action" to "up, down, mute, unmute or set", "level" to "number:target level when action is set")),
        ToolDecl("clipboard_get", "Read the phone's clipboard. Always asks the user first.", obj()),
        ToolDecl("clipboard_set", "Copy text to the phone's clipboard.", obj("text" to "Text to copy", required = listOf("text"))),
        ToolDecl("read_notifications", "Read the notifications currently showing, so you can summarise what the user missed. Always asks first. Needs notification access.", obj()),
        ToolDecl("clear_notifications", "Dismiss all showing notifications.", obj()),
        ToolDecl("device_status", "Report the phone's model, Android version, battery and free storage.", obj()),
        ToolDecl("wait", "Wait a moment for an app or page to load (at most 5 seconds).", obj("seconds" to "number:1-5")),
    )

    private fun noService() =
        "Phone control isn't switched on: DaxotronG needs its Accessibility service enabled in Android Settings > Accessibility. Tell the user; don't pretend the action happened."

    suspend fun run(ctx: Context, name: String, args: JSONObject): String {
        val svc = JarvisAccessibilityService.instance
        val policy = Prefs.policy()
        val pkg = svc?.currentPackage()

        suspend fun gate(v: Safety.Verdict): String? {
            return when (v.level) {
                Level.BLOCK -> "Not done: ${v.reason}"
                Level.ASK -> if (svc == null) noService() else if (svc.askUser(v.reason)) null else "The user said no. Don't try it another way."
                Level.SAFE -> null
            }
        }

        return when (name) {
            "read_screen" -> svc?.describeScreen() ?: noService()
            "wait" -> { delay((args.optDouble("seconds", 1.0).coerceIn(0.5, 5.0) * 1000).toLong()); "Waited." }
            "tap" -> {
                if (svc == null) return noService()
                val wanted = args.optString("text")
                val actual = svc.labelFor(wanted) ?: return "I can't see \"$wanted\" on screen. Call read_screen and try the exact label."
                gate(Safety.checkTap(actual, pkg, policy))?.let { return it }
                if (svc.tapLabel(wanted)) "Tapped \"$actual\"." else "Tapping \"$actual\" didn't work."
            }
            "tap_at" -> {
                if (svc == null) return noService()
                gate(Safety.checkTapAt(pkg, policy))?.let { return it }
                if (svc.tapAt(args.optDouble("x").toFloat(), args.optDouble("y").toFloat())) "Tapped." else "The tap was not accepted."
            }
            "long_press" -> {
                if (svc == null) return noService()
                if (args.has("text")) {
                    val wanted = args.optString("text")
                    val actual = svc.labelFor(wanted) ?: return "I can't see \"$wanted\" on screen. Call read_screen and try the exact label."
                    gate(Safety.checkTap(actual, pkg, policy))?.let { return it }
                    if (svc.longPressLabel(wanted)) "Pressed and held \"$actual\"." else "The long press didn't work."
                } else {
                    gate(Safety.checkTapAt(pkg, policy))?.let { return it }
                    if (svc.longPressAt(args.optDouble("x").toFloat(), args.optDouble("y").toFloat())) "Pressed and held." else "The long press was not accepted."
                }
            }
            "type_text" -> {
                if (svc == null) return noService()
                val field = svc.focusedOrFirstEditable() ?: return "There's no text field on screen to type into. Open or tap one first."
                gate(Safety.checkType(pkg, field.isPassword, policy))?.let { return it }
                val text = args.optString("text")
                if (svc.typeInto(field, text, args.optString("replace") == "true")) "Typed ${text.length} characters." else "That field didn't accept text."
            }
            "scroll" -> {
                if (svc == null) return noService()
                gate(Safety.checkNavigate(pkg, policy))?.let { return it }
                val d = args.optString("direction").lowercase()
                if (d !in listOf("up", "down", "left", "right")) return "Direction must be up, down, left or right."
                if (svc.scroll(d)) "Scrolled $d." else "Couldn't scroll."
            }
            "swipe" -> {
                if (svc == null) return noService()
                gate(Safety.checkNavigate(pkg, policy))?.let { return it }
                val pts: FloatArray = if (args.has("x1") && args.has("y1") && args.has("x2") && args.has("y2")) {
                    floatArrayOf(args.optDouble("x1").toFloat(), args.optDouble("y1").toFloat(), args.optDouble("x2").toFloat(), args.optDouble("y2").toFloat())
                } else when (args.optString("direction").lowercase()) {
                    "down" -> floatArrayOf(500f, 700f, 500f, 300f)
                    "up" -> floatArrayOf(500f, 300f, 500f, 700f)
                    "right" -> floatArrayOf(250f, 500f, 750f, 500f)
                    "left" -> floatArrayOf(750f, 500f, 250f, 500f)
                    else -> return "Give a direction (up/down/left/right) or the four points x1,y1,x2,y2."
                }
                if (svc.swipe(pts[0], pts[1], pts[2], pts[3])) "Swiped." else "The swipe was not accepted."
            }
            "press_key" -> {
                if (svc == null) return noService()
                gate(Safety.checkNavigate(pkg, policy))?.let { return it }
                val k = args.optString("key").lowercase()
                if (svc.global(k)) "Pressed $k." else "Unknown or refused key \"$k\"."
            }
            "open_app" -> openApp(ctx, svc, args.optString("name"), pkg, policy)
            "list_apps" -> {
                val pm = ctx.packageManager
                val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                val apps = pm.queryIntentActivities(launcher, 0).map { it.loadLabel(pm).toString() }.distinct().sorted()
                "Installed apps (${apps.size}): ${apps.take(60).joinToString(", ")}."
            }
            "open_url" -> {
                val url = args.optString("url")
                gate(Safety.checkUrl(url, policy))?.let { return it }
                try {
                    val i = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    (svc ?: ctx).startActivity(i)
                    "Opened the link."
                } catch (e: Exception) { "Couldn't open the link: ${e.message}" }
            }
            "open_settings" -> {
                gate(Safety.checkNavigate(pkg, policy))?.let { return it }
                val which = args.optString("which", "settings").lowercase()
                val action = when (which) {
                    "wifi" -> Settings.ACTION_WIFI_SETTINGS
                    "bluetooth" -> Settings.ACTION_BLUETOOTH_SETTINGS
                    "sound" -> Settings.ACTION_SOUND_SETTINGS
                    "display" -> Settings.ACTION_DISPLAY_SETTINGS
                    "battery" -> Settings.ACTION_BATTERY_SAVER_SETTINGS
                    "apps" -> Settings.ACTION_APPLICATION_SETTINGS
                    "accessibility" -> Settings.ACTION_ACCESSIBILITY_SETTINGS
                    "location" -> Settings.ACTION_LOCATION_SOURCE_SETTINGS
                    "date" -> Settings.ACTION_DATE_SETTINGS
                    "airplane" -> Settings.ACTION_AIRPLANE_MODE_SETTINGS
                    "data" -> Settings.ACTION_DATA_ROAMING_SETTINGS
                    "storage" -> Settings.ACTION_INTERNAL_STORAGE_SETTINGS
                    "security" -> Settings.ACTION_SECURITY_SETTINGS
                    else -> Settings.ACTION_SETTINGS
                }
                try {
                    (svc ?: ctx).startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    "Opened the $which settings."
                } catch (e: Exception) { "Couldn't open the $which settings: ${e.message}" }
            }
            "set_volume" -> {
                gate(Safety.checkNavigate(pkg, policy))?.let { return it }
                volume(ctx, args)
            }
            "clipboard_get" -> {
                gate(Safety.checkClipboardRead(policy))?.let { return it }
                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                val t = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(ctx)?.toString().orEmpty()
                if (t.isBlank()) "The clipboard is empty." else "Clipboard: ${t.take(500)}"
            }
            "clipboard_set" -> {
                gate(Safety.checkNavigate(pkg, policy))?.let { return it }
                val text = args.optString("text")
                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("DaxotronG", text))
                "Copied ${text.length} characters to the clipboard."
            }
            "read_notifications" -> {
                gate(Safety.checkNotificationsRead(policy))?.let { return it }
                if (!DaxotronNotifications.enabled(ctx)) return "Notification access is off. Ask the user to turn on DaxotronG in Android Settings > Notifications > Notification access."
                val s = DaxotronNotifications.snapshot()
                if (s.isEmpty()) "No notifications are showing right now."
                else s.joinToString("\n") { "- ${it.app}: ${it.title}${if (it.text.isBlank()) "" else " — ${it.text}"}" }
            }
            "clear_notifications" -> {
                gate(Safety.checkNavigate(pkg, policy))?.let { return it }
                if (!DaxotronNotifications.enabled(ctx)) return "Notification access is off. Ask the user to turn on DaxotronG in Android Settings > Notifications > Notification access."
                DaxotronNotifications.cancelAll()
                "Dismissed the showing notifications."
            }
            "device_status" -> deviceStatus(ctx)
            else -> "Unknown tool \"$name\"."
        }
    }

    private fun volume(ctx: Context, args: JSONObject): String {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val stream = when (args.optString("stream", "media").lowercase()) {
            "ring", "ringer" -> AudioManager.STREAM_RING
            "alarm" -> AudioManager.STREAM_ALARM
            "call" -> AudioManager.STREAM_VOICE_CALL
            "notification" -> AudioManager.STREAM_NOTIFICATION
            else -> AudioManager.STREAM_MUSIC
        }
        val label = when (stream) {
            AudioManager.STREAM_RING -> "ring"; AudioManager.STREAM_ALARM -> "alarm"
            AudioManager.STREAM_VOICE_CALL -> "call"; AudioManager.STREAM_NOTIFICATION -> "notification"
            else -> "media"
        }
        when (args.optString("action").lowercase()) {
            "up" -> am.adjustStreamVolume(stream, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
            "down" -> am.adjustStreamVolume(stream, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
            "mute" -> am.adjustStreamVolume(stream, AudioManager.ADJUST_MUTE, AudioManager.FLAG_SHOW_UI)
            "unmute" -> am.adjustStreamVolume(stream, AudioManager.ADJUST_UNMUTE, AudioManager.FLAG_SHOW_UI)
            "set" -> {
                val max = am.getStreamMaxVolume(stream)
                val lvl = args.optDouble("level", (max / 2).toDouble()).toInt().coerceIn(0, max)
                am.setStreamVolume(stream, lvl, AudioManager.FLAG_SHOW_UI)
            }
            else -> return "action must be up, down, mute, unmute or set."
        }
        return "$label volume is now ${am.getStreamVolume(stream)} of ${am.getStreamMaxVolume(stream)}."
    }

    private fun deviceStatus(ctx: Context): String {
        val bm = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = bm?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = bm?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val pct = if (level >= 0 && scale > 0) level * 100 / scale else -1
        val status = bm?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        val stat = StatFs(Environment.getDataDirectory().path)
        val freeGb = stat.availableBytes / 1_073_741_824.0
        val totalGb = stat.totalBytes / 1_073_741_824.0
        val clock = SimpleDateFormat("EEE HH:mm", Locale.getDefault()).format(Date())
        return buildString {
            append("Device: ${Build.MANUFACTURER} ${Build.MODEL}\n")
            append("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n")
            append("Battery: ${if (pct >= 0) "$pct%" else "unknown"}${if (charging) ", charging" else ""}\n")
            append("Storage: %.1f GB free of %.1f GB\n".format(freeGb, totalGb))
            append("Local time: $clock")
        }
    }

    private suspend fun openApp(ctx: Context, svc: JarvisAccessibilityService?, wanted: String, pkg: String?, policy: Safety.Policy): String {
        val v = Safety.checkNavigate(pkg, policy)
        if (v.level == Level.BLOCK) return "Not done: ${v.reason}"
        val pm = ctx.packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(launcher, 0).map { it.loadLabel(pm).toString() to it.activityInfo.packageName }
        val w = wanted.trim().lowercase()
        val hit = apps.firstOrNull { it.first.lowercase() == w } ?: apps.firstOrNull { it.first.lowercase().contains(w) }
            ?: return "No installed app matches \"$wanted\". Installed apps include: ${apps.map { it.first }.sorted().take(40).joinToString(", ")}."
        if (hit.second == Safety.OWN_PACKAGE) return "I'm already open."
        val intent = pm.getLaunchIntentForPackage(hit.second)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) ?: return "${hit.first} has no launch screen."
        return try {
            (svc ?: ctx).startActivity(intent)
            delay(1200)
            "Opened ${hit.first}."
        } catch (e: Exception) {
            "Android refused to open ${hit.first} from the background (${e.javaClass.simpleName}). Ask the user to open it."
        }
    }

    fun accessibilitySettingsIntent(): Intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}
