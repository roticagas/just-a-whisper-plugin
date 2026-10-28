package ai.roticagas.justawhisper.editor

import ai.roticagas.justawhisper.anchor.AnchorService
import ai.roticagas.justawhisper.anchor.AnchorStatus
import ai.roticagas.justawhisper.anchor.ResolvedAnchor
import ai.roticagas.justawhisper.model.AnchorType
import ai.roticagas.justawhisper.model.WhisperKind
import ai.roticagas.justawhisper.storage.WhisperStore
import ai.roticagas.justawhisper.text.MarkdownText
import ai.roticagas.justawhisper.ui.TimelineViewModel
import com.intellij.icons.AllIcons
import com.intellij.openapi.Disposable
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import com.intellij.openapi.editor.DefaultLanguageHighlighterColors
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.editor.EditorCustomElementRenderer
import com.intellij.openapi.editor.EditorFactory
import com.intellij.openapi.editor.Inlay
import com.intellij.openapi.editor.colors.EditorFontType
import com.intellij.openapi.editor.event.EditorFactoryEvent
import com.intellij.openapi.editor.event.EditorFactoryListener
import com.intellij.openapi.editor.event.EditorMouseEvent
import com.intellij.openapi.editor.event.EditorMouseListener
import com.intellij.openapi.editor.event.EditorMouseMotionListener
import com.intellij.openapi.editor.markup.GutterIconRenderer
import com.intellij.openapi.editor.markup.HighlighterLayer
import com.intellij.openapi.editor.markup.TextAttributes
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.project.guessProjectDir
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.util.Key
import com.intellij.openapi.vfs.VfsUtilCore
import com.intellij.openapi.wm.ToolWindowManager
import com.intellij.ui.HintHint
import com.intellij.ui.LightweightHint
import com.intellij.xml.util.XmlStringUtil
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import java.awt.Font
import java.awt.Graphics
import java.awt.Rectangle
import javax.swing.Icon
import javax.swing.JLabel

