package ai.roticagas.justawhisper.storage

import ai.roticagas.justawhisper.git.ExcludeResult
import ai.roticagas.justawhisper.model.AnchorType
import ai.roticagas.justawhisper.model.How
import ai.roticagas.justawhisper.model.Whisper
import ai.roticagas.justawhisper.model.WhisperKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.file.Files

class PendingTailTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private fun whisper(id: String, what: String = "note") = Whisper(
        id = id, kind = WhisperKind.HUMAN, anchorType = AnchorType.FLOATING,
        what = what, timestamp = "2026-10-24T18:30:15+07:00", who = "roticagas", how = How.TYPED,
    )

    @Test
    fun `unterminated invalid tail is pending, not Raw, not shown`() {
        val valid = WhisperJsonl.encodeLine(whisper("w-1"))
        val partial = "{\"id\":\"w-1\",\"ki"
        val text = "$valid\n$partial"

        val doc = WhisperJsonl.decode(text)

        assertEquals(1, doc.whispers.size)
        assertEquals(partial, doc.pendingTail)
        assertEquals(text, WhisperJsonl.encode(doc))
    }

    @Test
    fun `unterminated valid last line is parsed`() {
        val valid = WhisperJsonl.encodeLine(whisper("w-1"))

        val doc = WhisperJsonl.decode(valid) // no trailing \n

        assertEquals(1, doc.whispers.size)
        assertEquals(whisper("w-1"), doc.whispers.single())
        assertNull(doc.pendingTail)
    }

    @Test
    fun `rewrite waits and picks up the completed line`() {
        val paths = WhisperPaths(tmp.newFolder("proj").toPath())
        Files.createDirectories(paths.dir)
        val valid = WhisperJsonl.encodeLine(whisper("w-1"))
        val partial = "{\"id\":\"w-2\",\"ki"
        Files.writeString(paths.jsonl, "$valid\n$partial")

        var sleepCalls = 0
        val sleeper: (Long) -> Unit = { sleepCalls++
            if (sleepCalls == 2) {
                val completedLine = WhisperJsonl.encodeLine(whisper("w-2"))
                Files.writeString(paths.jsonl, "$valid\n$completedLine\n")
            }
        }
        val repo = WhisperRepository(paths, sleep = sleeper, exclude = { ExcludeResult.ADDED })

        val result = repo.rewrite { it }

        assertEquals(2, result.whispers.size)
        assertNull(result.pendingTail)
    }

    @Test
    fun `rewrite after 10 retries keeps tail as Raw line`() {
        val paths = WhisperPaths(tmp.newFolder("proj").toPath())
        Files.createDirectories(paths.dir)
        val valid = WhisperJsonl.encodeLine(whisper("w-1"))
        val partial = "{\"id\":\"w-2\",\"ki"
        Files.writeString(paths.jsonl, "$valid\n$partial")

        var sleepCalls = 0
        val repo = WhisperRepository(paths, sleep = { sleepCalls++ }, exclude = { ExcludeResult.ADDED })

        val result = repo.rewrite { it }

        assertEquals(10, sleepCalls)
        assertEquals(1, result.whispers.size)
        assertNull(result.pendingTail)
        assertEquals(JsonlEntry.Raw(partial), result.entries.last())
        // Written back to disk with the tail preserved as a Raw line, newline-terminated.
        val onDisk = Files.readString(paths.jsonl)
        assertEquals("$valid\n$partial\n", onDisk)
    }
}
