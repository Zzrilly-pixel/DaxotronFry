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

        // ---- GitHub: the "add your repository" tools. Reads work once a token is saved; writes need the user's switch. ----
        ToolDecl("github_list_repos", "List the user's GitHub repositories (as owner/name) using their saved token. Use it to help them pick a repository.", obj()),
        ToolDecl("github_repo_info", "Show a GitHub repository's description, default branch, language and stars. repo is \"owner/name\" (optional; defaults to the one saved in Settings).", obj("repo" to "owner/name (optional)", "branch" to "branch (optional)")),
        ToolDecl("github_list_files", "List every file path in a GitHub repository. Call this before reading or editing so you use exact paths.", obj("repo" to "owner/name (optional)", "branch" to "branch (optional)")),
        ToolDecl("github_read_file", "Read a text file from a GitHub repository. Read the file before changing it.", obj("path" to "The file's path inside the repo", "repo" to "owner/name (optional)", "branch" to "branch (optional)", required = listOf("path"))),
        ToolDecl("github_search_code", "Search for text inside a GitHub repository and get the matching file paths.", obj("query" to "What to search for", "repo" to "owner/name (optional)", required = listOf("query"))),
        ToolDecl("github_list_commits", "List recent commits in a GitHub repository, optionally for a single file. Useful to see how a file changed.", obj("repo" to "owner/name (optional)", "path" to "file path (optional)", "branch" to "branch (optional)")),
        ToolDecl("github_list_issues", "List open or closed issues in a GitHub repository.", obj("repo" to "owner/name (optional)", "state" to "open, closed or all (default open)")),
        ToolDecl("github_write_file", "Create or replace a file in a GitHub repository (one commit). Read the file first, then send the COMPLETE new content, never a fragment. Needs the writing switch on in Settings > GitHub.", obj("path" to "The file's path inside the repo", "content" to "The complete new file content", "message" to "Commit message (optional)", "repo" to "owner/name (optional)", "branch" to "branch (optional)", required = listOf("path", "content"))),
        ToolDecl("github_delete_file", "Delete a file from a GitHub repository (one commit). Needs the writing switch on in Settings > GitHub.", obj("path" to "The file path to delete", "message" to "Commit message (optional)", "repo" to "owner/name (optional)", "branch" to "branch (optional)", required = listOf("path"))),
        ToolDecl("github_create_branch", "Create a new branch in a GitHub repository, from another branch or the default branch.", obj("name" to "The new branch name", "from" to "Branch to copy (optional)", "repo" to "owner/name (optional)", required = listOf("name"))),
        ToolDecl("github_create_pr", "Open a pull request in a GitHub repository from a head branch into a base branch. Good after committing a fix on a new branch.", obj("title" to "Pull request title", "head" to "The branch holding the changes", "base" to "Branch to merge into (optional)", "body" to "Description (optional)", "repo" to "owner/name (optional)", required = listOf("title", "head"))),
    )

    private fun noService() =
        "Phone control isn't switched on: DaxotronQa needs its Accessibility service enabled in Android Settings > Accessibility. Tell the user; don't pretend the action happened."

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

    /** GitHub tool bodies; run off the main thread because they make network calls. Never throws. */
    private suspend fun githubRun(name: String, a: JSONObject): String = withContext(Dispatchers.IO) {
        if (!GitHub.isConfigured()) return@withContext "GitHub isn't connected yet: add a personal access token in Settings > GitHub."
        val write = name in setOf("github_write_file", "github_delete_file", "github_create_branch", "github_create_pr")
        if (write && !Prefs.githubAllowWrite) {
            return@withContext "Writing to GitHub is off. Ask the user to turn on \"Allow DaxotronQa to write to this repository\" in Settings > GitHub, then try again."
        }
        try {
            when (name) {
                "github_list_repos" -> GitHub.listRepos().let {
                    if (it.isEmpty()) "No repositories are visible to this token." else "Repositories:\n" + it.joinToString("\n")
                }
                "github_repo_info" -> {
                    val (o, r) = GitHub.resolveRepo(a.optString("repo"), null)
                    val info = GitHub.repoInfo(o, r)
                    buildString {
                        append(info.optString("full_name")).append(" (default branch: ").append(info.optString("default_branch")).append(")\n")
                        info.optString("description").takeIf { it.isNotBlank() }?.let { append(it).append("\n") }
                        append("Language: ").append(info.optString("language", "?")).append(" · Stars: ").append(info.optInt("stargazers_count"))
                            .append(" · Private: ").append(info.optBoolean("private"))
                    }
                }
                "github_list_files" -> {
                    val (o, r) = GitHub.resolveRepo(a.optString("repo"), null)
                    val files = GitHub.tree(o, r, a.optString("branch"))
                    if (files.isEmpty()) "No files found." else
                        "Files (${files.size}):\n" + files.take(400).joinToString("\n") + if (files.size > 400) "\n[... ${files.size - 400} more]" else ""
                }
                "github_read_file" -> {
                    val (o, r) = GitHub.resolveRepo(a.optString("repo"), null)
                    val path = a.optString("path")
                    "Contents of $path:\n\n" + GitHub.readFile(o, r, path, a.optString("branch"))
                }
                "github_search_code" -> {
                    val (o, r) = GitHub.resolveRepo(a.optString("repo"), null)
                    val hits = GitHub.searchCode(o, r, a.optString("query"))
                    if (hits.isEmpty()) "No matches." else "Matches:\n" + hits.joinToString("\n")
                }
                "github_list_commits" -> {
                    val (o, r) = GitHub.resolveRepo(a.optString("repo"), null)
                    val cs = GitHub.commits(o, r, a.optString("path").ifBlank { null }, a.optString("branch").ifBlank { null })
                    if (cs.isEmpty()) "No commits found." else cs.joinToString("\n") {
                        "${it.optString("sha")} · ${it.optString("date").take(10)} · ${it.optString("author")}: ${it.optString("message")}"
                    }
                }
                "github_list_issues" -> {
                    val (o, r) = GitHub.resolveRepo(a.optString("repo"), null)
                    val iss = GitHub.listIssues(o, r, a.optString("state").ifBlank { "open" })
                    if (iss.isEmpty()) "No issues." else iss.joinToString("\n") { "#${it.optInt("number")} [${it.optString("state")}] ${it.optString("title")}" }
                }
                "github_write_file" -> {
                    val (o, r) = GitHub.resolveRepo(a.optString("repo"), null)
                    val path = a.optString("path")
                    val res = GitHub.writeFile(o, r, path, a.optString("content"), a.optString("message").ifBlank { "Update $path" }, a.optString("branch").ifBlank { null })
                    "Committed $path to $o/$r (${res.optJSONObject("commit")?.optString("sha")?.take(10).orEmpty()})."
                }
                "github_delete_file" -> {
                    val (o, r) = GitHub.resolveRepo(a.optString("repo"), null)
                    val path = a.optString("path")
                    GitHub.deleteFile(o, r, path, a.optString("message").ifBlank { "Delete $path" }, a.optString("branch").ifBlank { null })
                    "Deleted $path from $o/$r."
                }
                "github_create_branch" -> {
                    val (o, r) = GitHub.resolveRepo(a.optString("repo"), null)
                    val res = GitHub.createBranch(o, r, a.optString("name"), a.optString("from").ifBlank { null })
                    "Created branch ${res.optString("ref").removePrefix("refs/heads/")} in $o/$r."
                }
                "github_create_pr" -> {
                    val (o, r) = GitHub.resolveRepo(a.optString("repo"), null)
                    val res = GitHub.createPullRequest(o, r, a.optString("title"), a.optString("head"), a.optString("base").ifBlank { null }, a.optString("body").ifBlank { null })
                    "Opened pull request #${res.optInt("number")}: ${res.optString("html_url")}"
                }
                else -> "Unknown GitHub tool \"$name\"."
            }
        } catch (e: ProviderError) {
            "GitHub: ${e.message}"
        } catch (e: Exception) {
            "GitHub tool error: ${e.message ?: e.javaClass.simpleName}"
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
