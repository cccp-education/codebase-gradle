package codebase.publishing

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File
import kotlin.text.Charsets.UTF_8

/**
 * Publication guard for issue #5 (port from capsule 0.0.28).
 *
 * A Gradle plugin must not force a Kotlin line — nor a platform that does — onto
 * the consumer's buildscript classpath. A Gradle 9.9.4 + Kotlin 2.4.21
 * `build.gradle.kts` consumer failed to load the plugin because three published
 * sources asked for `kotlin-stdlib 2.5.0`: the direct stdlib dependency, the
 * `workspace-bom` platform, and the transitive `graphify-plugin`.
 *
 * The fix: `compileOnly` the stdlib, keep the BOM build-time only (every
 * dependency is explicitly versioned, so the POM stays valid), and exclude the
 * stdlib from `graphify-plugin`. This guard locks the three decisions.
 */
class PublishedKotlinStdBoundaryTest {
    private val build = File(System.getProperty("user.dir")).resolve("build.gradle.kts").readText(UTF_8)

    @Test
    fun `the Kotlin stdlib is compileOnly, never published`() {
        assertTrue(
            build.contains("compileOnly(libs.kotlin.stdlib.jdk8)"),
            "kotlin-stdlib-jdk8 must stay compileOnly (issue #5)",
        )
        assertFalse(
            Regex("""\b(implementation|api)\(libs\.kotlin\.stdlib\.jdk8\)""").containsMatchIn(build),
            "kotlin-stdlib must never be published (a Kotlin consumer pins its own line)",
        )
    }

    @Test
    fun `the workspace BOM is build-time only, never published`() {
        assertTrue(
            build.contains("compileOnly(platform("),
            "the workspace BOM must stay compileOnly (issue #5)",
        )
        assertFalse(
            build.contains("implementation(platform("),
            "publishing the BOM puts its kotlin-stdlib constraint on the consumer classpath",
        )
    }

    @Test
    fun `graphify-plugin does not drag a Kotlin stdlib into consumers`() {
        assertTrue(
            build.contains("exclude(group = \"org.jetbrains.kotlin\", module = \"kotlin-stdlib\")"),
            "graphify-plugin's kotlin-stdlib transitive must be excluded (issue #5)",
        )
        assertTrue(
            build.contains("module = \"kotlin-stdlib-jdk8\""),
            "graphify-plugin's kotlin-stdlib-jdk8 transitive must be excluded (issue #5)",
        )
    }
}
