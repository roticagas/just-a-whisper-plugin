package ai.roticagas.justawhisper.breadcrumb

import com.intellij.openapi.editor.EditorFactory
import com.intellij.openapi.editor.LogicalPosition
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import java.time.Duration

class EditorBreadcrumbListenerTest : BasePlatformTestCase() {
    fun testCaretMoveRecorded() {
        myFixture.configureByText("A.kt", "a\nb\nc\n")
        val listener = EditorBreadcrumbListener(project)
        EditorFactory.getInstance().eventMulticaster.addCaretListener(listener, testRootDisposable)

        myFixture.editor.caretModel.moveToLogicalPosition(LogicalPosition(2, 0))

        val events = BreadcrumbLog.getInstance(project).recent(Duration.ofMinutes(1))
        val last = events.last() as Breadcrumb.CaretMoved
        assertEquals("A.kt", last.path)
        assertEquals(3, last.line1)
    }

    fun testSwitchRecorded() {
        val fileA = myFixture.addFileToProject("A.kt", "a\n").virtualFile
        val fileB = myFixture.addFileToProject("B.kt", "b\n").virtualFile

        FileEditorManager.getInstance(project).openFile(fileA, true)
        FileEditorManager.getInstance(project).openFile(fileB, true)

        val events = BreadcrumbLog.getInstance(project).recent(Duration.ofMinutes(1))
        val switch = events.filterIsInstance<Breadcrumb.FileSwitched>().last()
        assertEquals("A.kt", switch.fromPath)
        assertEquals("B.kt", switch.toPath)
    }
}
