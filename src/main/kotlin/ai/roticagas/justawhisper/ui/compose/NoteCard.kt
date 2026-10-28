@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package ai.roticagas.justawhisper.ui.compose

import ai.roticagas.justawhisper.anchor.AnchorStatus
import ai.roticagas.justawhisper.anchor.ResolvedAnchor
import ai.roticagas.justawhisper.model.AnchorType
import ai.roticagas.justawhisper.model.How
import ai.roticagas.justawhisper.model.Where
import ai.roticagas.justawhisper.model.Whisper
import ai.roticagas.justawhisper.model.WhisperKind
import ai.roticagas.justawhisper.model.instant
import ai.roticagas.justawhisper.storage.WhisperPaths
import ai.roticagas.justawhisper.text.MarkdownText
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.vfs.LocalFileSystem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.jewel.foundation.theme.JewelTheme
import org.jetbrains.jewel.foundation.theme.LocalContentColor
import org.jetbrains.jewel.ui.component.Text
import org.jetbrains.jewel.ui.component.TextField
import org.jetbrains.jewel.ui.component.Tooltip
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.nio.file.Path
import javax.imageio.ImageIO

private fun How.chipLabel(): String = when (this) {
    How.TYPED -> "typed"
    How.VOICE -> "voice"
    How.FIND_USAGES, How.FIND_TEXT -> name.lowercase()
}

// Pure string-building for LocationLabel below, pulled out so it's directly unit-testable —
// this codebase has no Compose UI test infrastructure (see LocationLabelTextTest). A BLOCK
// whisper extends each of these to a "start-end" range. Range-vs-line is keyed on the anchor
// type (as in the editor and the popup header), not on whether `where.endLine` happens to be
// set, so a POINT always renders exactly the pre-existing single-line text.
internal fun unchangedLocationText(fileName: String, anchorType: AnchorType, where: Where, anchor: ResolvedAnchor?): String {
    val start = anchor?.line ?: where.originalLine
    val end = if (anchorType == AnchorType.BLOCK) anchor?.endLine ?: where.endLine else null
    return if (end != null) "📍 $fileName:$start-$end" else "📍 $fileName:$start"
}

internal fun shiftedLocationText(fileName: String, anchorType: AnchorType, where: Where, anchor: ResolvedAnchor): String {
    val origEnd = blockEnd(anchorType, where)
    return if (origEnd != null) {
        val newEnd = anchor.endLine ?: origEnd
        "📍 $fileName:${where.originalLine}-$origEnd→${anchor.line}-$newEnd"
    } else {
        "📍 $fileName:${where.originalLine}→${anchor.line}"
    }
}

internal fun deletedLocationSpan(anchorType: AnchorType, where: Where): String {
    val end = blockEnd(anchorType, where)
    return if (end != null) "${where.originalLine}-$end" else "${where.originalLine}"
}

/** A BLOCK's original end line; null for every other anchor type, whatever `where.endLine` says. */
private fun blockEnd(anchorType: AnchorType, where: Where): Int? =
    if (anchorType == AnchorType.BLOCK) where.endLine else null

@Composable
private fun LocationLabel(whisper: Whisper, anchor: ResolvedAnchor?) {
    val where = whisper.where
    if (where == null) {
        Text("☁ Floating")
        return
    }
    val fileName = where.filePath.substringAfterLast('/')
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        when (anchor?.status) {
            AnchorStatus.SHIFTED ->
                Text(shiftedLocationText(fileName, whisper.anchorType, where, anchor))
            AnchorStatus.DELETED -> {
                Text("📍 $fileName:")
                Text(deletedLocationSpan(whisper.anchorType, where), textDecoration = TextDecoration.LineThrough)
            }
            AnchorStatus.UNCHANGED, null ->
                Text(unchangedLocationText(fileName, whisper.anchorType, where, anchor))
        }
        Text(
            when (anchor?.status) {
                AnchorStatus.SHIFTED -> "🟡"
                AnchorStatus.DELETED -> "🔴"
                else -> "🟢"
            }
        )
    }
}

private const val THUMBNAIL_HEIGHT_PX = 64

private fun decodeThumbnail(path: Path): ImageBitmap? {
    val original = runCatching { ImageIO.read(path.toFile()) }.getOrNull() ?: return null
    // Decoding at full resolution just to draw 64dp (Phase 4 review I5) wastes memory and, on a
    // LazyColumn that disposes off-screen items, re-decodes it every time the card scrolls back
    // into view — scale down once, here, off the EDT.
    val scale = THUMBNAIL_HEIGHT_PX.toDouble() / original.height
    val targetWidth = (original.width * scale).toInt().coerceAtLeast(1)
    val scaled = BufferedImage(targetWidth, THUMBNAIL_HEIGHT_PX, BufferedImage.TYPE_INT_ARGB)
    val g2 = scaled.createGraphics()
    g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
    g2.drawImage(original, 0, 0, targetWidth, THUMBNAIL_HEIGHT_PX, null)
    g2.dispose()
    return scaled.toComposeImageBitmap()
}

