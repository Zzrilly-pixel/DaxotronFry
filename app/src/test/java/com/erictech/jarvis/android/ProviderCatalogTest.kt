package com.erictech.jarvis.android

import com.erictech.jarvis.android.core.Provider
import com.erictech.jarvis.android.core.ProviderKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The provider catalog is pure data: the routing kind and endpoint for every entry are checked here. */
class ProviderCatalogTest {
    @Test fun hasThirteenProviders() {
        assertEquals(13, Provider.values().size)
    }

    @Test fun idsAreUniqueAndLabelsAndModelsAreSet() {
        val ids = Provider.values().map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        for (p in Provider.values()) {
            assertTrue("${p.name} id", p.id.isNotBlank())
            assertTrue("${p.name} label", p.label.isNotBlank())
            assertTrue("${p.name} model", p.defaultModel.isNotBlank())
        }
    }

    @Test fun nativeApisUseTheirOwnKindAndNoBaseUrl() {
        assertEquals(ProviderKind.GEMINI, Provider.GEMINI.kind)
        assertEquals(ProviderKind.ANTHROPIC, Provider.ANTHROPIC.kind)
        assertEquals("", Provider.GEMINI.baseUrl)
        assertEquals("", Provider.ANTHROPIC.baseUrl)
    }

    @Test fun openAiFamilyCarriesABaseUrl() {
        val native = setOf(Provider.GEMINI, Provider.ANTHROPIC)
        for (p in Provider.values()) {
            if (p in native || p == Provider.LOCAL) continue
            assertEquals("${p.name} should speak OpenAI-compatible", ProviderKind.OPENAI, p.kind)
            assertTrue("${p.name} needs a base URL", p.baseUrl.startsWith("https://"))
        }
    }

    @Test fun localNeedsNoKeyAndHasNoLink() {
        assertTrue(Provider.LOCAL.keyLink.isEmpty())
        assertTrue(Provider.LOCAL.baseUrl.isEmpty())
    }

    @Test fun cloudProvidersLinkToAKeyPage() {
        for (p in Provider.values()) {
            if (p == Provider.LOCAL) continue
            assertTrue("${p.name} needs a key link", p.keyLink.startsWith("https://"))
        }
    }

    @Test fun lookupFallsBackToGemini() {
        assertEquals(Provider.GROQ, Provider.of("groq"))
        assertEquals(Provider.GEMINI, Provider.of(null))
        assertEquals(Provider.GEMINI, Provider.of("does-not-exist"))
    }
}
