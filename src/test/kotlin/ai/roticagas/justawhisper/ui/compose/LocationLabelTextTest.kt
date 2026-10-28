package ai.roticagas.justawhisper.ui.compose

import ai.roticagas.justawhisper.anchor.AnchorStatus
import ai.roticagas.justawhisper.anchor.ResolvedAnchor
import ai.roticagas.justawhisper.model.AnchorType
import ai.roticagas.justawhisper.model.Where
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * [LocationLabel] itself is a Jewel/Compose composable and this codebase has no Compose UI test
 * infrastructure (no compose-ui-test dependency, no ComposeTestRule usage anywhere) — so, matching
 * the existing convention of extracting pure formatting/decision logic into directly-testable
 * internal functions (see WhisperPopupKeyRouting.kt / WhisperPopupKeyRoutingTest.kt), the
 * string-building logic LocationLabel renders is covered here instead of through the composable.
 */
class LocationLabelTextTest {
    private fun point(originalLine: Int) = Where(
        filePath = "src/main/kotlin/Foo.kt",
        originalLine = originalLine,
        lineContentSnapshot = "snapshot",
    )

    private fun block(originalLine: Int, endLine: Int) = Where(
        filePath = "src/main/kotlin/Foo.kt",
        originalLine = originalLine,
        lineContentSnapshot = "snapshot",
        endLine = endLine,
    )

    // --- POINT: byte-identical to the pre-existing behavior ---

    @Test
    fun `point unchanged, no anchor falls back to original line`() {
        assertEquals("📍 Foo.kt:10", unchangedLocationText("Foo.kt", AnchorType.POINT, point(10), null))
    }

    @Test
    fun `point unchanged with anchor uses anchor line`() {
        val anchor = ResolvedAnchor(12, AnchorStatus.UNCHANGED)
        assertEquals("📍 Foo.kt:12", unchangedLocationText("Foo.kt", AnchorType.POINT, point(10), anchor))
    }

    @Test
    fun `point shifted shows an arrow from original to new line`() {
        val anchor = ResolvedAnchor(15, AnchorStatus.SHIFTED)
        assertEquals("📍 Foo.kt:10→15", shiftedLocationText("Foo.kt", AnchorType.POINT, point(10), anchor))
    }

    @Test
    fun `point deleted span is just the original line`() {
        assertEquals("10", deletedLocationSpan(AnchorType.POINT, point(10)))
    }

    // --- BLOCK: range display ---

    @Test
    fun `block unchanged, no anchor falls back to the original range`() {
        assertEquals("📍 Foo.kt:10-15", unchangedLocationText("Foo.kt", AnchorType.BLOCK, block(10, 15), null))
    }

    @Test
    fun `block unchanged with anchor uses the anchor's range`() {
        val anchor = ResolvedAnchor(12, AnchorStatus.UNCHANGED, endLine = 17)
        assertEquals("📍 Foo.kt:12-17", unchangedLocationText("Foo.kt", AnchorType.BLOCK, block(10, 15), anchor))
    }

    @Test
    fun `block unchanged with anchor missing endLine falls back to where's endLine`() {
        val anchor = ResolvedAnchor(12, AnchorStatus.UNCHANGED, endLine = null)
        assertEquals("📍 Foo.kt:12-15", unchangedLocationText("Foo.kt", AnchorType.BLOCK, block(10, 15), anchor))
    }

    @Test
    fun `block shifted shows an arrow from the original range to the new range`() {
        val anchor = ResolvedAnchor(20, AnchorStatus.SHIFTED, endLine = 25)
        assertEquals("📍 Foo.kt:10-15→20-25", shiftedLocationText("Foo.kt", AnchorType.BLOCK, block(10, 15), anchor))
    }

    @Test
    fun `block deleted span covers the whole original range`() {
        assertEquals("10-15", deletedLocationSpan(AnchorType.BLOCK, block(10, 15)))
    }

    // --- Range-vs-line is keyed on anchorType, not on where.endLine being set ---

    @Test
    fun `a POINT whose where carries a stray endLine still renders as a single line`() {
        val stray = block(10, 15) // e.g. an externally-written POINT record with an endLine
        assertEquals("📍 Foo.kt:10", unchangedLocationText("Foo.kt", AnchorType.POINT, stray, null))
        assertEquals(
            "📍 Foo.kt:10→12",
            shiftedLocationText("Foo.kt", AnchorType.POINT, stray, ResolvedAnchor(12, AnchorStatus.SHIFTED)),
        )
        assertEquals("10", deletedLocationSpan(AnchorType.POINT, stray))
    }
}
