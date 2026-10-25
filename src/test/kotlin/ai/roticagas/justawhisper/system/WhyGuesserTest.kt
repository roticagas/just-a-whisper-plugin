package ai.roticagas.justawhisper.system

import ai.roticagas.justawhisper.breadcrumb.Breadcrumb
import ai.roticagas.justawhisper.model.AnchorType
import ai.roticagas.justawhisper.model.How
import ai.roticagas.justawhisper.model.Whisper
import ai.roticagas.justawhisper.model.WhisperKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

class WhyGuesserTest {
    private val now: Instant = Instant.parse("2026-10-24T11:40:00Z")

    @Test
    fun `human after recent find usages`() {
        val find = Breadcrumb.FindPerformed(now.minusSeconds(120), How.FIND_USAGES, "docNo", null, null)
        assertEquals("Following Find Usages: `docNo`", WhyGuesser.forHuman(listOf(find), null, now))
    }

    @Test
    fun `find older than 5 min ignored`() {
        val find = Breadcrumb.FindPerformed(now.minusSeconds(360), How.FIND_USAGES, "docNo", null, null)
        assertNull(WhyGuesser.forHuman(listOf(find), null, now))
    }

    @Test
    fun `human point arrived from other file`() {
        val switch = Breadcrumb.FileSwitched(now.minusSeconds(60), "src/Other.kt", 12, "src/A.kt")
        assertEquals("Arrived from `Other.kt:12`", WhyGuesser.forHuman(listOf(switch), "src/A.kt", now))
    }

    @Test
    fun `arrived from line number is not thousands-separated`() {
        val switch = Breadcrumb.FileSwitched(now.minusSeconds(60), "src/Other.kt", 1234, "src/A.kt")
        assertEquals("Arrived from `Other.kt:1234`", WhyGuesser.forHuman(listOf(switch), "src/A.kt", now))
    }

    @Test
    fun `find wins over file switch when both present`() {
        val switch = Breadcrumb.FileSwitched(now.minusSeconds(60), "src/Other.kt", 12, "src/A.kt")
        val find = Breadcrumb.FindPerformed(now.minusSeconds(30), How.FIND_TEXT, "TokenService", null, null)
        assertEquals(
            "Following Find Text: `TokenService`",
            WhyGuesser.forHuman(listOf(switch, find), "src/A.kt", now),
        )
    }

    @Test
    fun `floating with only file switch gives null`() {
        val switch = Breadcrumb.FileSwitched(now.minusSeconds(60), "src/Other.kt", 12, "src/A.kt")
        assertNull(WhyGuesser.forHuman(listOf(switch), null, now))
    }

    @Test
    fun `system after human within 30 min`() {
        val find = Breadcrumb.FindPerformed(now, How.FIND_USAGES, "docNo", null, null)
        val human = Whisper(
            id = "w-20261024-183000-a7k", kind = WhisperKind.HUMAN, anchorType = AnchorType.FLOATING,
            what = "note", timestamp = now.minusSeconds(600).toString(), who = "roticagas", how = How.TYPED,
        )
        assertEquals(
            "Tracing `docNo` after w-20261024-183000-a7k",
            WhyGuesser.forSystem(find, human, null, now),
        )
    }

    @Test
    fun `system after previous find only`() {
        val find = Breadcrumb.FindPerformed(now, How.FIND_USAGES, "docNo", null, null)
        val previousFind = Breadcrumb.FindPerformed(now.minusSeconds(600), How.FIND_TEXT, "TokenService", null, null)
        assertEquals(
            "Tracing `docNo` after Find Text: `TokenService`",
            WhyGuesser.forSystem(find, null, previousFind, now),
        )
    }

    @Test
    fun `query with markdown chars is code-spanned`() {
        val find = Breadcrumb.FindPerformed(now.minusSeconds(60), How.FIND_TEXT, "a*b*", null, null)
        assertEquals("Following Find Text: `a*b*`", WhyGuesser.forHuman(listOf(find), null, now))
    }

    @Test
    fun `system with nothing gives null`() {
        val find = Breadcrumb.FindPerformed(now, How.FIND_USAGES, "docNo", null, null)
        assertNull(WhyGuesser.forSystem(find, null, null, now))
    }
}
