package com.erictech.jarvis.android.core

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Base64

/**
 * A small GitHub REST client for the "add your repository" feature: list repositories, browse the file tree, read
 * and search files, and (only when the user allows it) commit, branch and open pull requests. It uses the user's own
 * token, which is stored encrypted alongside the API keys. Nothing here runs unless a token is saved in Settings.
 *
 * The goal is that the user can point DaxotronQa at their repo and say "fix this" using whichever AI provider they
 * configured: reads are free, every write is a normal commit (never a force push) and is gated by a user switch.
 */
object GitHub {
    private const val API = "https://api.github.com"

    /** A single file read is truncated to this many characters before going to the model, to protect the context window. */
    const val MAX_FILE_CHARS = 40000

    fun isConfigured() = Prefs.hasGithubToken()

    private fun headers(extra: Map<String, String> = emptyMap()): Map<String, String> = buildMap {
        put("Accept", "application/vnd.github+json")
        put("X-GitHub-Api-Version", "2022-11-28")
        val t = Prefs.githubToken()
        if (t.isNotBlank()) put("Authorization", "Bearer $t")
        putAll(extra)
    }

    private fun requireToken() {
        if (!Prefs.hasGithubToken()) throw ProviderError("key", "No GitHub token saved yet. Add one in Settings > GitHub.")
    }

    /** The "owner/name" the user is working on, or null when none is set. */
    fun currentRepo(): Pair<String, String>? = splitRepo(Prefs.githubRepo)

    /**
     * Splits "owner/name", a github.com URL, or either with extra path segments into (owner, name).
     * Pure, so it is unit-tested.
     */
    fun splitRepo(spec: String?): Pair<String, String>? {
        val s = spec?.trim().orEmpty()
        if (s.isEmpty()) return null
        val cleaned = s
            .removePrefix("https://github.com/").removePrefix("http://github.com/")
            .removePrefix("github.com/").trim('/').removeSuffix(".git")
        val parts = cleaned.split('/').filter { it.isNotBlank() }
        return if (parts.size < 2) null else parts[0] to parts[1]
    }

    /** Works out which repo a tool meant: an "owner/name" in either argument, separate owner + name, or the saved default. */
    fun resolveRepo(ownerArg: String?, repoArg: String?): Pair<String, String> {
        splitRepo(ownerArg)?.let { return it }
        splitRepo(repoArg)?.let { return it }
        if (!ownerArg.isNullOrBlank() && !repoArg.isNullOrBlank()) return ownerArg.trim() to repoArg.trim()
        return currentRepo() ?: throw ProviderError("other", "No repository set. Add one in Settings > GitHub as owner/name.")
    }

    /** URL-encodes each path segment but keeps the slashes. Pure, so it is unit-tested. */
    fun encodePath(path: String): String =
        path.trim('/').split('/').filter { it.isNotBlank() }.joinToString("/") { encodeComponent(it) }

