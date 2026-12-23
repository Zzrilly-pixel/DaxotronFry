package com.erictech.jarvis.android.ui

import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.erictech.jarvis.android.core.GitHub
import com.erictech.jarvis.android.core.Prefs
import com.erictech.jarvis.android.core.ProviderError
import com.erictech.jarvis.android.core.ProviderFactory
import com.erictech.jarvis.android.core.Turn

/**
 * The "add your repository" workspace. The user connects a GitHub token once (in Settings), then browses a
 * repository, opens a file, and asks their chosen AI provider to fix it. Nothing is committed until the user taps
 * Save to GitHub, so every change is reviewed first. Writes go to the selected branch and are ordinary commits.
 */
class GitHubActivity : AppCompatActivity() {
    private lateinit var content: LinearLayout
    private lateinit var busyLine: TextView

    private var repoPair: Pair<String, String>? = GitHub.currentRepo()
    private var branch: String = Prefs.githubBranch
    private var files: List<String> = emptyList()
    private var openPath: String? = null
    private var openContent: String = ""

    private var busy = false
    private lateinit var contentEdit: EditText
    private lateinit var messageEdit: EditText
    private lateinit var instructionEdit: EditText

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_LONG).show()
    private fun surface(color: Int, radius: Int = 16, stroke: Int = 0) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radius).toFloat(); if (stroke != 0) setStroke(dp(1), stroke)
    }
    private fun label(t: String, color: Int = MUTED, size: Float = 12f) = TextView(this).apply { text = t; setTextColor(color); textSize = size }
    private fun field(hint: String) = EditText(this).apply {
        this.hint = hint; setHintTextColor(MUTED); setTextColor(TEXT); textSize = 14f
        background = surface(PANEL, 12, BORDER); setPadding(dp(10), dp(8), dp(10), dp(8))
    }
    private fun button(t: String, color: Int = PANEL_RAISED, onClick: () -> Unit) = Button(this).apply {
        text = t; isAllCaps = false; textSize = 14f; setTextColor(TEXT)
        background = surface(color, 13, if (color == PANEL_RAISED) BORDER else 0)
        setOnClickListener { onClick() }
    }
    private fun gap(v: Int = 8) { content.addView(View(this), LinearLayout.LayoutParams(0, dp(v))) }
    private fun heading(t: String) { content.addView(TextView(this).apply { text = t; setTextColor(CYAN); textSize = 18f; typeface = Typeface.DEFAULT_BOLD; setPadding(0, dp(4), 0, dp(6)) }) }

    /**
     * Runs [work] off the main thread, shows [working] while it runs, and hands the result to [done] on the main
     * thread. A ProviderError or any other failure is shown as a toast instead.
     */
    private fun offMain(working: String, work: () -> String?, done: (String) -> Unit) {
        if (busy) { toast("One moment, still working on the last action."); return }
        busy = true
        busyLine.text = working
        Thread {
            val result = try { "=" + (work() ?: "") }
            catch (e: ProviderError) { "!" + (e.message ?: "Failed.") }
            catch (e: Exception) { "!" + (e.message ?: e.javaClass.simpleName) }
            runOnUiThread {
                busy = false; busyLine.text = ""
                if (result.startsWith("!")) toast(result.removePrefix("!")) else done(result.removePrefix("="))
            }
        }.start()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "GitHub workspace"
        busyLine = TextView(this).apply {
            setTextColor(AMBER); textSize = 13f; setPadding(dp(2), dp(4), dp(2), dp(4)); visibility = View.GONE
        }
        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(24))
        }
        val scroll = ScrollView(this).apply { setBackgroundColor(BG); addView(content); isFillViewport = true }
        val outer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setBackgroundColor(BG)
            addView(busyLine)
            addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        setContentView(outer)
        when {
            !GitHub.isConfigured() -> renderSetup("Connect GitHub with a personal access token to begin.")
            repoPair == null -> renderSetup("Pick a repository to work on.")
            else -> loadRepo()
        }
    }

    // ------------------------------------------------------------------ screens

    private fun renderSetup(message: String) {
        content.removeAllViews()
        heading("GitHub")
        content.addView(label(message, MUTED, 13f))
        gap(10)

        if (!GitHub.isConfigured()) {
            content.addView(label("Personal access token"))
            val token = field("ghp_... or github_pat_...").apply { inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD }
            content.addView(token)
            gap(6)
            content.addView(button("Save token") {
                val t = token.text.toString().trim()
                if (t.isEmpty()) { toast("Paste a token first."); return@button }
                if (!Prefs.setGithubToken(t)) { toast("Secure storage is unavailable on this phone."); return@button }
                toast("Token saved.")
                if (repoPair == null) renderSetup("Now pick a repository.") else loadRepo()
            })
            gap(4)
            content.addView(label("Create one at github.com/settings/tokens — a classic token with the 'repo' scope, or a fine-grained token with Contents read & write.", MUTED, 11f))
            gap(14)
        }

        content.addView(label("Repository (owner/name)"))
        val repoField = field("owner/name").apply { setText(Prefs.githubRepo) }
        content.addView(repoField)
        gap(6)
        content.addView(button("Open repository") {
            val spec = GitHub.splitRepo(repoField.text.toString())
            if (spec == null) { toast("Enter the repository as owner/name."); return@button }
            repoPair = spec
            Prefs.githubRepo = "${spec.first}/${spec.second}"
            loadRepo()
        })
        gap(6)
        content.addView(button("Load my repositories", PANEL) {
            offMain("Loading your repositories...", {
                GitHub.listRepos().joinToString("\n")
            }) { joined ->
                val list = joined.split("\n").filter { it.isNotBlank() }
                if (list.isEmpty()) { toast("No repositories are visible to this token."); return@offMain }
                AlertDialog.Builder(this).setTitle("Pick a repository").setItems(list.toTypedArray()) { _, i ->
                    val spec = GitHub.splitRepo(list[i]) ?: return@setItems
                    repoPair = spec; Prefs.githubRepo = list[i]; loadRepo()
                }.show()
            }
        })
    }

    private fun loadRepo() {
        val (o, r) = repoPair ?: return renderSetup("Pick a repository to work on.")
        openPath = null
        offMain("Loading $o/$r...", {
            GitHub.tree(o, r, branch.ifBlank { null }).joinToString("\n")
        }) { joined ->
            files = joined.split("\n").filter { it.isNotBlank() }
            renderRepo()
        }
    }

    private fun renderRepo() {
        val (o, r) = repoPair ?: return renderSetup("Pick a repository to work on.")
        content.removeAllViews()
        heading("$o/$r")
        val branchText = branch.ifBlank { "default branch" }
        content.addView(label("Branch: $branchText · ${files.size} files", MUTED, 12f))
        gap(8)

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(button("Change branch", PANEL) { promptBranch() }, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(4) })
        row.addView(button("Refresh", PANEL) { loadRepo() }, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(4) })
        content.addView(row)
        gap(6)

        val row2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row2.addView(button("New file", PANEL_RAISED) { promptNewFile() }, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(4) })
        row2.addView(button("Open on GitHub", PANEL) {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/$o/$r")))
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(4) })
        content.addView(row2)
        gap(10)

        content.addView(label("Tap a file to open it", MUTED, 11f))
        gap(4)
        if (files.isEmpty()) content.addView(label("No files found.", MUTED, 13f))
        files.forEach { path ->
            content.addView(TextView(this).apply {
                text = path
                setTextColor(TEXT); textSize = 13f
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = surface(PANEL, 10, BORDER)
                setOnClickListener { openFile(path) }
            }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(4) })
        }
    }

    private fun promptBranch() {
        val input = EditText(this).apply { hint = "branch name (blank = default)"; setHintTextColor(MUTED); setTextColor(TEXT); setText(branch) }
        AlertDialog.Builder(this).setTitle("Branch").setView(input)
            .setPositiveButton("Use branch") { _, _ -> branch = input.text.toString().trim(); Prefs.githubBranch = branch; loadRepo() }
            .setNegativeButton("Cancel", null).show()
    }

    private fun promptNewFile() {
        val input = EditText(this).apply { hint = "path/to/new-file.ext"; setHintTextColor(MUTED); setTextColor(TEXT) }
        AlertDialog.Builder(this).setTitle("New file").setView(input)
            .setPositiveButton("Create") { _, _ ->
                val path = input.text.toString().trim()
                if (path.isEmpty()) { toast("Enter a file path."); return@setPositiveButton }
                openPath = path; openContent = ""; renderFile()
            }
            .setNegativeButton("Cancel", null).show()
    }

    private fun openFile(path: String) {
        val (o, r) = repoPair ?: return
        offMain("Reading $path...", {
            GitHub.readFile(o, r, path, branch.ifBlank { null })
        }) { text ->
            openPath = path; openContent = text; renderFile()
        }
    }

    private fun renderFile() {
        val path = openPath ?: return renderRepo()
        val (o, r) = repoPair ?: return renderSetup("Pick a repository.")
        content.removeAllViews()
        heading(path)
        content.addView(label("$o/$r · branch ${branch.ifBlank { "default" }}", MUTED, 11f))
        gap(8)

        instructionEdit = field("What should the AI do? e.g. fix the crash in parse()").apply { setText("") }
        content.addView(instructionEdit)
        gap(6)
        content.addView(button("Fix with AI (${Prefs.provider.label})", BLUE) { aiFix() })
        gap(10)

        content.addView(label("File content (editable — this is what gets committed)"))
        contentEdit = EditText(this).apply {
            setText(openContent); setTextColor(TEXT); textSize = 13f
            typeface = Typeface.MONOSPACE
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            gravity = Gravity.TOP or Gravity.START
            minLines = 8
            background = surface(PANEL, 10, BORDER); setPadding(dp(10), dp(10), dp(10), dp(10))
        }
        content.addView(contentEdit)
        gap(8)

        messageEdit = field("Commit message").apply { setText("Update $path") }
        content.addView(messageEdit)
        gap(8)

        if (!Prefs.githubAllowWrite) {
            content.addView(label("Writing is off in Settings > GitHub. You can still edit here and copy the result, or turn writing on to commit.", AMBER, 12f))
            gap(6)
        }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(button("Back", PANEL) { openPath = null; renderRepo() }, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(4) })
        row.addView(button("Save to GitHub", GREEN_BTN) { saveFile() }, LinearLayout.LayoutParams(0, -2, 1.4f).apply { leftMargin = dp(4) })
        content.addView(row)
    }

    private fun aiFix() {
        val path = openPath ?: return
        val (_, _) = repoPair ?: return
        val instruction = instructionEdit.text.toString().trim().ifBlank { "Fix any bugs and improve this file. Keep its style and behaviour unchanged otherwise." }
        val bodyText = contentEdit.text.toString()
        val (chat, err) = ProviderFactory.create(Prefs.provider)
        if (chat == null) { toast(err ?: "No AI provider set up. Add a key in Settings."); return }
        val provider = Prefs.provider
        offMain("Asking ${provider.label} to edit $path...", {
            val system = "You are a careful senior software engineer editing a single file in a Git repository. " +
                "Reply with ONLY the complete, final content of the file. No explanations, no commentary, no markdown " +
                "code fences, no diff or patch markers — just the file. Preserve the file's language, formatting and style."
            val prompt = "File path: $path\n\nInstruction: $instruction\n\nCurrent file content:\n$bodyText"
            stripFences(chat.complete(system, listOf(Turn.User(prompt)), emptyList()).text)
        }) { newContent ->
            if (newContent.isBlank()) { toast("The model returned nothing."); return@offMain }
            openContent = newContent
            contentEdit.setText(newContent)
            messageEdit.setText("Fix $path with AI")
            toast("AI suggestion loaded. Review it, then tap Save to GitHub.")
        }
    }

    private fun saveFile() {
        val path = openPath ?: return
        val (o, r) = repoPair ?: return
        val text = contentEdit.text.toString()
        val message = messageEdit.text.toString().trim().ifBlank { "Update $path" }
        offMain("Committing $path...", {
            GitHub.writeFile(o, r, path, text, message, branch.ifBlank { null })
            "Committed $path to $o/$r."
        }) { result ->
            openContent = text
            toast(result)
            renderFile()
        }
    }

    /** Removes a wrapping ``` … ``` fence a model may add even when asked not to. */
    private fun stripFences(s: String): String {
        var t = s.trim()
        if (t.startsWith("```")) {
            t = t.removePrefix("```")
            val nl = t.indexOf('\n')
            if (nl >= 0) t = t.substring(nl + 1)
            if (t.endsWith("```")) t = t.removeSuffix("```")
            t = t.trim()
        }
        return t
    }

    companion object {
        private val BG = Color.rgb(8, 13, 23)
        private val TEXT = Color.rgb(231, 242, 250)
        private val MUTED = Color.rgb(143, 166, 185)
        private val CYAN = Color.rgb(78, 208, 255)
        private val BLUE = Color.rgb(26, 105, 162)
        private val GREEN_BTN = Color.rgb(24, 120, 92)
        private val PANEL = Color.rgb(15, 27, 42)
        private val PANEL_RAISED = Color.rgb(22, 42, 61)
        private val BORDER = Color.rgb(39, 61, 80)
        private val AMBER = Color.rgb(255, 207, 117)
    }
}
