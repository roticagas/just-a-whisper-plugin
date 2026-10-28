package ai.roticagas.justawhisper.editor

import ai.roticagas.justawhisper.anchor.AnchorStatus
import ai.roticagas.justawhisper.anchor.ResolvedAnchor
import ai.roticagas.justawhisper.git.ExcludeResult
import ai.roticagas.justawhisper.model.AnchorType
import ai.roticagas.justawhisper.model.How
import ai.roticagas.justawhisper.model.Whisper
import ai.roticagas.justawhisper.model.WhisperKind
import ai.roticagas.justawhisper.model.Where
import ai.roticagas.justawhisper.storage.WhisperPaths
import ai.roticagas.justawhisper.storage.WhisperRepository
import ai.roticagas.justawhisper.storage.WhisperStore
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import java.nio.file.Files

class WhisperInlayManagerTest : BasePlatformTestCase() {

    private fun newStore(): WhisperStore {
        val root = Files.createTempDirectory("whisper-inlay-test")
        val paths = WhisperPaths(root)
        val repository = WhisperRepository(paths) { ExcludeResult.ADDED }
        return WhisperStore(project, CoroutineScope(SupervisorJob()), repository)
    }

    private fun pointWhisper(id: String, line: Int, what: String = "note") = Whisper(
        id = id, kind = WhisperKind.HUMAN, anchorType = AnchorType.POINT,
        what = what, timestamp = "2026-10-25T00:00:00Z", who = "roticagas", how = How.TYPED,
        where = Where(filePath = "A.kt", originalLine = line, lineContentSnapshot = "line$line"),
    )

    private fun floatingWhisper(id: String, what: String = "floating note") = Whisper(
        id = id, kind = WhisperKind.HUMAN, anchorType = AnchorType.FLOATING,
        what = what, timestamp = "2026-10-25T00:00:00Z", who = "roticagas", how = How.TYPED,
    )

    private fun machineWhisper(id: String, line: Int, what: String = "machine note") = Whisper(
        id = id, kind = WhisperKind.MACHINE, anchorType = AnchorType.POINT,
        what = what, timestamp = "2026-10-25T00:00:00Z", who = "claude-code",
        where = Where(filePath = "A.kt", originalLine = line, lineContentSnapshot = "line$line"),
    )

    private fun systemWhisper(id: String, line: Int, what: String = "system note") = Whisper(
        id = id, kind = WhisperKind.SYSTEM, anchorType = AnchorType.POINT,
        what = what, timestamp = "2026-10-25T00:00:00Z", who = "roticagas", how = How.FIND_USAGES,
        where = Where(filePath = "A.kt", originalLine = line, lineContentSnapshot = "line$line"),
    )

    private fun manager(store: WhisperStore, anchors: Map<String, ResolvedAnchor>): WhisperInlayManager {
        val cs = CoroutineScope(SupervisorJob())
        return WhisperInlayManager(project, cs, store, MutableStateFlow(anchors))
    }

    private fun blockWhisper(id: String, startLine: Int, endLine: Int, what: String = "note") = Whisper(
        id = id, kind = WhisperKind.HUMAN, anchorType = AnchorType.BLOCK,
        what = what, timestamp = "2026-10-25T00:00:00Z", who = "roticagas", how = How.TYPED,
        where = Where(
            filePath = "A.kt", originalLine = startLine, endLine = endLine,
            lineContentSnapshot = "line$startLine", endLineContentSnapshot = "line$endLine",
        ),
    )

    private fun ourInlays(editor: com.intellij.openapi.editor.Editor) =
        editor.inlayModel.getAfterLineEndElementsInRange(0, editor.document.textLength)
            .filter { it.getUserData(WhisperInlayManager.WHISPER_INLAY_KEY) == true }

    private fun ourBlockInlays(editor: com.intellij.openapi.editor.Editor) =
        editor.inlayModel.getBlockElementsInRange(0, editor.document.textLength)
            .filter { it.getUserData(WhisperInlayManager.WHISPER_INLAY_KEY) == true }

    private fun ourGutterIcons(editor: com.intellij.openapi.editor.Editor): List<com.intellij.openapi.editor.markup.RangeHighlighter> =
        editor.markupModel.allHighlighters.filter { it.gutterIconRenderer != null }

