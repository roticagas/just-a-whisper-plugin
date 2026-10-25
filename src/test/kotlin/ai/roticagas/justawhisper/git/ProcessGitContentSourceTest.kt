package ai.roticagas.justawhisper.git

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ProcessGitContentSourceTest {
    @Rule
    @JvmField
    val tmp = TemporaryFolder()

    private val source = ProcessGitContentSource()

    private fun initRepo(): File {
        val repo = tmp.newFolder("repo")
        runGitCommand(repo, "init", "-q")
        runGitCommand(repo, "config", "user.email", "test@example.com")
        runGitCommand(repo, "config", "user.name", "Test")
        runGitCommand(repo, "config", "core.autocrlf", "false")
        return repo
    }

    private fun commitAll(repo: File, message: String): String {
        runGitCommand(repo, "add", "-A")
        runGitCommand(repo, "commit", "-q", "-m", message)
        val process = ProcessBuilder("git", "rev-parse", "HEAD").directory(repo).start()
        val rev = process.inputStream.readBytes().toString(Charsets.UTF_8).trim()
        process.waitFor()
        return rev
    }

    @Test
    fun `diff output parses to expected hunks`() {
        val repo = initRepo()
        File(repo, "A.kt").writeText("line1\nline2\nline3\n")
        val base = commitAll(repo, "initial")
        File(repo, "A.kt").writeText("line1\ninserted\nline2\nline3\n")
        val current = commitAll(repo, "edit")

        val diffOutput = source.diff(repo.toPath(), base, current, "A.kt", null)
        requireNotNull(diffOutput)
        val table = UnifiedDiffParser.parse(diffOutput)
        assertEquals(LineMapping.Mapped(1), table.map(1))
        assertEquals(LineMapping.Mapped(4), table.map(3))
    }

    @Test
    fun `renames maps old to new`() {
        val repo = initRepo()
        File(repo, "Old.kt").writeText("content\n")
        val base = commitAll(repo, "initial")
        runGitCommand(repo, "mv", "Old.kt", "New.kt")
        val current = commitAll(repo, "rename")

        val renames = source.renames(repo.toPath(), base, current)
        assertEquals(mapOf("Old.kt" to "New.kt"), renames)
    }

    @Test
    fun `fileAt unknown rev returns null`() {
        val repo = initRepo()
        File(repo, "A.kt").writeText("hello\n")
        commitAll(repo, "initial")

        assertNull(source.fileAt(repo.toPath(), "0123456789abcdef0123456789abcdef01234567", "A.kt"))
    }

    @Test
    fun `fileAt normalizes CRLF`() {
        val repo = initRepo()
        File(repo, "A.kt").writeBytes("line1\r\nline2\r\n".toByteArray(Charsets.UTF_8))
        val rev = commitAll(repo, "initial")

        assertEquals("line1\nline2\n", source.fileAt(repo.toPath(), rev, "A.kt"))
    }
}
