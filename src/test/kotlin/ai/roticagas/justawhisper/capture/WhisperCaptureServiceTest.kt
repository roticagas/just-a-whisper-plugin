package ai.roticagas.justawhisper.capture

import ai.roticagas.justawhisper.anchor.FakeGitContentSource
import ai.roticagas.justawhisper.anchor.LiveAnchorRegistry
import ai.roticagas.justawhisper.anchor.LiveBlock
import ai.roticagas.justawhisper.anchor.LiveLine
import ai.roticagas.justawhisper.breadcrumb.Breadcrumb
import ai.roticagas.justawhisper.breadcrumb.BreadcrumbLog
import ai.roticagas.justawhisper.git.ExcludeResult
import ai.roticagas.justawhisper.model.How
import ai.roticagas.justawhisper.model.Where
import ai.roticagas.justawhisper.model.Whisper
import ai.roticagas.justawhisper.model.WhisperKind
import ai.roticagas.justawhisper.storage.AttachmentStore
import ai.roticagas.justawhisper.storage.WhisperPaths
import ai.roticagas.justawhisper.storage.WhisperRepository
import ai.roticagas.justawhisper.storage.WhisperStore
import com.intellij.openapi.components.service
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertThrows
import java.awt.image.BufferedImage
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant

class WhisperCaptureServiceTest : BasePlatformTestCase() {

    private fun newStoreAndPaths(): Pair<WhisperStore, WhisperPaths> {
        val root = Files.createTempDirectory("whisper-capture-test")
        val paths = WhisperPaths(root)
        val repository = WhisperRepository(paths) { ExcludeResult.ADDED }
        val store = WhisperStore(project, CoroutineScope(SupervisorJob()), repository)
        return store to paths
    }

    private fun service(store: WhisperStore, paths: WhisperPaths? = null): WhisperCaptureService {
        val cs = CoroutineScope(SupervisorJob())
        val attachmentStore = paths?.let { AttachmentStore(it) }
        return WhisperCaptureService(
            project, cs, store, project.service(), WhoProvider.getInstance(project), attachmentStore,
            BreadcrumbLog.getInstance(project),
        )
    }

    /** A capture service whose git is [git] and whose async work runs on [cs], so a test can wait for it. */
    private fun serviceWithGit(store: WhisperStore, cs: CoroutineScope, git: FakeGitContentSource): WhisperCaptureService =
        WhisperCaptureService(
            project, cs, store, project.service(), WhoProvider.getInstance(project), null,
            BreadcrumbLog.getInstance(project), git,
        )

    private suspend fun CoroutineScope.awaitChildren() = coroutineContext[Job]!!.children.toList().joinAll()

    /** HEAD has "a".."e"; the working copy has one uncommitted line inserted above them. */
    private fun gitWithHeadAndInsertedLine(): Pair<FakeGitContentSource, String> {
        val git = FakeGitContentSource(Path.of(project.basePath!!))
        git.setHead("head1")
        git.setContent("head1", "Base.kt", "a\nb\nc\nd\ne\n")
        return git to "inserted\na\nb\nc\nd\ne\n"
    }

    fun testBlockCaptureComputesBaseLineAndBaseEndLineFromHead() = runBlocking {
        val (git, working) = gitWithHeadAndInsertedLine()
        myFixture.configureByText("Base.kt", working)
        val where = Where(
            filePath = "Base.kt",
            originalLine = 3,
            lineContentSnapshot = "b",
            endLine = 5,
            endLineContentSnapshot = "d",
        )
        val target = CaptureTarget(where = where, document = myFixture.editor.document, line1 = 3, endLine1 = 5)
        val (store, _) = newStoreAndPaths()
        val cs = CoroutineScope(SupervisorJob())

        val whisper = serviceWithGit(store, cs, git).captureHuman(target, "block note", How.TYPED)
        cs.awaitChildren()

        val stored = store.get(whisper.id)!!.where!!
        assertEquals("head1", stored.baseCommit)
        assertEquals(2, stored.baseLine)
        assertEquals(4, stored.baseEndLine)
    }

    fun testBlockCaptureWithUnmappableEndPinsNeitherBoundary() = runBlocking {
        val git = FakeGitContentSource(Path.of(project.basePath!!))
        git.setHead("head1")
        git.setContent("head1", "Base.kt", "a\nb\nc\nd\ne\n")
        // The end line ("d") was edited and not committed, so it falls inside a changed hunk.
        myFixture.configureByText("Base.kt", "a\nb\nc\nd changed\ne\n")
        val where = Where(
            filePath = "Base.kt",
            originalLine = 2,
            lineContentSnapshot = "b",
            endLine = 4,
            endLineContentSnapshot = "d changed",
        )
        val target = CaptureTarget(where = where, document = myFixture.editor.document, line1 = 2, endLine1 = 4)
        val (store, _) = newStoreAndPaths()
        val cs = CoroutineScope(SupervisorJob())

        val whisper = serviceWithGit(store, cs, git).captureHuman(target, "block note", How.TYPED)
        cs.awaitChildren()

        val stored = store.get(whisper.id)!!.where!!
        assertNull(stored.baseCommit)
        assertNull(stored.baseLine)
        assertNull(stored.baseEndLine)
    }

