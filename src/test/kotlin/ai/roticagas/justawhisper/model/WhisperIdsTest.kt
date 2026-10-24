package ai.roticagas.justawhisper.model

import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset
import java.time.ZonedDateTime
import kotlin.random.Random

class WhisperIdsTest {
    private val now = ZonedDateTime.of(2026, 10, 24, 18, 30, 0, 0, ZoneOffset.ofHours(7))

    @Test
    fun format() = assertTrue(WhisperIds.next(now).matches(Regex("w-20261024-183000-[0-9a-z]{3}")))

    @Test
    fun `retries on collision`() {
        val first = WhisperIds.next(now, Random(1))
        assertNotEquals(first, WhisperIds.next(now, Random(1)) { it == first })
    }
}
