package codebase.ci

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.io.File

/**
 * GitHub Actions SHA pinning guard (CNV-HYG-2 pilot).
 *
 * Every external `uses:` reference under `.github/workflows` and
 * `.github/actions` (recursively) must be pinned to a full 40-hex commit SHA. Mutable
 * branch/tag refs (`@main`, `@vN`) let an upstream (or our own composite
 * action) change the behaviour of CI without a review. Local `./...` refs and
 * `docker://...` images are out of scope (Docker images are pinned by digest
 * when applicable).
 *
 * Pure file parsing from the repository sources (no Gradle model, no network):
 * 1. every external `uses:` must match `@[0-9a-f]{40}`;
 * 2. no external `uses:` may keep a mutable `@main` / `@v<N>` ref;
 * 3. at least one `uses:` must be scanned (anti-vacuous guard).
 */
class WorkflowActionsPinnedTest {
    private val repoRoot: File =
        run {
            var dir = File(System.getProperty("user.dir")).absoluteFile
            while (dir.parentFile != null && !dir.resolve(".github/workflows").isDirectory) {
                dir = dir.parentFile
            }
            check(dir.resolve(".github/workflows").isDirectory) {
                ".github/workflows not found above ${System.getProperty("user.dir")}"
            }
            dir
        }

    private data class UsesRef(
        val file: String,
        val line: Int,
        val value: String,
    )

    private fun githubFiles(): List<File> {
        val workflows = repoRoot.resolve(".github/workflows")
        val actions = repoRoot.resolve(".github/actions")
        val workflowFiles =
            workflows
                .walkTopDown()
                .filter { it.isFile && (it.name.endsWith(".yml") || it.name.endsWith(".yaml")) }
                .toList()
        val actionFiles =
            if (actions.isDirectory) {
                actions
                    .walkTopDown()
                    .filter { it.isFile && (it.name == "action.yml" || it.name == "action.yaml") }
                    .toList()
            } else {
                emptyList()
            }
        return (workflowFiles + actionFiles).sortedBy { it.relativeTo(repoRoot).path }
    }

    private fun usesRefs(): List<UsesRef> =
        githubFiles().flatMap { file ->
            val relative = file.relativeTo(repoRoot).path
            file.readLines().mapIndexedNotNull { index, line ->
                val match = USES.find(line) ?: return@mapIndexedNotNull null
                UsesRef(relative, index + 1, match.groupValues[1].trim('"', '\''))
            }
        }

    private fun isExternal(ref: UsesRef): Boolean = !ref.value.startsWith("./") && !ref.value.startsWith("docker://")

    @Test
    fun `every external uses is pinned to a full commit SHA`() {
        val refs = usesRefs()
        assertThat(refs)
            .describedAs("at least one uses: reference must be scanned (anti-vacuous guard)")
            .isNotEmpty()

        val violations =
            refs
                .filter(::isExternal)
                .filterNot { PINNED.containsMatchIn(it.value) }
                .map { "${it.file}:${it.line} uses=${it.value} must be pinned to a full commit SHA" }

        assertThat(violations)
            .describedAs("external GitHub Actions must be pinned to a 40-hex commit SHA")
            .isEmpty()
    }

    @Test
    fun `no external ref remains on a mutable branch or tag`() {
        val mutable =
            usesRefs()
                .filter(::isExternal)
                .filter { MUTABLE.containsMatchIn(it.value.substringAfterLast('@', "")) }
                .map { "${it.file}:${it.line} uses=${it.value}" }

        assertThat(mutable)
            .describedAs("no external uses: may keep a mutable @main or @v<N> ref")
            .isEmpty()
    }

    companion object {
        private val USES = Regex("""^\s*(?:-\s+)?uses:\s*(\S+)""")
        private val PINNED = Regex("""@[0-9a-f]{40}$""")
        private val MUTABLE = Regex("""^(?:main|master|v\d+(?:\.\d+)*)$""")
    }
}