    fun encodeComponent(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    fun encodeContent(text: String): String = Base64.getEncoder().encodeToString(text.toByteArray(Charsets.UTF_8))
    fun decodeContent(b64: String): String = String(Base64.getDecoder().decode(b64.replace(Regex("\\s"), "")), Charsets.UTF_8)

    /** Turns a GitHub error status into something the user can act on. Pure, so it is unit-tested. */
    fun describeError(code: Int, body: String): String {
        val msg = try { JSONObject(body).optString("message") } catch (e: Exception) { "" }
        return when (code) {
            401 -> "GitHub rejected the token (401). Check it in Settings > GitHub; it may have expired."
            403 -> if (body.contains("rate limit", true)) "GitHub rate limit reached. Wait a while and try again."
                   else "GitHub refused (403). The token is likely missing the 'repo' / Contents permission."
            404 -> "GitHub couldn't find that (404). Check the owner/name, branch, and that the token can see the repo."
            409 -> "The file changed on GitHub since I read it. Read it again and retry."
            422 -> "GitHub rejected the change${if (msg.isNotBlank()) ": $msg" else "."}"
            else -> "GitHub error $code${if (msg.isNotBlank()) ": $msg" else "."}"
        }
    }

    private fun call(method: String, path: String, body: JSONObject? = null, extra: Map<String, String> = emptyMap()): String {
        requireToken()
        val (code, text) = Http.raw(method, API + path, headers(extra), body?.toString())
        if (code in 200..299) return text
        throw ProviderError("other", describeError(code, text), code)
    }

    private fun obj(method: String, path: String, body: JSONObject? = null): JSONObject = JSONObject(call(method, path, body))
    private fun array(method: String, path: String): JSONArray = JSONArray(call(method, path))

    private fun repoPath(owner: String, repo: String) = "/repos/${encodeComponent(owner)}/${encodeComponent(repo)}"

    // ------------------------------------------------------------------ reads

    fun repoInfo(owner: String, repo: String): JSONObject = obj("GET", repoPath(owner, repo))

    fun defaultBranch(owner: String, repo: String): String =
        repoInfo(owner, repo).optString("default_branch").ifBlank { "main" }

    /** full_name of the user's repositories, most recently pushed first. */
    fun listRepos(limit: Int = 50): List<String> {
        val a = array("GET", "/user/repos?per_page=${limit.coerceIn(1, 100)}&sort=pushed&affiliation=owner,collaborator,organization_member")
        return (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optString("full_name")?.takeIf { n -> n.isNotBlank() } }
    }

    /** Every file path (blobs) in the repository at [ref], recursively. */
    fun tree(owner: String, repo: String, ref: String?): List<String> {
        val b = ref?.takeIf { it.isNotBlank() } ?: defaultBranch(owner, repo)
        val o = obj("GET", "${repoPath(owner, repo)}/git/trees/${encodeComponent(b)}?recursive=1")
        val t = o.optJSONArray("tree") ?: JSONArray()
        return (0 until t.length()).mapNotNull { i ->
            val e = t.optJSONObject(i) ?: return@mapNotNull null
            if (e.optString("type") != "blob") null else e.optString("path").takeIf { it.isNotBlank() }
        }
    }

    private fun readFileObj(owner: String, repo: String, path: String, ref: String?): JSONObject {
        val q = if (ref.isNullOrBlank()) "" else "?ref=${encodeComponent(ref)}"
        return obj("GET", "${repoPath(owner, repo)}/contents/${encodePath(path)}$q")
    }

    /** The decoded text of a file, truncated to [MAX_FILE_CHARS]. */
    fun readFile(owner: String, repo: String, path: String, ref: String?): String {
        val o = readFileObj(owner, repo, path, ref)
        val b64 = o.optString("content")
        val text = if (b64.isNotBlank()) decodeContent(b64) else ""
        return if (text.length > MAX_FILE_CHARS) text.take(MAX_FILE_CHARS) + "\n\n[... truncated by DaxotronQa at $MAX_FILE_CHARS characters]" else text
    }

    fun fileSha(owner: String, repo: String, path: String, ref: String?): String? =
        readFileObj(owner, repo, path, ref).optString("sha").takeIf { it.isNotBlank() }

    /** Paths whose content (or name) matches [query]; scoped to the repository. */
    fun searchCode(owner: String, repo: String, query: String, limit: Int = 20): List<String> {
        val q = "repo:$owner/$repo $query"
        val text = call("GET", "/search/code?per_page=${limit.coerceIn(1, 50)}&q=${encodeComponent(q)}", null,
            mapOf("Accept" to "application/vnd.github.text-match+json"))
        val a = JSONObject(text).optJSONArray("items") ?: JSONArray()
        return (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optString("path")?.takeIf { p -> p.isNotBlank() } }
    }

    /** Recent commits, optionally limited to a path. Each is {sha, message, author, date}. */
    fun commits(owner: String, repo: String, path: String?, ref: String?, limit: Int = 10): List<JSONObject> {
        val q = StringBuilder("?per_page=${limit.coerceIn(1, 50)}")
        if (!path.isNullOrBlank()) q.append("&path=${encodeComponent(path)}")
        if (!ref.isNullOrBlank()) q.append("&sha=${encodeComponent(ref)}")
        val a = array("GET", "${repoPath(owner, repo)}/commits$q")
        return (0 until a.length()).mapNotNull { i ->
            val c = a.optJSONObject(i) ?: return@mapNotNull null
            JSONObject()
                .put("sha", c.optString("sha").take(10))
                .put("message", c.optJSONObject("commit")?.optString("message")?.lineSequence()?.firstOrNull().orEmpty())
                .put("author", c.optJSONObject("commit")?.optJSONObject("author")?.optString("name").orEmpty())
                .put("date", c.optJSONObject("commit")?.optJSONObject("author")?.optString("date").orEmpty())
        }
    }

    fun listIssues(owner: String, repo: String, state: String = "open", limit: Int = 20): List<JSONObject> {
        val s = if (state in listOf("open", "closed", "all")) state else "open"
        val a = array("GET", "${repoPath(owner, repo)}/issues?state=$s&per_page=${limit.coerceIn(1, 50)}")
        return (0 until a.length()).mapNotNull { i ->
            val it = a.optJSONObject(i) ?: return@mapNotNull null
            if (it.has("pull_request")) null
            else JSONObject().put("number", it.optInt("number")).put("title", it.optString("title")).put("state", it.optString("state")).put("url", it.optString("html_url"))
        }
    }

    // ------------------------------------------------------------------ writes

    /** Creates or updates a file (one commit). Fetches the current sha automatically so an update works. */
    fun writeFile(owner: String, repo: String, path: String, content: String, message: String, branch: String?): JSONObject {
        val b = branch?.takeIf { it.isNotBlank() } ?: defaultBranch(owner, repo)
        val sha = try { fileSha(owner, repo, path, b) } catch (e: ProviderError) { if (e.code == 404) null else throw e }
        val body = JSONObject().put("message", message).put("content", encodeContent(content)).put("branch", b)
        if (!sha.isNullOrBlank()) body.put("sha", sha)
        return obj("PUT", "${repoPath(owner, repo)}/contents/${encodePath(path)}", body)
    }

    fun deleteFile(owner: String, repo: String, path: String, message: String, branch: String?): JSONObject {
        val b = branch?.takeIf { it.isNotBlank() } ?: defaultBranch(owner, repo)
        val sha = fileSha(owner, repo, path, b) ?: throw ProviderError("other", "The file \"$path\" isn't on branch \"$b\".")
        val body = JSONObject().put("message", message).put("sha", sha).put("branch", b)
        return obj("DELETE", "${repoPath(owner, repo)}/contents/${encodePath(path)}", body)
    }

    fun createBranch(owner: String, repo: String, name: String, fromRef: String?): JSONObject {
        val base = fromRef?.takeIf { it.isNotBlank() } ?: defaultBranch(owner, repo)
        val refObj = obj("GET", "${repoPath(owner, repo)}/git/ref/heads/${encodeComponent(base)}")
        val sha = refObj.optJSONObject("object")?.optString("sha").orEmpty()
        if (sha.isBlank()) throw ProviderError("other", "Couldn't find branch \"$base\" to branch from.")
        return obj("POST", "${repoPath(owner, repo)}/git/refs", JSONObject().put("ref", "refs/heads/$name").put("sha", sha))
    }

    fun createPullRequest(owner: String, repo: String, title: String, head: String, base: String?, bodyText: String?): JSONObject {
        val body = JSONObject().put("title", title).put("head", head)
        body.put("base", base?.takeIf { it.isNotBlank() } ?: defaultBranch(owner, repo))
        if (!bodyText.isNullOrBlank()) body.put("body", bodyText)
        return obj("POST", "${repoPath(owner, repo)}/pulls", body)
    }
}