    fun testPointCaptureComputesBaseLineAndLeavesBaseEndLineNull() = runBlocking {
        val (git, working) = gitWithHeadAndInsertedLine()
        myFixture.configureByText("Base.kt", working)
        val where = Where(filePath = "Base.kt", originalLine = 3, lineContentSnapshot = "b")
        val target = CaptureTarget(where = where, document = myFixture.editor.document, line1 = 3)
        val (store, _) = newStoreAndPaths()
        val cs = CoroutineScope(SupervisorJob())

        val whisper = serviceWithGit(store, cs, git).captureHuman(target, "point note", How.TYPED)
        cs.awaitChildren()

        val stored = store.get(whisper.id)!!.where!!
        assertEquals("head1", stored.baseCommit)
        assertEquals(2, stored.baseLine)
        assertNull(stored.endLine)
        assertNull(stored.baseEndLine)
    }

    fun testPointCaptureStoresHumanTypedTrimmedWhoAndLiveAnchor() = runBlocking {
        myFixture.configureByText("Token.kt", "a\nval expiry = 1<caret>\nc")
        val target = CaptureTargetResolver(myFixture.tempDirFixture.getFile("")).resolve(myFixture.editor)
        val (store, paths) = newStoreAndPaths()

        val whisper = service(store, paths).captureHuman(target, "  hello  ", How.TYPED)

        assertEquals(WhisperKind.HUMAN, whisper.kind)
        assertEquals(How.TYPED, whisper.how)
        assertEquals("hello", whisper.what)
        assertTrue(whisper.who.isNotBlank())
        assertEquals(listOf(whisper), store.whispers.value)
        assertTrue(project.service<LiveAnchorRegistry>().currentLine(whisper.id) is LiveLine.At)
    }

    fun testCaptureHumanWithBlockTargetTracksBothBoundaries() = runBlocking {
        myFixture.configureByText("Block.kt", "a\nb\nc\nd\ne\n")
        val document = myFixture.editor.document
        val where = Where(
            filePath = "Block.kt",
            originalLine = 2,
            lineContentSnapshot = "b",
            endLine = 4,
            endLineContentSnapshot = "d",
        )
        val blockTarget = CaptureTarget(where = where, document = document, line1 = 2, endLine1 = 4)
        val (store, paths) = newStoreAndPaths()

        val whisper = service(store, paths).captureHuman(blockTarget, "note text", How.VOICE)

        assertEquals(LiveBlock.At(2, 4), project.service<LiveAnchorRegistry>().currentBlock(whisper.id))
    }

    fun testBlankTextThrowsAndStoreStaysEmpty() {
        val (store, paths) = newStoreAndPaths()
        val target = CaptureTarget(where = null, document = null, line1 = null)

        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { service(store, paths).captureHuman(target, "   ", How.TYPED) }
        }
        assertEquals(emptyList<Whisper>(), store.whispers.value)
    }

    fun testCaptureWithImagePersistsAttachmentAndSetsPath() = runBlocking {
        val (store, paths) = newStoreAndPaths()
        val target = CaptureTarget(where = null, document = null, line1 = null)
        val image = PendingImage(BufferedImage(2, 2, BufferedImage.TYPE_INT_ARGB), ImageFormat.PNG)

        val whisper = service(store, paths).captureHuman(target, "with image", How.TYPED, images = listOf(image))

        assertEquals(listOf("attachments/${whisper.id}-01.png"), whisper.attachments)
        assertTrue(Files.exists(paths.resolveAttachment(whisper.attachments.single())))
    }

    fun testFailedSaveThrowsAndLeavesStoreEmpty() {
        val root = Files.createTempDirectory("whisper-capture-test-fail")
        val paths = WhisperPaths(root)
        val failingRepository = object : WhisperRepository(paths, exclude = { ExcludeResult.ADDED }) {
            override fun append(w: Whisper) = throw IOException("boom")
        }
        val store = WhisperStore(project, CoroutineScope(SupervisorJob()), failingRepository)
        val target = CaptureTarget(where = null, document = null, line1 = null)

        assertThrows(IOException::class.java) {
            runBlocking { service(store, paths).captureHuman(target, "hello", How.TYPED) }
        }
        // WhisperStore swallows the IOException itself (Phase 1's contract: notify, leave state
        // unchanged), so an empty store here is exactly what proves captureHuman noticed the
        // write never landed and threw before anchors.track / returning a "saved" whisper.
        assertEquals(emptyList<Whisper>(), store.whispers.value)
    }

    fun testCaptureHumanFillsWhyFromRecentFind() = runBlocking {
        val (store, paths) = newStoreAndPaths()
        val target = CaptureTarget(where = null, document = null, line1 = null)
        BreadcrumbLog.getInstance(project).record(
            Breadcrumb.FindPerformed(Instant.now(), How.FIND_USAGES, "docNo", null, null)
        )

        val whisper = service(store, paths).captureHuman(target, "hello", How.TYPED)

        assertEquals("Following Find Usages: `docNo`", whisper.why)
    }

    fun testCaptureSystemTracksLiveAnchorAndComputesBaseLineFromHead() = runBlocking {
        val (git, working) = gitWithHeadAndInsertedLine()
        myFixture.configureByText("Base.kt", working)
        val where = Where(filePath = "Base.kt", originalLine = 3, lineContentSnapshot = "b")
        val target = CaptureTarget(where = where, document = myFixture.editor.document, line1 = 3)
        val (store, _) = newStoreAndPaths()
        val cs = CoroutineScope(SupervisorJob())

        val whisper = serviceWithGit(store, cs, git).captureSystem("Find Text: `b`", How.FIND_TEXT, null, target, working)
        cs.awaitChildren()

        assertEquals(LiveLine.At(3), project.service<LiveAnchorRegistry>().currentLine(whisper.id))
        val updated = store.get(whisper.id)!!
        assertEquals("head1", updated.where?.baseCommit)
        assertEquals(2, updated.where?.baseLine)
    }
}
