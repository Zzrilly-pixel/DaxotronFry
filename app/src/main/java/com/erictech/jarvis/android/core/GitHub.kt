package com.erictech.jarvis.android.core

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Base64

/**
 * A small GitHub REST client (api.github.com) using the user's own personal-access token, stored encrypted.
 * Reads work with any token; writes (commit / delete / branch / pull request) are additionally gated by the
 * caller on the user's "allow GitHub write" switch. No new dependency: it rides on the same OkHttp + org.json
 * the app already uses.
 */
object GitHub {
    private const val API = "https://api.github.com"
    const val MAX_FILE_CHARS = 40000

    private fun requireToken(): String {
        val t = Prefs.githubToken()
        if (t.isBlank()) throw ProviderError("key", "No GitHub token yet. Add one in Settings > GitHub.")
        return t
    }

    fun isConfigured(): Boolean = Prefs.hasGithubToken()
    fun currentRepo(): Pair<String, String>? = splitRepo(Prefs.githubRepo)

    /**
     * Accepts "owner/name", a full https URL, "github.com/owner/name", a trailing ".git", or a "/tree/<branch>" path.
     * Returns null when it can't see two names.
     */
    fun splitRepo(spec: String?): Pair<String, String>? {
        var s = spec?.trim().orEmpty()
        if (s.isEmpty()) return null
        s = s.removePrefix("https://").removePrefix("http://")
        s = s.removePrefix("www.").removePrefix("github.com/")
        s = s.substringBefore('?').substringBefore('#')
        val parts = s.split('/').filter { it.isNotBlank() }
        if (parts.size < 2) return null
        val owner = parts[0]
        val repo = parts[1].removeSuffix(".git")
        if (owner.isBlank() || repo.isBlank()) return null
        return owner to repo
    }

    /** Fills a missing owner/repo from the saved repository, or throws a friendly error. */
    fun resolveRepo(ownerArg: String?, repoArg: String?): Pair<String, String> {
        val o = ownerArg?.trim().orEmpty()
        val r = repoArg?.trim().orEmpty()
        if (o.isNotBlank() && r.isNotBlank()) return o to r.removeSuffix(".git")
        return currentRepo() ?: throw ProviderError("other", "No repository selected. Pick one first.")
    }

    /** URL-encodes each path segment but keeps the separating slashes, as the contents API expects. */
    fun encodePath(path: String): String =
        path.trim('/').split('/').filter { it.isNotBlank() }.joinToString("/") { encodeComponent(it) }

