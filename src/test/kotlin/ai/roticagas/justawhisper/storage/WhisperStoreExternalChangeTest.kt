package ai.roticagas.justawhisper.storage

import ai.roticagas.justawhisper.git.ExcludeResult
import ai.roticagas.justawhisper.model.AnchorType
import ai.roticagas.justawhisper.model.WhisperKind
import com.intellij.notification.Notification
import com.intellij.notification.Notifications
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import java.nio.file.StandardOpenOption

class WhisperStoreExternalChangeTest : BasePlatformTestCase() {
    private val POLL_MS = 100L

    private fun newWatcher(paths: WhisperPaths, store: WhisperStore, cs: CoroutineScope): ExternalChangeWatcher {
        val watcher = ExternalChangeWatcher(project, cs, paths, store, pollIntervalMs = POLL_MS)
        watcher.start()
        return watcher
    }

    private fun machineLine(id: String, what: String = "an AI note"): String =
        """{"v":1,"id":"$id","kind":"machine","anchorType":"floating","what":"$what","when":"2026-10-25T12:00:00+07:00","who":"claude-code","attachments":[]}"""

    private fun awaitUntil(timeoutMs: Long = 3000L, step: Long = 50L, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return
            Thread.sleep(step)
        }
        assertTrue("condition not met within ${timeoutMs}ms", condition())
    }

    fun testExternalAppendIsPickedUp() = runBlocking {
        val root = Files.createTempDirectory("ecw-append")
        val paths = WhisperPaths(root)
        Files.createDirectories(paths.dir)
        val repository = WhisperRepository(paths) { ExcludeResult.ADDED }
        val cs = CoroutineScope(SupervisorJob())
        val store = WhisperStore(project, cs, repository)
        store.reload()
        newWatcher(paths, store, cs)

        Files.write(paths.jsonl, (machineLine("w-ext-1") + "\n").toByteArray(), StandardOpenOption.CREATE, StandardOpenOption.APPEND)

        awaitUntil { store.whispers.value.any { it.id == "w-ext-1" } }
    }

    fun testHalfWrittenLineThenCompletedShowsOnce() = runBlocking {
        val root = Files.createTempDirectory("ecw-half-written")
        val paths = WhisperPaths(root)
        Files.createDirectories(paths.dir)
        val repository = WhisperRepository(paths) { ExcludeResult.ADDED }
        val cs = CoroutineScope(SupervisorJob())
        val store = WhisperStore(project, cs, repository)
        store.reload()
        newWatcher(paths, store, cs)

        val full = machineLine("w-ext-2")
        val half = full.substring(0, full.length / 2)
        Files.write(paths.jsonl, half.toByteArray(), StandardOpenOption.CREATE, StandardOpenOption.APPEND)
        Thread.sleep(500)
        assertTrue(store.whispers.value.none { it.id == "w-ext-2" })

        Files.write(paths.jsonl, (full.substring(half.length) + "\n").toByteArray(), StandardOpenOption.APPEND)

        awaitUntil { store.whispers.value.count { it.id == "w-ext-2" } == 1 }
        Thread.sleep(300) // make sure a second pickup doesn't duplicate it
        assertEquals(1, store.whispers.value.count { it.id == "w-ext-2" })
    }

    fun testMalformedLineSkippedSilently() = runBlocking {
        val root = Files.createTempDirectory("ecw-malformed")
        val paths = WhisperPaths(root)
        Files.createDirectories(paths.dir)
        val repository = WhisperRepository(paths) { ExcludeResult.ADDED }
        val cs = CoroutineScope(SupervisorJob())
        val store = WhisperStore(project, cs, repository)
        store.reload()
        newWatcher(paths, store, cs)

        val captured = mutableListOf<Notification>()
        project.messageBus.connect(testRootDisposable).subscribe(
            Notifications.TOPIC,
            object : Notifications {
                override fun notify(notification: Notification) {
                    captured += notification
                }
            },
        )

        Files.write(
            paths.jsonl,
            "{\"kind\":\"machine\"}\n".toByteArray(),
            StandardOpenOption.CREATE, StandardOpenOption.APPEND,
        )
        Thread.sleep(800) // give the poll+debounce several cycles to (not) react

        assertEquals(0, store.whispers.value.size)
        assertTrue("expected no notification, got: $captured", captured.isEmpty())
    }

    fun testExternalCreateOfWhisperDirAddsExcludeAndGuide() = runBlocking {
        val root = Files.createTempDirectory("ecw-external-create")
        Files.createDirectories(root.resolve(".git")) // GitExclude needs a repo to find
        val paths = WhisperPaths(root)
        // .whisper/ does NOT exist yet.
        val cs = CoroutineScope(SupervisorJob())
        val realRepository = WhisperRepository(paths) // real exclude, so we can assert on its effect
        val store = WhisperStore(project, cs, realRepository)
        newWatcher(paths, store, cs)

        Files.createDirectories(paths.dir)
        Files.write(paths.jsonl, (machineLine("w-ext-3") + "\n").toByteArray(), StandardOpenOption.CREATE, StandardOpenOption.APPEND)

        awaitUntil {
            Files.exists(root.resolve(".git/info/exclude")) && Files.exists(paths.dir.resolve("FORMAT.md"))
        }
        val excludeContent = Files.readString(root.resolve(".git/info/exclude"))
        assertTrue(excludeContent.contains("/.whisper/"))
    }

    fun testOwnWriteDoesNotTriggerReload() = runBlocking {
        val root = Files.createTempDirectory("ecw-own-write")
        val paths = WhisperPaths(root)
        Files.createDirectories(paths.dir)
        val repository = WhisperRepository(paths) { ExcludeResult.ADDED }
        val cs = CoroutineScope(SupervisorJob())
        val store = WhisperStore(project, cs, repository)
        store.reload()
        newWatcher(paths, store, cs)

        var reparses = 0
        val countingRepo = object : WhisperRepository(paths) {
            override fun load(): JsonlDocument {
                reparses++
                return super.load()
            }
        }
        val countingStore = WhisperStore(project, cs, countingRepo)
        countingStore.reload()
        reparses = 0 // ignore the baseline load above

        countingStore.add(
            ai.roticagas.justawhisper.model.Whisper(
                id = "w-own-1", kind = WhisperKind.HUMAN, anchorType = AnchorType.FLOATING,
                what = "typed note", timestamp = "2026-10-25T12:00:00+07:00", who = "roticagas",
                how = ai.roticagas.justawhisper.model.How.TYPED,
            ),
        )
        Thread.sleep(800) // give any spurious watcher-triggered reload a chance to happen

        assertEquals(0, reparses)
    }

    fun testUserDeleteDuringExternalAppendKeepsAppendedLine() = runBlocking {
        val root = Files.createTempDirectory("ecw-delete-race")
        val paths = WhisperPaths(root)
        Files.createDirectories(paths.dir)
        val repository = WhisperRepository(paths) { ExcludeResult.ADDED }
        val cs = CoroutineScope(SupervisorJob())
        val store = WhisperStore(project, cs, repository)
        store.add(
            ai.roticagas.justawhisper.model.Whisper(
                id = "w-mine", kind = WhisperKind.HUMAN, anchorType = AnchorType.FLOATING,
                what = "to be deleted", timestamp = "2026-10-25T12:00:00+07:00", who = "roticagas",
                how = ai.roticagas.justawhisper.model.How.TYPED,
            ),
        )

        // An external line is appended directly to disk; the store's in-memory copy doesn't know yet.
        Files.write(paths.jsonl, (machineLine("w-ext-4") + "\n").toByteArray(), StandardOpenOption.APPEND)

        store.delete("w-mine")

        val onDisk = repository.load().whispers.map { it.id }
        assertTrue("external line was lost: $onDisk", onDisk.contains("w-ext-4"))
        assertFalse(onDisk.contains("w-mine"))
    }
}
