package ai.roticagas.justawhisper.capture

import ai.roticagas.justawhisper.model.AnchorType
import ai.roticagas.justawhisper.model.Where
import com.intellij.openapi.editor.EditorFactory
import com.intellij.testFramework.fixtures.BasePlatformTestCase

class CaptureTargetTest : BasePlatformTestCase() {
    private fun resolver() = CaptureTargetResolver(myFixture.tempDirFixture.getFile(""))

    fun testCaretInProjectFileIsPoint() {
        myFixture.configureByText("Token.kt", "a\nval expiry = 1<caret>\nc")

        val target = resolver().resolve(myFixture.editor)

        assertEquals(Where("Token.kt", null, 2, lineContentSnapshot = "val expiry = 1"), target.where)
        assertEquals(AnchorType.POINT, target.anchorType)
    }

    fun testNullEditorIsFloating() {
        assertNull(resolver().resolve(null).where)
    }

    fun testLightVirtualFileIsFloating() {
        val document = EditorFactory.getInstance().createDocument("x")
        val editor = EditorFactory.getInstance().createEditor(document)
        try {
            assertEquals(AnchorType.FLOATING, resolver().resolve(editor).anchorType)
        } finally {
            EditorFactory.getInstance().releaseEditor(editor)
        }
    }

    fun testBlankLineStillPoint() {
        myFixture.configureByText("Blank.kt", "a\n<caret>\nc")

        val target = resolver().resolve(myFixture.editor)

        assertEquals(AnchorType.POINT, target.anchorType)
        assertEquals("", target.where?.lineContentSnapshot)
    }

    fun testMultiLineSelectionResolvesToBlock() {
        myFixture.configureByText("A.kt", "a\nb\nc\nd\ne\n")
        myFixture.editor.selectionModel.setSelection(
            myFixture.editor.document.getLineStartOffset(1), // start of "b"
            myFixture.editor.document.getLineEndOffset(3), // end of "d"
        )

        val target = resolver().resolve(myFixture.editor)

        assertEquals(AnchorType.BLOCK, target.anchorType)
        assertEquals(2, target.line1)
        assertEquals(4, target.endLine1)
    }

    fun testSingleLineSelectionResolvesToPoint() {
        myFixture.configureByText("A.kt", "a\nb\nc\n")
        myFixture.editor.selectionModel.setSelection(0, 1) // part of "a" only

        val target = resolver().resolve(myFixture.editor)

        assertEquals(AnchorType.POINT, target.anchorType)
        assertNull(target.endLine1)
    }

    fun testWholeSingleLineSelectionEndingAtNextLineStartResolvesToPoint() {
        myFixture.configureByText("A.kt", "a\nb\nc\nd\n")
        val document = myFixture.editor.document
        // Gutter-click semantics: the selection runs from the start of "b" to the start of "c",
        // with the caret left at the selection end (the start of "c").
        myFixture.editor.caretModel.moveToOffset(document.getLineStartOffset(2))
        myFixture.editor.selectionModel.setSelection(document.getLineStartOffset(1), document.getLineStartOffset(2))

        val target = resolver().resolve(myFixture.editor)

        assertEquals(AnchorType.POINT, target.anchorType)
        assertNull(target.endLine1)
        assertEquals(2, target.line1)
        assertEquals("b", target.where?.lineContentSnapshot)
    }

    fun testMultiLineSelectionEndingAtNextLineStartExcludesThatLine() {
        myFixture.configureByText("A.kt", "a\nb\nc\nd\ne\n")
        val document = myFixture.editor.document
        // Lines "b".."d" selected whole: the selection ends at the start of "e".
        myFixture.editor.caretModel.moveToOffset(document.getLineStartOffset(4))
        myFixture.editor.selectionModel.setSelection(document.getLineStartOffset(1), document.getLineStartOffset(4))

        val target = resolver().resolve(myFixture.editor)

        assertEquals(AnchorType.BLOCK, target.anchorType)
        assertEquals(2, target.line1)
        assertEquals(4, target.endLine1)
        assertEquals("d", target.where?.endLineContentSnapshot)
    }
}
