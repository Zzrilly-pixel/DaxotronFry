package com.erictech.jarvis.android

import com.erictech.jarvis.android.core.GitHub
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The GitHub spec/URL helpers are pure, so they are unit-tested without any network or Android runtime. */
class GitHubTest {
    @Test fun splitsPlainSpec() {
        assertEquals("octocat" to "Hello-World", GitHub.splitRepo("octocat/Hello-World"))
    }

    @Test fun splitsHttpsUrlWithGitSuffix() {
        assertEquals("octocat" to "Hello-World", GitHub.splitRepo("https://github.com/octocat/Hello-World.git"))
    }

    @Test fun splitsBareHostAndTreePath() {
        assertEquals("octocat" to "Hello-World", GitHub.splitRepo("github.com/octocat/Hello-World"))
        assertEquals("octocat" to "Hello-World", GitHub.splitRepo("https://github.com/octocat/Hello-World/tree/main/src"))
    }

    @Test fun ignoresQueryAndFragment() {
        assertEquals("octocat" to "Hello-World", GitHub.splitRepo("octocat/Hello-World?tab=readme"))
        assertEquals("octocat" to "Hello-World", GitHub.splitRepo("octocat/Hello-World#install"))
    }

    @Test fun rejectsSpecsWithoutTwoNames() {
        assertNull(GitHub.splitRepo(""))
        assertNull(GitHub.splitRepo("   "))
        assertNull(GitHub.splitRepo(null))
        assertNull(GitHub.splitRepo("octocat"))
        assertNull(GitHub.splitRepo("https://github.com/"))
    }

    @Test fun encodesPathSegmentsButKeepsSlashes() {
        assertEquals("src/Main.kt", GitHub.encodePath("src/Main.kt"))
        assertEquals("a%20b/c%2Bd.kt", GitHub.encodePath("a b/c+d.kt"))
        assertEquals("README.md", GitHub.encodePath("/README.md/"))
    }

    @Test fun base64ContentRoundTrips() {
        val text = "hello\nworld \u00e9\u00e0"
        assertEquals(text, GitHub.decodeContent(GitHub.encodeContent(text)))
    }

    @Test fun describesErrorsWithAdvice() {
        assertTrue(GitHub.describeError(401, "{}").contains("401"))
        assertTrue(GitHub.describeError(403, "{\"message\":\"API rate limit exceeded\"}").contains("rate limit"))
        assertTrue(GitHub.describeError(404, "{}").contains("404"))
        assertTrue(GitHub.describeError(422, "{\"message\":\"Invalid request\"}").contains("Invalid request"))
    }
}