    fun testPointWhisperShowsInlayAtLine() = runBlocking {
        myFixture.configureByText("A.kt", "line1\nline2\nline3\n")
        val store = newStore()
        store.add(pointWhisper("w-1", line = 2))

        manager(store, mapOf("w-1" to ResolvedAnchor(2, AnchorStatus.UNCHANGED))).refresh(myFixture.editor)

        val inlays = ourInlays(myFixture.editor)
        assertEquals(1, inlays.size)
        assertEquals(myFixture.editor.document.getLineEndOffset(1), inlays.single().offset)
    }

    fun testFloatingAndSystemNoInlay() = runBlocking {
        myFixture.configureByText("A.kt", "line1\nline2\nline3\n")
        val store = newStore()
        store.add(floatingWhisper("w-1"))
        store.add(systemWhisper("w-2", line = 2))

        manager(store, mapOf("w-2" to ResolvedAnchor(2, AnchorStatus.UNCHANGED))).refresh(myFixture.editor)

        assertEquals(0, ourInlays(myFixture.editor).size)
    }

    fun testMarkdownStrippedInGhostText() = runBlocking {
        myFixture.configureByText("A.kt", "line1\nline2\nline3\n")
        val store = newStore()
        store.add(pointWhisper("w-1", line = 2, what = "**ms** vs `s`"))

        manager(store, mapOf("w-1" to ResolvedAnchor(2, AnchorStatus.UNCHANGED))).refresh(myFixture.editor)

        val renderer = ourInlays(myFixture.editor).single().renderer as WhisperGhostRenderer
        assertEquals("🍃 ms vs s", renderer.text)
    }

    fun testMachinePointWhisperShowsRobotPrefix() = runBlocking {
        myFixture.configureByText("A.kt", "line1\nline2\nline3\n")
        val store = newStore()
        store.add(machineWhisper("w-1", line = 2))

        manager(store, mapOf("w-1" to ResolvedAnchor(2, AnchorStatus.UNCHANGED))).refresh(myFixture.editor)

        val renderer = ourInlays(myFixture.editor).single().renderer as WhisperGhostRenderer
        assertTrue(renderer.text.startsWith("🤖 "))
    }

    fun testDeletedAnchorNoInlay() = runBlocking {
        myFixture.configureByText("A.kt", "line1\nline2\nline3\n")
        val store = newStore()
        store.add(pointWhisper("w-1", line = 2))

        manager(store, mapOf("w-1" to ResolvedAnchor(null, AnchorStatus.DELETED))).refresh(myFixture.editor)

        assertEquals(0, ourInlays(myFixture.editor).size)
    }

    fun testRefreshFromBackgroundThreadMarshalsToEdtWithoutThrowing() {
        myFixture.configureByText("A.kt", "line1\nline2\nline3\n")
        val store = newStore()
        runBlocking { store.add(pointWhisper("w-1", line = 2)) }
        val mgr = manager(store, mapOf("w-1" to ResolvedAnchor(2, AnchorStatus.UNCHANGED)))

        // The test method itself runs on the EDT, so a coroutine-based off-EDT call here would
        // nest a blocking wait inside the very thread refresh()'s invokeAndWait needs pumped —
        // deadlock, not a reproduction. A real background thread plus manually pumping the IDE
        // event queue (the standard platform-test pattern for this) avoids that nesting.
        val thread = Thread { mgr.refresh(myFixture.editor) }
        thread.start()
        while (thread.isAlive) {
            PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue()
        }

        assertEquals(1, ourInlays(myFixture.editor).size)
    }

    fun testDeleteRemovesInlay() = runBlocking {
        myFixture.configureByText("A.kt", "line1\nline2\nline3\n")
        val store = newStore()
        store.add(pointWhisper("w-1", line = 2))
        val mgr = manager(store, mapOf("w-1" to ResolvedAnchor(2, AnchorStatus.UNCHANGED)))
        mgr.refresh(myFixture.editor)
        assertEquals(1, ourInlays(myFixture.editor).size)

        store.delete("w-1")
        mgr.refresh(myFixture.editor)

        assertEquals(0, ourInlays(myFixture.editor).size)
    }

    fun testBlockWhisperShowsInlayAboveFirstLine() = runBlocking {
        myFixture.configureByText("A.kt", "line1\nline2\nline3\nline4\n")
        val store = newStore()
        store.add(blockWhisper("w-1", startLine = 2, endLine = 3))

        manager(store, mapOf("w-1" to ResolvedAnchor(2, AnchorStatus.UNCHANGED, endLine = 3))).refresh(myFixture.editor)

        val inlays = ourBlockInlays(myFixture.editor)
        assertEquals(1, inlays.size)
        assertEquals(myFixture.editor.document.getLineStartOffset(1), inlays.single().offset)
    }

