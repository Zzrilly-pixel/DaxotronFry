package com.erictech.jarvis.android.ui

import android.app.AlertDialog
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.view.WindowCompat
import com.erictech.jarvis.android.R
import com.erictech.jarvis.android.core.GitHub
import com.erictech.jarvis.android.core.Prefs
import com.erictech.jarvis.android.core.ProviderError
import com.erictech.jarvis.android.core.ProviderFactory
import com.erictech.jarvis.android.core.Turn

/**
 * The "add a GitHub repo" workspace: connect a personal-access token, choose a repository, browse its files,
 * open one, ask the user's own AI to fix it, review, and commit. Reads are free; every write is gated behind the
 * "Allow GitHub write" switch, and nothing is committed until the user taps Save. No new dependency: it uses the
 * same [GitHub] REST client and [ProviderFactory] the rest of the app does.
 */
class GitHubActivity : AppCompatActivity() {
    private lateinit var token: EditText
    private lateinit var tokenState: TextView
    private lateinit var repoField: EditText
    private lateinit var branchField: EditText
    private lateinit var writeSwitch: SwitchCompat
    private lateinit var repoInfo: TextView
    private lateinit var filesBox: LinearLayout
    private lateinit var pathField: EditText
    private lateinit var editor: EditText
    private lateinit var instruction: EditText
    private lateinit var commitMessage: EditText
    private lateinit var openPr: SwitchCompat
    private lateinit var busyLabel: TextView