@Service(Service.Level.PROJECT)
class WhisperInlayManager(
    private val project: Project,
    private val cs: CoroutineScope,
    private val store: WhisperStore,
    private val anchors: StateFlow<Map<String, ResolvedAnchor>>,
) {
    constructor(project: Project, cs: CoroutineScope) : this(
        project, cs, WhisperStore.getInstance(project), project.service<AnchorService>().anchors,
    )

    // Reacts to data changes for editors already open; a freshly opened editor gets its first
    // refresh from Listener.editorCreated instead, synchronously, with no debounce.
    @OptIn(kotlinx.coroutines.FlowPreview::class)
    fun start() {
        cs.launch(start = CoroutineStart.UNDISPATCHED) {
            combine(store.whispers, anchors) { _, _ -> Unit }
                .debounce(300)
                .collect { refreshOpenEditors() }
        }
    }

    private fun refreshOpenEditors() {
        EditorFactory.getInstance().allEditors.filter { it.project === project }.forEach(::refresh)
    }

    // InlayModel mutation requires the EDT (EditorImpl.assertIsDispatchThread). start()'s
    // debounced collector runs on the service's own scope, off the EDT, so refresh() must
    // marshal itself there rather than assume its caller already did (Phase 4 review C1 — an
    // off-EDT call used to throw and permanently kill that collector).
    fun refresh(editor: Editor) {
        val app = ApplicationManager.getApplication()
        if (!app.isDispatchThread) {
            app.invokeAndWait { refresh(editor) }
            return
        }

        val path = relativePathOf(editor) ?: return

        editor.inlayModel.getAfterLineEndElementsInRange(0, editor.document.textLength)
            .filter { it.getUserData(WHISPER_INLAY_KEY) == true }
            .forEach { it.dispose() }
        editor.inlayModel.getBlockElementsInRange(0, editor.document.textLength)
            .filter { it.getUserData(WHISPER_INLAY_KEY) == true }
            .forEach { it.dispose() }
        editor.markupModel.allHighlighters
            .filter { it.getUserData(WHISPER_INLAY_KEY) == true }
            .forEach { editor.markupModel.removeHighlighter(it) }

        val resolvedAnchors = anchors.value
        store.whispers.value
            .filter { it.kind != WhisperKind.SYSTEM && it.anchorType == AnchorType.POINT }
            .filter { it.where?.filePath == path }
            .forEach { whisper ->
                val anchor = resolvedAnchors[whisper.id]
                if (anchor?.status == AnchorStatus.DELETED) return@forEach
                val where = whisper.where ?: return@forEach
                val line1 = anchor?.line ?: where.originalLine
                val line0 = line1 - 1
                if (line0 !in 0 until editor.document.lineCount) return@forEach

                val offset = editor.document.getLineEndOffset(line0)
                val plain = MarkdownText.toPlain(whisper.what)
                val truncated = if (plain.length > 60) plain.take(60) + "…" else plain
                val prefix = if (whisper.kind == WhisperKind.MACHINE) "🤖 " else "🍃 "
                val renderer = WhisperGhostRenderer(whisper.id, "$prefix$truncated", plain)
                val inlay = editor.inlayModel.addAfterLineEndElement(offset, false, renderer)
                inlay?.putUserData(WHISPER_INLAY_KEY, true)

                val highlighter = editor.markupModel.addLineHighlighter(line0, HighlighterLayer.ADDITIONAL_SYNTAX, null)
                highlighter.gutterIconRenderer = WhisperGutterIconRenderer(project, whisper.id, plain)
                highlighter.putUserData(WHISPER_INLAY_KEY, true)
            }

        store.whispers.value
            .filter { it.kind != WhisperKind.SYSTEM && it.anchorType == AnchorType.BLOCK }
            .filter { it.where?.filePath == path }
            .forEach { whisper ->
                val anchor = resolvedAnchors[whisper.id]
                if (anchor?.status == AnchorStatus.DELETED) return@forEach
                val where = whisper.where ?: return@forEach
                val line1 = anchor?.line ?: where.originalLine
                val line0 = line1 - 1
                if (line0 !in 0 until editor.document.lineCount) return@forEach

                val offset = editor.document.getLineStartOffset(line0)
                val plain = MarkdownText.toPlain(whisper.what)
                val truncated = if (plain.length > 60) plain.take(60) + "…" else plain
                val prefix = if (whisper.kind == WhisperKind.MACHINE) "🤖 " else "🍃 "
                val renderer = WhisperGhostRenderer(whisper.id, "$prefix$truncated", plain)
                val inlay = editor.inlayModel.addBlockElement(offset, false, true, 0, renderer)
                inlay?.putUserData(WHISPER_INLAY_KEY, true)

                val highlighter = editor.markupModel.addLineHighlighter(line0, HighlighterLayer.ADDITIONAL_SYNTAX, null)
                highlighter.gutterIconRenderer = WhisperGutterIconRenderer(project, whisper.id, plain)
                highlighter.putUserData(WHISPER_INLAY_KEY, true)
            }
    }

    private fun relativePathOf(editor: Editor): String? {
        val file = FileDocumentManager.getInstance().getFile(editor.document) ?: return null
        val projectDir = project.guessProjectDir() ?: return null
        return VfsUtilCore.getRelativePath(file, projectDir, '/')
    }

    class Listener : EditorFactoryListener {
        // EditorFactoryListener has no "editor disposable" of its own to hang the mouse
        // listeners off; this map ties one per editor and releases it on editorReleased.
        private val disposables = mutableMapOf<Editor, Disposable>()

        override fun editorCreated(event: EditorFactoryEvent) {
            val editor = event.editor
            val project = editor.project ?: return

            project.service<WhisperInlayManager>().refresh(editor)

            val disposable = Disposer.newDisposable("WhisperInlayManager.Listener")
            disposables[editor] = disposable
            val mouseAdapter = GhostTextMouseAdapter(project)
            editor.addEditorMouseListener(mouseAdapter, disposable)
            editor.addEditorMouseMotionListener(mouseAdapter, disposable)
        }

        override fun editorReleased(event: EditorFactoryEvent) {
            disposables.remove(event.editor)?.let { Disposer.dispose(it) }
        }
    }

    companion object {
        val WHISPER_INLAY_KEY: Key<Boolean> = Key.create("ai.roticagas.justawhisper.inlay")
    }
}

/**
 * Renders the D24-plain ghost-text line for one point whisper. [text] is the already-truncated,
 * emoji-prefixed display string; [fullText] (plain, untruncated) backs the hover tooltip.
 */
class WhisperGhostRenderer(val whisperId: String, val text: String, val fullText: String) : EditorCustomElementRenderer {
    override fun calcWidthInPixels(inlay: Inlay<*>): Int {
        val editor = inlay.editor
        return editor.contentComponent.getFontMetrics(font(editor)).stringWidth(text)
    }