    fun testDeletedBlockWhisperShowsNoInlay() = runBlocking {
        myFixture.configureByText("A.kt", "line1\nline2\nline3\n")
        val store = newStore()
        store.add(blockWhisper("w-1", startLine = 2, endLine = 3))

        manager(store, mapOf("w-1" to ResolvedAnchor(null, AnchorStatus.DELETED, endLine = null))).refresh(myFixture.editor)

        assertEquals(0, ourBlockInlays(myFixture.editor).size)
        assertEquals(0, ourInlays(myFixture.editor).size) // no stray after-line-end inlay either
    }

    fun testRepeatedRefreshDoesNotDuplicateBlockInlay() = runBlocking {
        myFixture.configureByText("A.kt", "line1\nline2\nline3\nline4\n")
        val store = newStore()
        store.add(blockWhisper("w-1", startLine = 2, endLine = 3))
        val mgr = manager(store, mapOf("w-1" to ResolvedAnchor(2, AnchorStatus.UNCHANGED, endLine = 3)))
        mgr.refresh(myFixture.editor)
        assertEquals(1, ourBlockInlays(myFixture.editor).size)

        mgr.refresh(myFixture.editor)

        assertEquals(1, ourBlockInlays(myFixture.editor).size)
    }

    fun testPointWhisperGetsGutterIcon() = runBlocking {
        myFixture.configureByText("A.kt", "line1\nline2\nline3\n")
        val store = newStore()
        store.add(pointWhisper("w-1", line = 2))

        manager(store, mapOf("w-1" to ResolvedAnchor(2, AnchorStatus.UNCHANGED))).refresh(myFixture.editor)

        val icons = ourGutterIcons(myFixture.editor)
        assertEquals(1, icons.size)
        assertEquals(1, icons.single().document.getLineNumber(icons.single().startOffset)) // line2 is index 1
    }

    fun testBlockWhisperGetsGutterIconOnFirstLine() = runBlocking {
        myFixture.configureByText("A.kt", "line1\nline2\nline3\nline4\n")
        val store = newStore()
        store.add(blockWhisper("w-1", startLine = 2, endLine = 3))

        manager(store, mapOf("w-1" to ResolvedAnchor(2, AnchorStatus.UNCHANGED, endLine = 3))).refresh(myFixture.editor)

        val icons = ourGutterIcons(myFixture.editor)
        assertEquals(1, icons.size)
        assertEquals(1, icons.single().document.getLineNumber(icons.single().startOffset))
    }

    fun testRepeatedRefreshDoesNotDuplicateGutterIcon() = runBlocking {
        myFixture.configureByText("A.kt", "line1\nline2\nline3\nline4\n")
        val store = newStore()
        store.add(pointWhisper("w-1", line = 1))
        store.add(blockWhisper("w-2", startLine = 2, endLine = 3))
        val mgr = manager(
            store,
            mapOf(
                "w-1" to ResolvedAnchor(1, AnchorStatus.UNCHANGED),
                "w-2" to ResolvedAnchor(2, AnchorStatus.UNCHANGED, endLine = 3),
            ),
        )
        mgr.refresh(myFixture.editor)
        assertEquals(2, ourGutterIcons(myFixture.editor).size)

        mgr.refresh(myFixture.editor)

        assertEquals(2, ourGutterIcons(myFixture.editor).size)
    }

    fun testGutterTooltipEscapesHtml() = runBlocking {
        myFixture.configureByText("A.kt", "line1\nline2\nline3\n")
        val store = newStore()
        store.add(pointWhisper("w-1", line = 2, what = "<b>bold</b> <img src=x onerror=alert(1)>"))

        manager(store, mapOf("w-1" to ResolvedAnchor(2, AnchorStatus.UNCHANGED))).refresh(myFixture.editor)

        val tooltip = ourGutterIcons(myFixture.editor).single().gutterIconRenderer!!.tooltipText!!
        assertFalse(tooltip, tooltip.contains("<"))
        assertFalse(tooltip, tooltip.contains(">"))
        assertTrue(tooltip, tooltip.contains("&lt;b&gt;bold&lt;/b&gt;"))
        assertTrue(tooltip, tooltip.contains("&lt;img src=x onerror=alert(1)&gt;"))
    }
}