@Composable
private fun AttachmentThumbnail(absolutePath: Path, project: Project) {
    val bitmap by produceState<ImageBitmap?>(initialValue = null, absolutePath) {
        value = withContext(Dispatchers.IO) { decodeThumbnail(absolutePath) }
    }
    val resolvedBitmap = bitmap ?: return
    Image(
        bitmap = resolvedBitmap,
        contentDescription = absolutePath.fileName.toString(),
        modifier = Modifier.height(64.dp).clickable {
            val vf = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(absolutePath) ?: return@clickable
            FileEditorManager.getInstance(project).openFile(vf, true)
        },
    )
}

@Composable
fun NoteCard(
    whisper: Whisper,
    anchor: ResolvedAnchor?,
    paths: WhisperPaths?,
    project: Project,
    onNavigate: (Whisper) -> Unit,
    onEdit: (String, String) -> Unit,
    onDelete: (String) -> Unit,
) {
    // A NoteCard sits in a LazyColumn, which gives it unbounded height — fillMaxHeight() on a
    // sibling Box would measure to zero there, so the accent bar is drawn behind the whole card
    // (at its real height) instead, with the content padded clear of it.
    val modifier = if (whisper.kind == WhisperKind.MACHINE) {
        val accentColor = JewelTheme.globalColors.outlines.focused
        Modifier
            .drawBehind { drawRect(color = accentColor, size = Size(2.dp.toPx(), size.height)) }
            .padding(start = 2.dp)
    } else {
        Modifier
    }

    var editing by remember(whisper.id) { mutableStateOf(false) }
    var editText by remember(whisper.id) { mutableStateOf(TextFieldValue(whisper.what)) }

    Column(modifier = modifier.fillMaxWidth().padding(8.dp)) {
        if (editing) {
            TextField(
                value = editText,
                onValueChange = { editText = it },
                modifier = Modifier.fillMaxWidth().onPreviewKeyEvent { event ->
                    when {
                        event.type != KeyEventType.KeyDown -> false
                        event.key == Key.Enter -> {
                            onEdit(whisper.id, editText.text)
                            editing = false
                            true
                        }
                        event.key == Key.Escape -> {
                            editing = false
                            true
                        }
                        else -> false
                    }
                },
            )
        } else {
            WhisperMarkdown(whisper.what, modifier = Modifier.fillMaxWidth().clickable { onNavigate(whisper) })
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            CompositionLocalProvider(LocalContentColor provides LocalContentColor.current.copy(alpha = 0.6f)) {
                Tooltip(tooltip = { Text(absoluteTime(whisper.instant)) }) {
                    Text(relativeTime(whisper.instant))
                }
                LocationLabel(whisper, anchor)
            }
            // Machine whispers have no `how`; the agent badge stands in its place (D28).
            if (whisper.kind == WhisperKind.MACHINE) {
                Text(
                    "🤖 ${whisper.who}",
                    modifier = Modifier
                        .background(LocalContentColor.current.copy(alpha = 0.1f), RoundedCornerShape(4.dp))
                        .padding(horizontal = 4.dp),
                )
            } else {
                whisper.how?.let { how ->
                    Text(
                        how.chipLabel(),
                        modifier = Modifier
                            .background(LocalContentColor.current.copy(alpha = 0.1f), RoundedCornerShape(4.dp))
                            .padding(horizontal = 4.dp),
                    )
                }
            }
        }

        whisper.why?.let { why ->
            CompositionLocalProvider(LocalContentColor provides LocalContentColor.current.copy(alpha = 0.6f)) {
                Text(MarkdownText.toPlain(why), fontStyle = FontStyle.Italic)
            }
        }

        if (whisper.attachments.isNotEmpty() && paths != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                whisper.attachments.forEach { rel -> AttachmentThumbnail(paths.resolveAttachment(rel), project) }
            }
        }

        // No Jewel/Compose context-menu API in this IDE build is both public and simple to use
        // from a plugin module (Jewel's own ContextMenu takes no content slot to wrap; Compose
        // Foundation's newer ContextMenuArea/ContextMenuScope are internal here) — an always
        // visible action row stands in for the brief's right-click menu.
        CompositionLocalProvider(LocalContentColor provides LocalContentColor.current.copy(alpha = 0.6f)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Edit", modifier = Modifier.clickable {
                    editText = TextFieldValue(whisper.what)
                    editing = true
                })
                Text("Delete", modifier = Modifier.clickable {
                    val yes = Messages.showYesNoDialog(
                        project, "Delete this whisper?", "Delete Whisper", null,
                    ) == Messages.YES
                    if (yes) onDelete(whisper.id)
                })
            }
        }
    }
}
