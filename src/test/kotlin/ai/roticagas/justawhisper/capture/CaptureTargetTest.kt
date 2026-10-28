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
}
