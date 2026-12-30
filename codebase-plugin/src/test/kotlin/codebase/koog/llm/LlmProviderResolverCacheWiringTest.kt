package codebase.koog.llm

import codebase.CodebasePlugin
import codebase.koog.VibecodingTask
import codebase.koog.llm.cache.CachingLlmProvider
import codebase.koog.llm.cache.InMemoryLlmResponseCache
import codebase.koog.llm.routing.ThinkingLevel
import codebase.koog.svo.AutonomousSessionTask
import org.gradle.testfixtures.ProjectBuilder
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class LlmProviderResolverCacheWiringTest {
    @Test
    fun `resolveCached returns a CachingLlmProvider without performing network calls`() {
        val provider = LlmProviderResolver.resolveCached("gemini", InMemoryLlmResponseCache())

        assertIs<CachingLlmProvider>(provider)
    }

    @Test
    fun `resolveRoutedCached returns a CachingLlmProvider for an approved target`() {
        val provider =
            LlmProviderResolver.resolveRoutedCached(
                thinkingLevel = ThinkingLevel.OFF,
                requiredTokens = 0,
                virtualModel = "auto",
                cache = InMemoryLlmResponseCache(),
            )

        assertIs<CachingLlmProvider>(provider)
    }

    @Test
    fun `task llmCache property defaults to false and can be enabled without LLM call`(
        @TempDir tempDir: File,
    ) {
        val project =
            ProjectBuilder
                .builder()
                .withProjectDir(tempDir)
                .build()
        project.pluginManager.apply(CodebasePlugin::class.java)

        val vibecode = project.tasks.findByName("vibecode") as VibecodingTask
        assertFalse(vibecode.llmCache.get())
        vibecode.llmCache.set(true)
        assertTrue(vibecode.llmCache.get())

        val autonomous = project.tasks.findByName("autonomousSession") as AutonomousSessionTask
        assertFalse(autonomous.llmCache.get())
        autonomous.llmCache.set(true)
        assertTrue(autonomous.llmCache.get())
    }
}
