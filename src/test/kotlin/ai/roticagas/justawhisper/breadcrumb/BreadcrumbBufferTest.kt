package ai.roticagas.justawhisper.breadcrumb

import ai.roticagas.justawhisper.model.How
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

private class MutableClock(private var now: Instant) : Clock() {
    override fun getZone(): ZoneId = ZoneOffset.UTC
    override fun withZone(zone: ZoneId?): Clock = this
    override fun instant(): Instant = now
    fun advance(duration: Duration) {
        now = now.plus(duration)
    }
}

class BreadcrumbBufferTest {
    private val base: Instant = Instant.parse("2026-10-24T18:00:00Z")

    @Test
    fun `caret moves within 500ms coalesce`() {
        val clock = MutableClock(base)
        val buffer = BreadcrumbBuffer(clock)

        buffer.record(Breadcrumb.CaretMoved(clock.instant(), "a.kt", 5))
        clock.advance(Duration.ofMillis(200))
        buffer.record(Breadcrumb.CaretMoved(clock.instant(), "a.kt", 7))

        val events = buffer.recent(Duration.ofHours(1))
        assertEquals(1, events.size)
        assertEquals(7, (events.single() as Breadcrumb.CaretMoved).line1)
    }

    @Test
    fun `caret moves 600ms apart are both kept`() {
        val clock = MutableClock(base)
        val buffer = BreadcrumbBuffer(clock)

        buffer.record(Breadcrumb.CaretMoved(clock.instant(), "a.kt", 5))
        clock.advance(Duration.ofMillis(600))
        buffer.record(Breadcrumb.CaretMoved(clock.instant(), "a.kt", 7))

        assertEquals(2, buffer.recent(Duration.ofHours(1)).size)
    }

    @Test
    fun `same line repeated ignored`() {
        val clock = MutableClock(base)
        val buffer = BreadcrumbBuffer(clock)

        buffer.record(Breadcrumb.CaretMoved(clock.instant(), "a.kt", 5))
        clock.advance(Duration.ofSeconds(5))
        buffer.record(Breadcrumb.CaretMoved(clock.instant(), "a.kt", 5))

        assertEquals(1, buffer.recent(Duration.ofHours(1)).size)
    }

    @Test
    fun `cap at 500 events drops oldest`() {
        val clock = MutableClock(base)
        val buffer = BreadcrumbBuffer(clock)

        repeat(501) { i ->
            buffer.record(Breadcrumb.FindPerformed(clock.instant(), How.FIND_TEXT, "q$i", null, null))
            clock.advance(Duration.ofSeconds(1))
        }

        val all = buffer.recent(Duration.ofHours(1)).filterIsInstance<Breadcrumb.FindPerformed>()
        assertEquals(500, all.size)
        assertTrue(all.none { it.query == "q0" })
        assertTrue(all.any { it.query == "q500" })
    }

    @Test
    fun `events older than 30min pruned`() {
        val clock = MutableClock(base)
        val buffer = BreadcrumbBuffer(clock)

        buffer.record(Breadcrumb.FindPerformed(clock.instant(), How.FIND_TEXT, "old", null, null))
        clock.advance(Duration.ofMinutes(31))
        buffer.record(Breadcrumb.FindPerformed(clock.instant(), How.FIND_TEXT, "new", null, null))

        val all = buffer.recent(Duration.ofHours(1)).filterIsInstance<Breadcrumb.FindPerformed>()
        assertEquals(listOf("new"), all.map { it.query })
    }

    @Test
    fun `recent(5 minutes) filters by age`() {
        val clock = MutableClock(base)
        val buffer = BreadcrumbBuffer(clock)

        buffer.record(Breadcrumb.FindPerformed(clock.instant(), How.FIND_TEXT, "old", null, null))
        clock.advance(Duration.ofMinutes(10))
        buffer.record(Breadcrumb.FindPerformed(clock.instant(), How.FIND_TEXT, "new", null, null))

        val recentOnly = buffer.recent(Duration.ofMinutes(5)).filterIsInstance<Breadcrumb.FindPerformed>()
        assertEquals(listOf("new"), recentOnly.map { it.query })
    }
}
