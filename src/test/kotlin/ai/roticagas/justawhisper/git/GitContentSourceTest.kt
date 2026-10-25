package ai.roticagas.justawhisper.git

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GitContentSourceTest {
    @Test
    fun `plain hex SHAs are safe`() {
        assertTrue(isSafeRevision("a1b2c3d"))
        assertTrue(isSafeRevision("0123456789abcdef0123456789abcdef01234567"))
    }

    @Test
    fun `option-like or path-like strings are never safe`() {
        // Phase 5 review C1: an externally-written baseCommit shaped like a git option can make
        // `git diff`/`git show` do something other than read two revisions.
        assertFalse(isSafeRevision("--output=/tmp/pwned"))
        assertFalse(isSafeRevision("-M"))
        assertFalse(isSafeRevision("main"))
        assertFalse(isSafeRevision("HEAD"))
        assertFalse(isSafeRevision(""))
        assertFalse(isSafeRevision("abc"))
        assertFalse(isSafeRevision("a1b2c3d\n--output=x"))
        assertFalse(isSafeRevision("../../etc/passwd"))
    }
}
