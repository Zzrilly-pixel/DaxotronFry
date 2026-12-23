package com.erictech.jarvis.android

import com.erictech.jarvis.android.core.Provider
import com.erictech.jarvis.android.core.ProviderKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The provider catalog: every entry is complete, ids are unique, and routing picks the right wire format. */
class ProviderCatalogTest {
    @Test fun everyProviderIsComplete() {
        for (p in Provider.values()) {
            assertTrue("${p.name} has a blank id", p.id.isNotBlank())
            assertTrue("${p.name} has a blank label", p.label.isNotBlank())
            assertTrue("${p.name} has a blank default model", p.defaultModel.isNotBlank())
            // Local needs no signup, so it is the only provider without a "get a key" link.
            if (p != Provider.LOCAL) assertTrue("${p.name} has a blank key link", p.keyLink.startsWith("http"))
        }
    }

    @Test fun idsAreUniqueAndLowercase() {
        val ids = Provider.values().map { it.id }
        assertEquals("Duplicate provider ids", ids.size, ids.toSet().size)
        for (id in ids) assertEquals("Provider id should be lowercase: $id", id, id.lowercase())
    }

    @Test fun openAiStyleProvidersHaveHttpsEndpoints() {
        for (p in Provider.values()) {
            if (p.kind != ProviderKind.OPENAI) continue
            if (p == Provider.LOCAL) { assertEquals("Local uses the user's own URL, not a built-in one", "", p.baseUrl); continue }
            assertTrue("${p.name} should have an https endpoint", p.baseUrl.startsWith("https://"))
        }
        // Gemini and Claude speak their native APIs; their endpoints are fixed in code, so no baseUrl is stored.
        assertEquals("", Provider.GEMINI.baseUrl)
        assertEquals("", Provider.ANTHROPIC.baseUrl)
    }

    @Test fun routingPicksTheRightWireFormat() {
        assertEquals(ProviderKind.GEMINI, Provider.GEMINI.kind)
        assertEquals(ProviderKind.ANTHROPIC, Provider.ANTHROPIC.kind)
        // Everything else speaks the OpenAI-compatible API.
        assertEquals(ProviderKind.OPENAI, Provider.OPENAI.kind)
        assertEquals(ProviderKind.OPENAI, Provider.OPENROUTER.kind)
        assertEquals(ProviderKind.OPENAI, Provider.GROQ.kind)
        assertEquals(ProviderKind.OPENAI, Provider.DEEPSEEK.kind)
    }

    @Test fun ofResolvesIdsAndFallsBackToGemini() {
        assertEquals(Provider.OPENAI, Provider.of("openai"))
        assertEquals(Provider.OPENROUTER, Provider.of("openrouter"))
        assertEquals(Provider.GEMINI, Provider.of("not-a-provider"))
        assertEquals(Provider.GEMINI, Provider.of(null))
    }

    @Test fun defaultModelIsNotAnotherProviders() {
        assertNotEquals(Provider.GEMINI.defaultModel, Provider.ANTHROPIC.defaultModel)
        assertTrue("Gemini default should look like a Gemini model", Provider.GEMINI.defaultModel.startsWith("gemini"))
    }
}
