package ai.roticagas.justawhisper.git

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class GitExcludeTest {
    @Rule
    @JvmField
    val tmp = TemporaryFolder()

    @Test
    fun `plain repo gets entry, second call is idempotent`() {
        val repo = tmp.newFolder("r"); File(repo, ".git").mkdirs()
        assertEquals(ExcludeResult.ADDED, GitExclude.ensureExcluded(repo.toPath()))
        assertEquals(ExcludeResult.ALREADY_PRESENT, GitExclude.ensureExcluded(repo.toPath()))
        assertEquals("/.whisper/\n", File(repo, ".git/info/exclude").readText())
    }

    @Test
    fun `appends after existing content lacking trailing newline`() {
        val repo = tmp.newFolder("r"); File(repo, ".git/info").mkdirs(); File(repo, ".git/info/exclude").writeText("*.log")
        GitExclude.ensureExcluded(repo.toPath())
        assertEquals("*.log\n/.whisper/\n", File(repo, ".git/info/exclude").readText())
    }

    @Test
    fun `linked worktree writes to common dir`() {
        val main = tmp.newFolder("main"); File(main, ".git/worktrees/wt").mkdirs()
        File(main, ".git/worktrees/wt/commondir").writeText("../..\n")
        val wt = tmp.newFolder("wt"); File(wt, ".git").writeText("gitdir: ${main.absolutePath}/.git/worktrees/wt\n")
        assertEquals(ExcludeResult.ADDED, GitExclude.ensureExcluded(wt.toPath()))
        assertEquals("/.whisper/\n", File(main, ".git/info/exclude").readText())
    }

    @Test
    fun `submodule with relative gitdir`() {
        val sup = tmp.newFolder("sup"); File(sup, ".git/modules/lib").mkdirs()
        val lib = File(sup, "lib").apply { mkdirs() }; File(lib, ".git").writeText("gitdir: ../.git/modules/lib\n")
        GitExclude.ensureExcluded(lib.toPath())
        assertEquals("/.whisper/\n", File(sup, ".git/modules/lib/info/exclude").readText())
    }

    @Test
    fun `project nested in repo uses relative entry`() {
        val repo = tmp.newFolder("r"); File(repo, ".git").mkdirs(); val app = File(repo, "services/app").apply { mkdirs() }
        GitExclude.ensureExcluded(app.toPath())
        assertEquals("/services/app/.whisper/\n", File(repo, ".git/info/exclude").readText())
    }

    @Test
    fun `no repo is a silent no-op`() =
        assertEquals(ExcludeResult.NO_REPO, GitExclude.ensureExcluded(tmp.newFolder("plain").toPath()))

    @Test
    fun `git file without a gitdir prefix is treated as no repo`() {
        val dir = tmp.newFolder("weird"); File(dir, ".git").writeText("not-a-gitdir-line\n")
        assertEquals(ExcludeResult.NO_REPO, GitExclude.ensureExcluded(dir.toPath()))
    }

    @Test
    fun `git file pointing at a missing gitdir is treated as no repo`() {
        val dir = tmp.newFolder("weird2"); File(dir, ".git").writeText("gitdir: /no/such/path\n")
        assertEquals(ExcludeResult.NO_REPO, GitExclude.ensureExcluded(dir.toPath()))
    }
}