    private var loadedSha: String? = null
    private var busy = false

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun round(color: Int, radius: Int, strokeWidth: Int = 0, strokeColor: Int = 0) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(radius).toFloat(); if (strokeWidth > 0) setStroke(dp(strokeWidth), strokeColor)
    }
    private fun field(t: String) = TextView(this).apply {
        text = t; setTextColor(Palette.INK); textSize = 14f; setPadding(0, dp(14), 0, dp(4))
    }
    private fun note(t: String) = TextView(this).apply {
        text = t; setTextColor(Palette.MUTED); textSize = 12f; setLineSpacing(dp(2).toFloat(), 1f)
    }
    private fun edit(hint: String) = EditText(this).apply {
        this.hint = hint; setHintTextColor(Palette.FAINT); setTextColor(Palette.INK); textSize = 15f
        setSingleLine(true); background = round(Palette.CARD_SOFT, 14, 1, Palette.BORDER)
        setPadding(dp(14), dp(11), dp(14), dp(11))
    }
    private fun button(text: String, bg: Int = Palette.CARD, fg: Int = Palette.INK, stroke: Int = Palette.BORDER, onClick: () -> Unit) = TextView(this).apply {
        this.text = text; setTextColor(fg); textSize = 14f; gravity = Gravity.CENTER
        background = round(bg, 100, if (stroke != 0) 1 else 0, stroke)
        setPadding(dp(18), dp(12), dp(18), dp(12)); isClickable = true
        setOnClickListener { onClick() }
    }
    private fun section(title: String, build: (LinearLayout) -> Unit): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(18))
            background = round(Palette.CARD, 22, 1, Palette.BORDER)
        }
        card.addView(TextView(this).apply {
            text = title; textSize = 15f; setTextColor(Palette.INK); typeface = Typeface.DEFAULT_BOLD
        })
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        build(body)
        card.addView(body)
        return card
    }

    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_LONG).show()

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
            text = "GitHub workspace"
            textSize = 28f
            setTextColor(Palette.INK)
            typeface = Typeface.create("sans-serif-black", Typeface.BOLD)
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) })
        col.addView(note("Add a repository, browse it, and let your own AI open a fix as a commit or a pull request."), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })

        // ---- token ----
        col.addView(section("Access token") { body ->
            token = edit("paste a personal-access token").apply {
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            }
            body.addView(token, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })
            tokenState = note(""); body.addView(tokenState)
            body.addView(button("Save token") {
                val value = token.text.toString().trim()
                if (value.isBlank()) { toast("Paste a token first."); return@button }
                if (Prefs.setGithubToken(value)) {
                    token.setText(""); refreshTokenState(); toast("Token saved (encrypted).")
                } else toast("Couldn't save: secure storage is unavailable on this phone.")
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
            body.addView(note("Create a fine-grained token with the \"Contents\" permission (read is enough to browse; add write to commit). It is stored with the same encryption as your AI keys and only ever sent to api.github.com."))
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(20) })

        // ---- repository ----
        col.addView(section("Repository") { body ->
            repoField = edit("owner/name or a github.com URL")
            body.addView(repoField, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })
            branchField = edit("branch (blank = default)")
            body.addView(branchField, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
            body.addView(button("Use this repository") {
                val spec = GitHub.splitRepo(repoField.text.toString())
                if (spec == null) { toast("That doesn't look like owner/name."); return@button }
                Prefs.githubRepo = "${spec.first}/${spec.second}"
                Prefs.githubBranch = branchField.text.toString().trim()
                refreshRepoInfo(); toast("Working on ${spec.first}/${spec.second}.")
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
            body.addView(button("Load my repositories") { loadRepos() }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
            repoInfo = note(""); body.addView(repoInfo.apply { setPadding(0, dp(10), 0, 0) })
            writeSwitch = SwitchCompat(this).apply {
                text = "Allow GitHub write (commit, delete, branch, pull request)"
                setTextColor(Palette.INK); textSize = 14f; isChecked = Prefs.githubAllowWrite
                setPadding(0, dp(10), 0, dp(2))
                setOnCheckedChangeListener { _, on -> Prefs.githubAllowWrite = on }
            }
            body.addView(writeSwitch)
            body.addView(note("Off by default. Reading and browsing work without it. Turn it on only when you want the app (or your AI) to change the repository."))
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })

        // ---- files ----
        col.addView(section("Files") { body ->
            body.addView(button("List files") { listFiles() }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })
            filesBox = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, dp(6), 0, 0)
            }
            body.addView(filesBox)
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })

        // ---- editor ----
        col.addView(section("Open / edit a file") { body ->
            pathField = edit("path inside the repo, e.g. README.md")
            body.addView(pathField, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })
            body.addView(button("Open file") { openFile(pathField.text.toString().trim()) }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
            editor = EditText(this).apply {
                hint = "file contents"; setHintTextColor(Palette.FAINT); setTextColor(Palette.INK)
                textSize = 13f; gravity = Gravity.TOP or Gravity.START; minLines = 8
                background = round(Palette.CARD_SOFT, 14, 1, Palette.BORDER)
                setPadding(dp(14), dp(11), dp(14), dp(11))
            }
            body.addView(editor, LinearLayout.LayoutParams(-1, dp(240)).apply { topMargin = dp(10) })
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })

        // ---- AI fix ----
        col.addView(section("Ask your AI to fix or improve it") { body ->
            instruction = edit("e.g. add input validation and a docstring")
            body.addView(instruction, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })
            body.addView(button("Fix with AI", Palette.ACCENT, 0xFFFFFFFF.toInt(), 0) { fixWithAi() }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
            body.addView(note("Your AI returns the complete rewritten file; review it above before saving. Uses your current provider (${Prefs.provider.label})."))
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })

        // ---- save ----
        col.addView(section("Save back to GitHub") { body ->
            commitMessage = edit("commit message")
            body.addView(commitMessage, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(14) })
            openPr = SwitchCompat(this).apply {
                text = "Commit to a new branch and open a pull request"
                setTextColor(Palette.INK); textSize = 14f; isChecked = false
                setPadding(0, dp(10), 0, dp(2))
            }
            body.addView(openPr)
            body.addView(button("Save to GitHub", Palette.ACCENT, 0xFFFFFFFF.toInt(), 0) { save() }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
            busyLabel = note(""); body.addView(busyLabel)
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })

        setContentView(ScrollView(this).apply {
            setBackgroundColor(Palette.BG)
            addView(col)
        })

        // seed from saved state
        if (Prefs.githubRepo.isNotBlank()) repoField.setText(Prefs.githubRepo)
        if (Prefs.githubBranch.isNotBlank()) branchField.setText(Prefs.githubBranch)
        refreshTokenState()
        refreshRepoInfo()
    }

    // ---------------------------------------------------------------- helpers

    private fun refreshTokenState() {
        tokenState.text = when {
            Prefs.hasGithubToken() -> "A token is saved (hidden). Paste a new one to replace it."
            Prefs.secretError != null -> Prefs.secretError
            else -> "No token saved yet."
        }
    }

    private fun refreshRepoInfo() {
        repoInfo.text = Prefs.githubRepo.takeIf { it.isNotBlank() }
            ?.let { "Working on $it" + (Prefs.githubBranch.takeIf { b -> b.isNotBlank() }?.let { b -> " on branch $b" } ?: "") }
            ?: "No repository selected yet."
    }

    /** Runs [work] on a background thread, then hands its string result (or error text) back to the UI thread. */
    private fun offMain(work: () -> String, done: (String) -> Unit = {}) {
        if (busy) { toast("Still working on the last action\u2026"); return }
        busy = true
        busyLabel.text = "Working\u2026"
        Thread {
            val result = try { work() } catch (e: ProviderError) { "!${e.message ?: "GitHub call failed."}" }
                catch (e: Exception) { "!${e.message ?: e.javaClass.simpleName}" }
            runOnUiThread {
                busy = false; busyLabel.text = ""
                done(result)
            }
        }.start()
    }

    private fun loadRepos() = offMain({
        GitHub.listRepos().joinToString("\n")
    }) { result ->
        if (result.startsWith("!")) { toast(result.drop(1)); return@offMain }
        val repos = result.lines().filter { it.isNotBlank() }
        if (repos.isEmpty()) { toast("No repositories visible to this token."); return@offMain }
        AlertDialog.Builder(this)
            .setTitle("Your repositories")
            .setItems(repos.toTypedArray()) { _, which ->
                Prefs.githubRepo = repos[which]; repoField.setText(repos[which]); refreshRepoInfo()
                toast("Working on ${repos[which]}.")
            }
            .show()
    }

    private fun listFiles() = offMain({
        val (o, r) = GitHub.currentRepo() ?: throw ProviderError("other", "Choose a repository first.")
        val ref = Prefs.githubBranch.takeIf { it.isNotBlank() } ?: GitHub.defaultBranch(o, r)
        GitHub.tree(o, r, ref).filter { it.second == "blob" }.map { it.first }.joinToString("\n")
    }) { result ->
        filesBox.removeAllViews()
        if (result.startsWith("!")) { toast(result.drop(1)); return@offMain }
        val files = result.lines().filter { it.isNotBlank() }
        if (files.isEmpty()) { toast("This repository has no files."); return@offMain }
        for (path in files.take(120)) {
            filesBox.addView(button(path, Palette.CARD_SOFT, Palette.INK, Palette.BORDER) {
                pathField.setText(path); openFile(path)
            }.apply {
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                textSize = 13f
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        }
        if (files.size > 120) filesBox.addView(note("+${files.size - 120} more; type a path above to open one.").apply { setPadding(0, dp(8), 0, 0) })
    }

    private fun openFile(path: String) {
        if (path.isBlank()) { toast("Type a file path first."); return }
        offMain({
            val (o, r) = GitHub.currentRepo() ?: throw ProviderError("other", "Choose a repository first.")
            val ref = Prefs.githubBranch.takeIf { it.isNotBlank() } ?: GitHub.defaultBranch(o, r)
            val sha = GitHub.fileSha(o, r, path, ref)
            val (text, cut) = GitHub.readFile(o, r, path, ref)
            sha.orEmpty() + "\u0000" + (if (cut) "$text\n\n[... truncated at ${GitHub.MAX_FILE_CHARS} characters; a save will overwrite the whole file with what is shown here]" else text)
        }) { result ->
            if (result.startsWith("!")) { toast(result.drop(1)); return@offMain }
            val split = result.indexOf('\u0000')
            loadedSha = result.substring(0, split).ifBlank { null }
            pathField.setText(path)
            editor.setText(result.substring(split + 1))
            if (commitMessage.text.isBlank()) commitMessage.setText("Update $path")
        }
    }

    private fun fixWithAi() {
        val text = editor.text.toString()
        if (text.isBlank()) { toast("Open or paste a file first."); return }
        val ask = instruction.text.toString().trim().ifBlank { "Improve this file: fix bugs and make it clear and correct." }
        val (provider, err) = ProviderFactory.create(Prefs.provider)
        if (provider == null) { toast(err ?: "No provider available."); return }
        val path = pathField.text.toString().ifBlank { "the file" }
        offMain({
            val system = "You are a precise senior engineer editing a file from a GitHub repository. " +
                "Reply with ONLY the complete new file content: no explanation, no markdown code fences, no diffs, no line numbers. " +
                "Keep the file's language, style and public behaviour unless the request says otherwise. If the request is unclear, make the smallest sensible improvement."
            val user = "File: $path\n\nRequest: $ask\n\nCurrent content:\n$text"
            provider.complete(system, listOf(Turn.User(user)), emptyList()).text
        }) { result ->
            if (result.startsWith("!")) { toast(result.drop(1)); return@offMain }
            editor.setText(stripFences(result)); toast("Updated above \u2014 review, then Save.")
        }
    }

    private fun save() {
        if (!Prefs.githubAllowWrite) { toast("Turn on \"Allow GitHub write\" first."); return }
        val path = pathField.text.toString().trim()
        if (path.isBlank()) { toast("Type a file path first."); return }
        val content = editor.text.toString()
        val message = commitMessage.text.toString().trim().ifBlank { "Update $path" }
        val pr = openPr.isChecked
        offMain({
            val (o, r) = GitHub.currentRepo() ?: throw ProviderError("other", "Choose a repository first.")
            val base = Prefs.githubBranch.takeIf { it.isNotBlank() } ?: GitHub.defaultBranch(o, r)
            if (!pr) {
                val sha = GitHub.writeFile(o, r, path, content, message, base, loadedSha)
                "Committed $path ($sha)."
            } else {
                val newBranch = "daxotron-fry/" + System.currentTimeMillis()
                GitHub.createBranch(o, r, newBranch, base)
                GitHub.writeFile(o, r, path, content, message, newBranch, null)
                val n = GitHub.createPullRequest(o, r, newBranch, base, message, "Opened by DaxotronFry from $path.")
                "Committed $path to $newBranch and opened pull request #$n."
            }
        }) { result ->
            if (result.startsWith("!")) { toast(result.drop(1)); return@offMain }
            val (o, r) = GitHub.currentRepo() ?: return@offMain
            val ref = Prefs.githubBranch.takeIf { it.isNotBlank() } ?: GitHub.defaultBranch(o, r)
            loadedSha = GitHub.fileSha(o, r, path, ref)
            toast(result)
        }
    }

    /** If the model wrapped its answer in ``` fences, unwrap it. */
    private fun stripFences(s: String): String {
        var t = s.trim()
        if (t.startsWith("```")) {
            val nl = t.indexOf('\n')
            if (nl >= 0) t = t.substring(nl + 1)
            val end = t.lastIndexOf("```")
            if (end >= 0) t = t.substring(0, end)
        }
        return t.trim('\n')
    }
}
