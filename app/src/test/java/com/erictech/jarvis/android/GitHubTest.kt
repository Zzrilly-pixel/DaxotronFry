package com.erictech.jarvis.android

import com.erictech.jarvis.android.core.GitHub
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The pure parts of the GitHub client: parsing what the user types and turning GitHub's errors into advice. */
class GitHubTest {
    @Test fun splitRepoAcceptsTheShapesPeoplePaste() {
        assertEquals("owner" to "name", GitHub.splitRepo("owner/name"))
        assertEquals("owner" to "name", GitHub.splitRepo("  owner/name  "))
        assertEquals("owner" to "name", GitHub.splitRepo("https://github.com/owner/name"))
        assertEquals("owner" to "name", GitHub.splitRepo("http://github.com/owner/name"))
        assertEquals("owner" to "name", GitHub.splitRepo("github.com/owner/name"))
        assertEquals("owner" to "name", GitHub.splitRepo("owner/name.git"))
        assertEquals("owner" to "name", GitHub.splitRepo("owner/name/tree/main"))
        assertEquals("owner" to "name", GitHub.splitRepo("https://github.com/owner/name/"))
    }

    @Test fun splitRepoRejectsMissingPieces() {
        assertNull(GitHub.splitRepo(null))
        assertNull(GitHub.splitRepo(""))
        assertNull(GitHub.splitRepo("   "))
        assertNull(GitHub.splitRepo("justoneword"))
    }

    @Test fun encodePathKeepsSlashesButEscapesSegments() {
        assertEquals("src/main/a%20b.kt", GitHub.encodePath("src/main/a b.kt"))
        assertEquals("README.md", GitHub.encodePath("/README.md"))
        assertEquals("a/b/c", GitHub.encodePath("a/b/c/"))
        assertEquals("weird%23name.txt", GitHub.encodePath("weird#name.txt"))
    }

    @Test fun contentRoundTripsThroughBase64() {
        val text = "fun main() {\n  println(\"hi ünïcode ✓\")\n}\n"
        assertEquals(text, GitHub.decodeContent(GitHub.encodeContent(text)))
    }

    @Test fun errorsBecomeActionableAdvice() {
        assertTrue(GitHub.describeError(401, "{}").contains("token"))
        assertTrue(GitHub.describeError(403, "{\"message\":\"API rate limit exceeded\"}").contains("rate limit"))
        assertTrue(GitHub.describeError(403, "{}").contains("permission"))
        assertTrue(GitHub.describeError(404, "{}").contains("404"))
        assertTrue(GitHub.describeError(409, "{}").contains("changed"))
        assertTrue(GitHub.describeError(422, "{\"message\":\"Invalid request\"}").contains("Invalid request"))
        assertTrue(GitHub.describeError(500, "{\"message\":\"boom\"}").contains("boom"))
        assertTrue(GitHub.describeError(500, "not json").contains("500"))
    }
}
