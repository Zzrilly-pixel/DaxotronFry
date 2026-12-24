package com.erictech.jarvis.android.control

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import com.erictech.jarvis.android.core.GitHub
import com.erictech.jarvis.android.core.Prefs
import com.erictech.jarvis.android.core.ProviderError
import com.erictech.jarvis.android.core.Safety
import com.erictech.jarvis.android.core.Safety.Level
import com.erictech.jarvis.android.core.ToolDecl
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject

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
        ToolDecl("type_text", "Type text into the focused text field, or the first text field on screen. Never works on password fields.", obj("text" to "What to type", "replace" to "Set to \"true\" to replace the field's content instead of adding to it", required = listOf("text"))),
        ToolDecl("scroll", "Scroll the main list or page.", obj("direction" to "up, down, left or right", required = listOf("direction"))),
        ToolDecl("press_key", "Press a system key.", obj("key" to "back, home, recents or notifications", required = listOf("key"))),
        ToolDecl("open_app", "Open an installed app by name (e.g. \"YouTube\", \"Notes\", \"Chrome\").", obj("name" to "The app's name as on the home screen", required = listOf("name"))),
        ToolDecl("open_url", "Open a web link (http or https) in the phone's browser.", obj("url" to "The full address", required = listOf("url"))),
        ToolDecl("wait", "Wait a moment for an app or page to load (at most 5 seconds).", obj("seconds" to "number:1-5")),
        ToolDecl("github_list_repos", "List the GitHub repositories the user's token can see (most recently updated first). Use when they want to work on a repo but haven't chosen one.", obj()),
        ToolDecl("github_repo_info", "Get a GitHub repository's details: default branch, description and visibility.", obj("owner" to "Owner; defaults to the saved repository", "repo" to "Repository name; defaults to the saved repository")),
        ToolDecl("github_list_files", "List the files and folders in a GitHub repo (recursive). Use it to find the file to edit.", obj("owner" to "Owner (optional)", "repo" to "Repo (optional)", "ref" to "Branch or commit (optional)")),
        ToolDecl("github_read_file", "Read a text file from a GitHub repo by path.", obj("path" to "File path inside the repo", "owner" to "Owner (optional)", "repo" to "Repo (optional)", "ref" to "Branch (optional)", required = listOf("path"))),
        ToolDecl("github_search_code", "Search for code within a GitHub repo by keyword.", obj("query" to "Search text", "owner" to "Owner (optional)", "repo" to "Repo (optional)", required = listOf("query"))),
        ToolDecl("github_list_commits", "List recent commits in a GitHub repo.", obj("owner" to "Owner (optional)", "repo" to "Repo (optional)", "ref" to "Branch (optional)")),
        ToolDecl("github_list_issues", "List the open issues in a GitHub repo.", obj("owner" to "Owner (optional)", "repo" to "Repo (optional)")),
        ToolDecl("github_write_file", "Create or update a file in a GitHub repo and commit it. Needs the user's 'allow GitHub write' switch. Send the complete new file content.", obj("path" to "File path", "content" to "Complete new file content", "message" to "Commit message", "owner" to "Owner (optional)", "repo" to "Repo (optional)", "branch" to "Branch (optional)", required = listOf("path", "content"))),
        ToolDecl("github_delete_file", "Delete a file from a GitHub repo and commit the removal. Needs the write switch.", obj("path" to "File path", "message" to "Commit message", "owner" to "Owner (optional)", "repo" to "Repo (optional)", "branch" to "Branch (optional)", required = listOf("path"))),
        ToolDecl("github_create_branch", "Create a new branch in a GitHub repo from an existing ref. Needs the write switch.", obj("branch" to "New branch name", "from" to "Branch to branch from (optional)", "owner" to "Owner (optional)", "repo" to "Repo (optional)", required = listOf("branch"))),
        ToolDecl("github_create_pr", "Open a pull request in a GitHub repo. Needs the write switch.", obj("title" to "PR title", "head" to "Source branch", "base" to "Target branch", "body" to "PR description (optional)", "owner" to "Owner (optional)", "repo" to "Repo (optional)", required = listOf("title", "head", "base"))),
    )

    private fun noService() =
        "Phone control isn't switched on: DaxotronFry needs its Accessibility service enabled in Android Settings > Accessibility. Tell the user; don't pretend the action happened."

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
            "press_key" -> {
                if (svc == null) return noService()
                gate(Safety.checkNavigate(pkg, policy))?.let { return it }
                val k = args.optString("key").lowercase()
                if (svc.global(k)) "Pressed $k." else "Unknown or refused key \"$k\"."
            }
            "open_app" -> openApp(ctx, svc, args.optString("name"), pkg, policy)
            "open_url" -> {
                val url = args.optString("url")
                gate(Safety.checkUrl(url, policy))?.let { return it }
                try {
                    val i = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    (svc ?: ctx).startActivity(i)
                    "Opened the link."
                } catch (e: Exception) { "Couldn't open the link: ${e.message}" }
            }
            else -> if (name.startsWith("github_")) githubRun(name, args) else "Unknown tool \"$name\"."
        }
    }

    /** GitHub tools. Never throws: every failure comes back as text the agent can read and relay. */
    private suspend fun githubRun(name: String, a: JSONObject): String = withContext(Dispatchers.IO) {
        if (!GitHub.isConfigured()) return@withContext "No GitHub token yet. Ask the user to add one in Settings > GitHub."
        val isWrite = name in setOf("github_write_file", "github_delete_file", "github_create_branch", "github_create_pr")
        if (isWrite && !Prefs.githubAllowWrite) return@withContext "GitHub writing is switched off. Ask the user to enable \"Allow GitHub write\" in Settings > GitHub."
        val branch = a.optString("branch").ifBlank { Prefs.githubBranch }
        try {
            when (name) {
                "github_list_repos" -> GitHub.listRepos().joinToString("\n").ifBlank { "No repositories found." }
                "github_repo_info" -> {
                    val (o, r) = repoArgs(a)
                    val info = GitHub.repoInfo(o, r)
                    "${info.optString("full_name")}\nDefault branch: ${info.optString("default_branch")}\n${info.optString("description")}"
                }
                "github_list_files" -> {
                    val (o, r) = repoArgs(a)
                    val ref = a.optString("ref").ifBlank { GitHub.defaultBranch(o, r) }
                    GitHub.tree(o, r, ref).take(400).joinToString("\n") { (p, t) -> if (t == "tree") "$p/" else p }
                }
                "github_read_file" -> {
                    val (o, r) = repoArgs(a)
                    val (text, cut) = GitHub.readFile(o, r, a.getString("path"), a.optString("ref").ifBlank { null })
                    if (cut) text + "\n\n[... truncated; the file is longer than ${GitHub.MAX_FILE_CHARS} characters]" else text
                }
                "github_search_code" -> { val (o, r) = repoArgs(a); GitHub.searchCode(o, r, a.getString("query")).joinToString("\n").ifBlank { "No matches." } }
                "github_list_commits" -> { val (o, r) = repoArgs(a); GitHub.commits(o, r, a.optString("ref").ifBlank { null }).joinToString("\n").ifBlank { "No commits." } }
                "github_list_issues" -> { val (o, r) = repoArgs(a); GitHub.listIssues(o, r).joinToString("\n").ifBlank { "No open issues." } }
                "github_write_file" -> { val (o, r) = repoArgs(a); val sha = GitHub.writeFile(o, r, a.getString("path"), a.getString("content"), a.optString("message"), branch); "Committed ${a.getString("path")} ($sha)." }
                "github_delete_file" -> { val (o, r) = repoArgs(a); val sha = GitHub.deleteFile(o, r, a.getString("path"), a.optString("message"), branch); "Deleted ${a.getString("path")} ($sha)." }
                "github_create_branch" -> { val (o, r) = repoArgs(a); GitHub.createBranch(o, r, a.getString("branch"), a.optString("from").ifBlank { GitHub.defaultBranch(o, r) }); "Created branch ${a.getString("branch")}." }
                "github_create_pr" -> { val (o, r) = repoArgs(a); val n = GitHub.createPullRequest(o, r, a.getString("head"), a.getString("base"), a.getString("title"), a.optString("body")); "Opened pull request #$n." }
                else -> "Unknown GitHub tool \"$name\"."
            }
        } catch (e: ProviderError) {
            e.message ?: "GitHub call failed."
        } catch (e: Exception) {
            "GitHub call failed: ${e.message ?: e.javaClass.simpleName}"
        }
    }

    private fun repoArgs(a: JSONObject): Pair<String, String> =
        GitHub.resolveRepo(a.optString("owner").ifBlank { null }, a.optString("repo").ifBlank { null })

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
