package ai.roticagas.justawhisper.anchor

import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.components.service
import com.intellij.testFramework.fixtures.BasePlatformTestCase

class LiveAnchorRegistryTest : BasePlatformTestCase() {
    fun testInsertAboveShifts() {
        myFixture.configureByText("A.txt", "a\nb\nc\n")
        val document = myFixture.editor.document
        val registry = project.service<LiveAnchorRegistry>()
        registry.track("w", document, 2)

        WriteCommandAction.runWriteCommandAction(project) {
            document.insertString(0, "x\ny\n")
        }

        assertEquals(LiveLine.At(4), registry.currentLine("w"))
    }

    fun testDeletingLineGone() {
        myFixture.configureByText("A.txt", "a\nb\nc\n")
        val document = myFixture.editor.document
        val registry = project.service<LiveAnchorRegistry>()
        registry.track("w", document, 2)

        WriteCommandAction.runWriteCommandAction(project) {
            val start = document.getLineStartOffset(1)
            val end = document.getLineEndOffset(1)
            document.deleteString(start, end)
        }

        assertEquals(LiveLine.Gone, registry.currentLine("w"))
    }

    fun testBlankLineTrackedRemainsAtWhenStillCollapsedAfterShift() {
        myFixture.configureByText("A.txt", "a\n\nc\n")
        val document = myFixture.editor.document
        val registry = project.service<LiveAnchorRegistry>()
        registry.track("w", document, 2)

        WriteCommandAction.runWriteCommandAction(project) {
            document.insertString(0, "x\ny\n")
        }

        assertEquals(LiveLine.At(4), registry.currentLine("w"))
    }
}