    private fun encodeComponent(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    fun encodeContent(text: String): String = Base64.getEncoder().encodeToString(text.toByteArray(Charsets.UTF_8))
    fun decodeContent(b64: String): String =
        String(Base64.getDecoder().decode(b64.replace("\n", "").replace("\r", "")), Charsets.UTF_8)

    /** Turns an HTTP status (and GitHub's message) into advice the user can act on. */
    fun describeError(code: Int, body: String): String {
        val msg = try {
            when (val m = JSONObject(body).opt("message")) { is String -> m; else -> "" }
        } catch (ex: Exception) { "" }
        return when (code) {
            401 -> "GitHub rejected the token (401). Create a new one with repo access."
            403 -> if (msg.contains("rate limit", true))
                "GitHub rate limit reached (403). Wait a few minutes, or use a token with a higher limit."
            else "GitHub refused this (403): the token is missing permission for this repository."
            404 -> "Not found (404): check the owner/name, the branch, and that the token can see this repository."
            409 -> "The file changed on GitHub since it was loaded (409). Reload and try again."
            422 -> "GitHub rejected the change (422)${if (msg.isNotBlank()) ": $msg" else "."}"
            else -> "GitHub error $code${if (msg.isNotBlank()) ": $msg" else "."}"
        }
    }

    private fun headers(): Map<String, String> = mapOf(
        "Authorization" to "Bearer ${requireToken()}",
        "Accept" to "application/vnd.github+json",
        "X-GitHub-Api-Version" to "2022-11-28",
        "User-Agent" to "DaxotronFry",
    )

    private fun call(method: String, path: String, body: JSONObject? = null): String {
        val (code, text) = Http.raw(method, if (path.startsWith("http")) path else API + path, headers(), body?.toString())
        if (code !in 200..299) throw ProviderError("other", describeError(code, text), code)
        return text
    }
    private fun obj(method: String, path: String, body: JSONObject? = null): JSONObject =
        call(method, path, body).takeIf { it.isNotBlank() }?.let { JSONObject(it) } ?: JSONObject()
    private fun array(method: String, path: String): JSONArray =
        call(method, path, null).takeIf { it.isNotBlank() }?.let { JSONArray(it) } ?: JSONArray()
    private fun repoPath(owner: String, repo: String, tail: String) = "/repos/$owner/$repo$tail"

    fun repoInfo(owner: String, repo: String): JSONObject = obj("GET", repoPath(owner, repo, ""))
    fun defaultBranch(owner: String, repo: String): String = repoInfo(owner, repo).optString("default_branch", "main")

    fun listRepos(limit: Int = 30): List<String> {
        val arr = array("GET", "/user/repos?per_page=$limit&sort=updated")
        return (0 until arr.length()).map { arr.getJSONObject(it).optString("full_name") }
    }

    /** The repo's file tree at [ref] as (path, type) pairs, where type is "blob" or "tree". */
    fun tree(owner: String, repo: String, ref: String): List<Pair<String, String>> {
        val arr = array("GET", repoPath(owner, repo, "/git/trees/$ref?recursive=1"))
        return (0 until arr.length()).map { arr.getJSONObject(it).getString("path") to arr.getJSONObject(it).optString("type", "blob") }
    }

    /** Returns (text, truncated). Large files are cut to [MAX_FILE_CHARS] so they fit a phone and most models. */
    fun readFile(owner: String, repo: String, path: String, ref: String?): Pair<String, Boolean> {
        val q = if (ref.isNullOrBlank()) "" else "?ref=$ref"
        val o = obj("GET", repoPath(owner, repo, "/contents/${encodePath(path)}$q"))
        val raw = decodeContent(o.optString("content", ""))
        return if (raw.length > MAX_FILE_CHARS) raw.take(MAX_FILE_CHARS) to true else raw to false
    }

    fun fileSha(owner: String, repo: String, path: String, ref: String?): String? {
        val q = if (ref.isNullOrBlank()) "" else "?ref=$ref"
        return try {
            obj("GET", repoPath(owner, repo, "/contents/${encodePath(path)}$q")).optString("sha").ifBlank { null }
        } catch (e: ProviderError) { if (e.code == 404) null else throw e }
    }

    fun searchCode(owner: String, repo: String, query: String, limit: Int = 20): List<String> {
        val q = URLEncoder.encode("$query repo:$owner/$repo", "UTF-8").replace("+", "%20")
        val arr = obj("GET", "/search/code?per_page=$limit&q=$q").optJSONArray("items") ?: JSONArray()
        return (0 until arr.length()).map { arr.getJSONObject(it).getString("path") }
    }

    fun commits(owner: String, repo: String, ref: String?, limit: Int = 20): List<String> {
        val tail = "/commits?per_page=$limit" + (if (ref.isNullOrBlank()) "" else "&sha=" + encodeComponent(ref))
        val arr = array("GET", repoPath(owner, repo, tail))
        return (0 until arr.length()).map {
            val c = arr.getJSONObject(it)
            val msg = c.optJSONObject("commit")?.optString("message").orEmpty().lineSequence().firstOrNull().orEmpty()
            "${c.optString("sha").take(7)}  $msg"
        }
    }

    fun listIssues(owner: String, repo: String, limit: Int = 20): List<String> {
        val arr = array("GET", repoPath(owner, repo, "/issues?state=open&per_page=$limit"))
        val out = ArrayList<String>()
        for (k in 0 until arr.length()) {
            val i = arr.getJSONObject(k)
            if (i.has("pull_request")) continue // the issues endpoint also returns pull requests
            out.add("#${i.optInt("number")}  ${i.optString("title")}")
        }
        return out
    }

    /** Creates or updates a file and commits it. Returns the short commit sha. */
    fun writeFile(owner: String, repo: String, path: String, text: String, message: String, branch: String, shaOverride: String? = null): String {
        val body = JSONObject()
            .put("message", message.ifBlank { "Update $path" })
            .put("content", encodeContent(text))
        if (branch.isNotBlank()) body.put("branch", branch)
        val sha = shaOverride ?: fileSha(owner, repo, path, branch.ifBlank { null })
        if (sha != null) body.put("sha", sha)
        val o = obj("PUT", repoPath(owner, repo, "/contents/${encodePath(path)}"), body)
        return o.optJSONObject("commit")?.optString("sha")?.take(7) ?: "ok"
    }

    fun deleteFile(owner: String, repo: String, path: String, message: String, branch: String): String {
        val sha = fileSha(owner, repo, path, branch.ifBlank { null })
            ?: throw ProviderError("other", "No such file to delete: $path")
        val body = JSONObject()
            .put("message", message.ifBlank { "Delete $path" })
            .put("sha", sha)
        if (branch.isNotBlank()) body.put("branch", branch)
        val o = obj("DELETE", repoPath(owner, repo, "/contents/${encodePath(path)}"), body)
        return o.optJSONObject("commit")?.optString("sha")?.take(7) ?: "ok"
    }

    /** Creates [newBranch] pointing at the head commit of [fromRef]. Returns the base sha. */
    fun createBranch(owner: String, repo: String, newBranch: String, fromRef: String): String {
        val base = obj("GET", repoPath(owner, repo, "/git/ref/heads/$fromRef"))
        val sha = base.getJSONObject("object").getString("sha")
        obj("POST", repoPath(owner, repo, "/git/refs"), JSONObject().put("ref", "refs/heads/$newBranch").put("sha", sha))
        return sha
    }

    /** Opens a pull request and returns its number. */
    fun createPullRequest(owner: String, repo: String, head: String, base: String, title: String, bodyText: String): Int {
        val o = obj("POST", repoPath(owner, repo, "/pulls"), JSONObject()
            .put("title", title).put("head", head).put("base", base).put("body", bodyText))
        return o.optInt("number")
    }
}
