package ai.roticagas.justawhisper.capture

import ai.roticagas.justawhisper.anchor.LiveAnchorRegistry
import ai.roticagas.justawhisper.anchor.LiveLine
import ai.roticagas.justawhisper.git.ExcludeResult
import ai.roticagas.justawhisper.model.How
import ai.roticagas.justawhisper.model.Whisper
import ai.roticagas.justawhisper.model.WhisperKind
import ai.roticagas.justawhisper.storage.WhisperPaths
import ai.roticagas.justawhisper.storage.WhisperRepository
import ai.roticagas.justawhisper.storage.WhisperStore
import com.intellij.openapi.components.service
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertThrows
import java.nio.file.Files

class WhisperCaptureServiceTest : BasePlatformTestCase() {

    private fun service(store: WhisperStore): WhisperCaptureService {
        val cs = CoroutineScope(SupervisorJob())
        return WhisperCaptureService(project, cs, store, project.service(), WhoProvider.getInstance(project))
    }

    private fun newStore(): WhisperStore {
        val root = Files.createTempDirectory("whisper-capture-test")
        val repository = WhisperRepository(WhisperPaths(root)) { ExcludeResult.ADDED }
        return WhisperStore(project, CoroutineScope(SupervisorJob()), repository)
    }

    fun testPointCaptureStoresHumanTypedTrimmedWhoAndLiveAnchor() = runBlocking {
        myFixture.configureByText("Token.kt", "a\nval expiry = 1<caret>\nc")
        val target = CaptureTargetResolver(myFixture.tempDirFixture.getFile("")).resolve(myFixture.editor)
        val store = newStore()

        val whisper = service(store).captureHuman(target, "  hello  ", How.TYPED)

        assertEquals(WhisperKind.HUMAN, whisper.kind)
        assertEquals(How.TYPED, whisper.how)
        assertEquals("hello", whisper.what)
        assertTrue(whisper.who.isNotBlank())
        assertEquals(listOf(whisper), store.whispers.value)
        assertTrue(project.service<LiveAnchorRegistry>().currentLine(whisper.id) is LiveLine.At)
    }

    fun testBlankTextThrowsAndStoreStaysEmpty() {
        val store = newStore()
        val target = CaptureTarget(where = null, document = null, line1 = null)

        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { service(store).captureHuman(target, "   ", How.TYPED) }
        }
        assertEquals(emptyList<Whisper>(), store.whispers.value)
    }
}
