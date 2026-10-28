package ai.roticagas.justawhisper.capture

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
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertThrows
import java.awt.image.BufferedImage
import java.io.IOException
import java.nio.file.Files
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
}