    override fun paint(inlay: Inlay<*>, g: Graphics, targetRegion: Rectangle, textAttributes: TextAttributes) {
        val editor = inlay.editor
        val attrs = editor.colorsScheme.getAttributes(DefaultLanguageHighlighterColors.INLAY_DEFAULT)
        g.color = attrs?.foregroundColor ?: editor.colorsScheme.defaultForeground
        g.font = font(editor)
        g.drawString(text, targetRegion.x, targetRegion.y + editor.ascent)
    }

    private fun font(editor: Editor): Font = editor.colorsScheme.getFont(EditorFontType.PLAIN).deriveFont(Font.ITALIC)
}

/** Hover shows the full whisper text; clicking opens the tool window and reveals that card. */
private class GhostTextMouseAdapter(private val project: Project) : EditorMouseListener, EditorMouseMotionListener {
    // One hint per editor at a time (Phase 4 review I2 — mouseMoved fires on every pixel of
    // movement, and a fresh LightweightHint per event stacked unboundedly with nothing to hide
    // them). Re-showing for the same inlay is a no-op; moving off it or off the ghost text
    // entirely hides it.
    private var currentHint: LightweightHint? = null
    private var currentInlay: com.intellij.openapi.editor.Inlay<*>? = null

    override fun mouseMoved(event: EditorMouseEvent) {
        val inlay = event.inlay
        if (inlay === currentInlay) return
        hideCurrentHint()
        val renderer = ghostRendererAt(event) ?: return

        // Plain whisper text must never be interpreted as Swing HTML — "<html>...<img src=...>"
        // would make JLabel's own HTML engine fetch that URL, breaking D24's zero-network
        // guarantee (Phase 4 review I3).
        val label = JLabel(renderer.fullText).apply { putClientProperty("html.disable", true) }
        val hint = LightweightHint(label)
        currentInlay = inlay
        currentHint = hint
        val point = event.mouseEvent.point
        hint.show(event.editor.contentComponent, point.x, point.y, event.editor.contentComponent, HintHint(event.editor.contentComponent, point))
    }

    override fun mouseExited(event: EditorMouseEvent) {
        hideCurrentHint()
    }

    private fun hideCurrentHint() {
        currentHint?.hide()
        currentHint = null
        currentInlay = null
    }

    override fun mouseClicked(event: EditorMouseEvent) {
        val renderer = ghostRendererAt(event) ?: return
        revealWhisperInToolWindow(project, renderer.whisperId)
    }

    private fun ghostRendererAt(event: EditorMouseEvent): WhisperGhostRenderer? {
        val inlay = event.inlay ?: return null
        if (inlay.getUserData(WhisperInlayManager.WHISPER_INLAY_KEY) != true) return null
        return inlay.renderer as? WhisperGhostRenderer
    }
}

/** Opens the tool window and reveals [whisperId]'s card — shared by ghost-text clicks and gutter-icon clicks. */
private fun revealWhisperInToolWindow(project: Project, whisperId: String) {
    ToolWindowManager.getInstance(project).getToolWindow("Just A Whisper")?.show {
        project.service<TimelineViewModel>().reveal(whisperId)
    }
}

/**
 * Gutter-margin icon for a [POINT][AnchorType.POINT]/[BLOCK][AnchorType.BLOCK] whisper's line.
 * Independent of inlay mouse events (unlike [GhostTextMouseAdapter]) — IntelliJ's
 * RangeHighlighter/markupModel gutter-icon mechanism surfaces hover tooltips and clicks on its
 * own, regardless of whether the mouse-adapter's inlay-hover path reaches block elements.
 */
private class WhisperGutterIconRenderer(
    private val project: Project,
    private val whisperId: String,
    private val fullText: String,
) : GutterIconRenderer() {
    override fun getIcon(): Icon = AllIcons.General.BalloonInformation

    // Gutter tooltips are rendered as HTML. fullText deliberately keeps raw HTML literals as text
    // (D24), so it must be escaped here — otherwise e.g. an `<img src=...>` in a whisper would be
    // fetched on hover, breaking the zero-network guarantee the ghost-text hover keeps via
    // `html.disable`.
    override fun getTooltipText(): String = XmlStringUtil.escapeString(fullText)

    override fun getClickAction(): AnAction = object : AnAction() {
        override fun actionPerformed(e: AnActionEvent) {
            revealWhisperInToolWindow(project, whisperId)
        }
    }

    override fun equals(other: Any?): Boolean =
        other is WhisperGutterIconRenderer && other.whisperId == whisperId

    override fun hashCode(): Int = whisperId.hashCode()
}
