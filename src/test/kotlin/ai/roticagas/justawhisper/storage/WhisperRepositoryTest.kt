package ai.roticagas.justawhisper.storage

import ai.roticagas.justawhisper.git.ExcludeResult
import ai.roticagas.justawhisper.model.AnchorType
import ai.roticagas.justawhisper.model.How
import ai.roticagas.justawhisper.model.Whisper
import ai.roticagas.justawhisper.model.WhisperKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.file.Files

class WhisperRepositoryTest {
    @Rule
    @JvmField
    val tmp = TemporaryFolder()

    private fun whisper(id: String, what: String = "note") = Whisper(
        id = id, kind = WhisperKind.HUMAN, anchorType = AnchorType.FLOATING,
        what = what, timestamp = "2026-10-24T18:30:15+07:00", who = "roticagas", how = How.TYPED,
    )

    @Test
    fun `load on fresh dir returns empty and creates nothing`() {
        val paths = WhisperPaths(tmp.newFolder("proj").toPath())
        val repo = WhisperRepository(paths) { ExcludeResult.ADDED }

        val doc = repo.load()

        assertEquals(emptyList<Whisper>(), doc.whispers)
        assertFalse(Files.exists(paths.dir))
    }

    @Test
    fun `first append creates dir, writes one line, calls exclude once`() {
        val paths = WhisperPaths(tmp.newFolder("proj").toPath())
        var excludeCalls = 0
        val repo = WhisperRepository(paths) { excludeCalls++; ExcludeResult.ADDED }
        val a = whisper("w-a")

        repo.append(a)

        assertTrue(Files.exists(paths.dir))
        val lines = Files.readAllLines(paths.jsonl)
        assertEquals(1, lines.size)
        assertEquals(WhisperJsonl.encodeLine(a), lines[0])
        assertEquals(1, excludeCalls)
    }

    @Test
    fun `second append appends without rewriting`() {
        val paths = WhisperPaths(tmp.newFolder("proj").toPath())
        val repo = WhisperRepository(paths) { ExcludeResult.ADDED }
        val a = whisper("w-a")
        val b = whisper("w-b")

        repo.append(a)
        repo.append(b)

        val lines = Files.readAllLines(paths.jsonl)
        assertEquals(2, lines.size)
        assertEquals(WhisperJsonl.encodeLine(a), lines[0])
        assertEquals(WhisperJsonl.encodeLine(b), lines[1])
    }

    @Test
    fun `rewrite preserves Raw lines in position`() {
        val paths = WhisperPaths(tmp.newFolder("proj").toPath())
        val repo = WhisperRepository(paths) { ExcludeResult.ADDED }
        val a = whisper("w-a")
        val b = whisper("w-b", what = "before")
        Files.createDirectories(paths.dir)
        Files.writeString(
            paths.jsonl,
            listOf(WhisperJsonl.encodeLine(a), "garbage", WhisperJsonl.encodeLine(b)).joinToString("\n") + "\n"
        )

        val doc = repo.load()
        val bUpdated = b.copy(what = "after")
        val newEntries = doc.entries.map { entry ->
            if (entry is JsonlEntry.Parsed && entry.whisper.id == "w-b") JsonlEntry.Parsed(bUpdated) else entry
        }
        repo.rewrite(JsonlDocument(newEntries))

        val lines = Files.readAllLines(paths.jsonl)
        assertEquals(listOf(WhisperJsonl.encodeLine(a), "garbage", WhisperJsonl.encodeLine(bUpdated)), lines)
    }

    @Test
    fun `rewrite leaves no tmp file behind`() {
        val paths = WhisperPaths(tmp.newFolder("proj").toPath())
        val repo = WhisperRepository(paths) { ExcludeResult.ADDED }
        repo.append(whisper("w-a"))

        repo.rewrite(repo.load())

        val tmpFile = paths.jsonl.resolveSibling(paths.jsonl.fileName.toString() + ".tmp")
        assertFalse(Files.exists(tmpFile))
    }

    @Test
    fun `load tolerates a line with invalid UTF-8 bytes without throwing`() {
        val paths = WhisperPaths(tmp.newFolder("proj").toPath())
        val repo = WhisperRepository(paths) { ExcludeResult.ADDED }
        val a = whisper("w-a")
        Files.createDirectories(paths.dir)
        val goodLine = WhisperJsonl.encodeLine(a).toByteArray(Charsets.UTF_8)
        // A truncated 3-byte UTF-8 sequence, as a crash mid-append of Thai text would leave behind.
        val truncatedTail = byteArrayOf(0x7B, 0x22, 0x69, 0x64, 0x22, 0x3A, 0xE0.toByte(), 0xB8.toByte())
        Files.write(paths.jsonl, goodLine + "\n".toByteArray() + truncatedTail)

        val doc = repo.load()

        assertEquals(listOf(a), doc.whispers)
    }

    @Test
    fun `append adds a newline before the new record when the file is missing a trailing newline`() {
        val paths = WhisperPaths(tmp.newFolder("proj").toPath())
        val repo = WhisperRepository(paths) { ExcludeResult.ADDED }
        Files.createDirectories(paths.dir)
        Files.writeString(paths.jsonl, "{\"not\":\"terminated\"")
        val a = whisper("w-a")

        repo.append(a)

        val lines = Files.readAllLines(paths.jsonl)
        assertEquals(2, lines.size)
        assertEquals("{\"not\":\"terminated\"", lines[0])
        assertEquals(WhisperJsonl.encodeLine(a), lines[1])
    }
}
