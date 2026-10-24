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

private class FakeClock(private var now: Instant) : Clock() {
    override fun getZone(): ZoneId = ZoneOffset.UTC
    override fun withZone(zone: ZoneId?): Clock = this
    override fun instant(): Instant = now
    fun advance(duration: Duration) {
        now = now.plus(duration)
    }
}

class PendingFindTrackerTest {
    private val base: Instant = Instant.parse("2026-10-24T18:00:00Z")

    @Test
    fun `navigation finalizes with query read at that moment`() {
        val clock = FakeClock(base)
        val emitted = mutableListOf<Breadcrumb.FindPerformed>()
        val tracker = PendingFindTracker(clock) { emitted.add(it) }
        var queryNow = ""
        tracker.begin(How.FIND_TEXT, "a.kt", 3) { queryNow }

        queryNow = "TokenService"
        tracker.onNavigation()

        assertEquals(1, emitted.size)
        assertEquals("TokenService", emitted.single().query)
        assertEquals(How.FIND_TEXT, emitted.single().how)
    }

    @Test
    fun `blank query dropped`() {
        val clock = FakeClock(base)
        val emitted = mutableListOf<Breadcrumb.FindPerformed>()
        val tracker = PendingFindTracker(clock) { emitted.add(it) }
        tracker.begin(How.FIND_TEXT, null, null) { "   " }

        tracker.onNavigation()

        assertTrue(emitted.isEmpty())
    }

    @Test
    fun `tick before 60s does nothing, after 60s finalizes`() {
        val clock = FakeClock(base)
        val emitted = mutableListOf<Breadcrumb.FindPerformed>()
        val tracker = PendingFindTracker(clock) { emitted.add(it) }
        tracker.begin(How.FIND_TEXT, null, null) { "ttl" }

        clock.advance(Duration.ofSeconds(59))
        tracker.tick()
        assertTrue(emitted.isEmpty())

        clock.advance(Duration.ofSeconds(1))
        tracker.tick()
        assertEquals(1, emitted.size)
        assertEquals("ttl", emitted.single().query)
    }

    @Test
    fun `second begin finalizes first`() {
        val clock = FakeClock(base)
        val emitted = mutableListOf<Breadcrumb.FindPerformed>()
        val tracker = PendingFindTracker(clock) { emitted.add(it) }
        tracker.begin(How.FIND_USAGES, "a.kt", 1) { "first" }
        tracker.begin(How.FIND_TEXT, "b.kt", 2) { "second" }

        assertEquals(1, emitted.size)
        assertEquals("first", emitted.single().query)
        assertEquals(How.FIND_USAGES, emitted.single().how)

        tracker.onNavigation()

        assertEquals(2, emitted.size)
        assertEquals("second", emitted[1].query)
    }

    @Test
    fun `query truncated to 120 chars`() {
        val clock = FakeClock(base)
        val emitted = mutableListOf<Breadcrumb.FindPerformed>()
        val tracker = PendingFindTracker(clock) { emitted.add(it) }
        val longQuery = "x".repeat(200)
        tracker.begin(How.FIND_TEXT, null, null) { longQuery }

        tracker.onNavigation()

        assertEquals(120, emitted.single().query.length)
    }
}
