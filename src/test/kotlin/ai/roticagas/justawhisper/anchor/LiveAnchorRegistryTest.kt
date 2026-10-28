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

    fun testBlockTracksBothBoundariesAfterInsertAbove() {
        myFixture.configureByText("A.txt", "a\nb\nc\nd\ne\n")
        val document = myFixture.editor.document
        val registry = project.service<LiveAnchorRegistry>()
        registry.trackBlock("w", document, startLine1 = 2, endLine1 = 4) // b..d

        WriteCommandAction.runWriteCommandAction(project) {
            document.insertString(0, "x\ny\n")
        }

        assertEquals(LiveBlock.At(4, 6), registry.currentBlock("w"))
    }

    fun testBlockGoneWhenAllLinesDeleted() {
        myFixture.configureByText("A.txt", "a\nb\nc\nd\n")
        val document = myFixture.editor.document
        val registry = project.service<LiveAnchorRegistry>()
        registry.trackBlock("w", document, startLine1 = 2, endLine1 = 3) // b..c

        WriteCommandAction.runWriteCommandAction(project) {
            val start = document.getLineStartOffset(1)
            val end = document.getLineEndOffset(2)
            document.deleteString(start, end)
        }

        assertEquals(LiveBlock.Gone, registry.currentBlock("w"))
    }

    fun testBlockShrinksToOneLineStillResolves() {
        myFixture.configureByText("A.txt", "a\nb\nc\nd\n")
        val document = myFixture.editor.document
        val registry = project.service<LiveAnchorRegistry>()
        registry.trackBlock("w", document, startLine1 = 2, endLine1 = 3) // b..c

        WriteCommandAction.runWriteCommandAction(project) {
            val start = document.getLineEndOffset(1) // end of "b"
            val end = document.getLineEndOffset(2) // end of "c"
            document.deleteString(start, end) // removes "\nc", leaving b..b
        }

        assertEquals(LiveBlock.At(2, 2), registry.currentBlock("w"))
    }
}
