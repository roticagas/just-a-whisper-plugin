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
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.ide.CopyPasteManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.vfs.LocalFileSystem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.jewel.foundation.theme.JewelTheme
import org.jetbrains.jewel.foundation.theme.LocalContentColor
import org.jetbrains.jewel.ui.component.Icon
import org.jetbrains.jewel.ui.component.IconButton
import org.jetbrains.jewel.ui.component.Text
import org.jetbrains.jewel.ui.component.TextField
import org.jetbrains.jewel.ui.component.Tooltip
import org.jetbrains.jewel.ui.icons.AllIconsKeys
import java.awt.RenderingHints
import java.awt.datatransfer.StringSelection
import java.awt.image.BufferedImage
import java.nio.file.Path
import javax.imageio.ImageIO

private val STATUS_UNCHANGED_COLOR = Color(0xFF499C54)
internal val STATUS_SHIFTED_COLOR = Color(0xFFE0A82E)
internal val STATUS_DELETED_COLOR = Color(0xFFE05555)
private val STATUS_FLOATING_COLOR = Color(0xFF548AF7)
private val BADGE_VOICE_COLOR = Color(0xFF9876AA)
private val BADGE_SYSTEM_COLOR = STATUS_SHIFTED_COLOR

private fun How.chipLabel(): String = when (this) {
    How.TYPED -> "⌨ Typed"
    How.VOICE -> "🎙 Voice"
    How.FIND_TEXT -> "🔍 Find Text"
    How.FIND_USAGES -> "🔍 Find Usages"
}

private fun How.chipColor(): Color? = when (this) {
    How.TYPED -> null
    How.VOICE -> BADGE_VOICE_COLOR
    How.FIND_TEXT, How.FIND_USAGES -> BADGE_SYSTEM_COLOR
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
private fun LocationLabel(
    whisper: Whisper,
    anchor: ResolvedAnchor?,
    compactLocation: Boolean,
    onNavigate: () -> Unit,
) {
    val where = whisper.where
    if (where == null) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .background(STATUS_FLOATING_COLOR, CircleShape),
            )
            Text("Floating", fontSize = 11.sp, fontWeight = FontWeight.Medium)
        }
        return
    }

    val fileName = where.filePath.substringAfterLast('/')
    val statusColor = when (anchor?.status) {
        AnchorStatus.SHIFTED -> STATUS_SHIFTED_COLOR
        AnchorStatus.DELETED -> STATUS_DELETED_COLOR
        else -> STATUS_UNCHANGED_COLOR
    }
    val isDeleted = anchor?.status == AnchorStatus.DELETED
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()

    val clickModifier = if (!isDeleted) {
        Modifier
            .hoverable(interactionSource)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(onClick = onNavigate)
    } else {
        Modifier
    }

    Row(
        modifier = clickModifier,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .background(statusColor, CircleShape),
        )
        when (anchor?.status) {
            AnchorStatus.SHIFTED -> {
                val raw = shiftedLocationText(fileName, whisper.anchorType, where, anchor).removePrefix("📍 ")
                val text = if (compactLocation) ":${raw.substringAfter(':')}" else raw
                Text(
                    text,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textDecoration = if (hovered) TextDecoration.Underline else TextDecoration.None,
                )
            }
            AnchorStatus.DELETED -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (compactLocation) ":" else "$fileName:", fontSize = 11.sp, fontWeight = FontWeight.Medium)
                    Text(
                        deletedLocationSpan(whisper.anchorType, where),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        textDecoration = TextDecoration.LineThrough,
                    )
                }
            }
            AnchorStatus.UNCHANGED, null -> {
                val raw = unchangedLocationText(fileName, whisper.anchorType, where, anchor).removePrefix("📍 ")
                val text = if (compactLocation) ":${raw.substringAfter(':')}" else raw
                Text(
                    text,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textDecoration = if (hovered) TextDecoration.Underline else TextDecoration.None,
                )
            }
        }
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
    val shape = RoundedCornerShape(6.dp)
    val borderColor = JewelTheme.globalColors.borders.normal.copy(alpha = 0.6f)
    Tooltip(tooltip = { Text(absolutePath.fileName.toString()) }) {
        Image(
            bitmap = resolvedBitmap,
            contentDescription = absolutePath.fileName.toString(),
            modifier = Modifier
                .height(64.dp)
                .clip(shape)
                .border(1.dp, borderColor, shape)
                .pointerHoverIcon(PointerIcon.Hand)
                .clickable {
                    val vf = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(absolutePath) ?: return@clickable
                    FileEditorManager.getInstance(project).openFile(vf, true)
                },
        )
    }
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
    compactLocation: Boolean = false,
) {
    val cardInteraction = remember { MutableInteractionSource() }
    val isHovered by cardInteraction.collectIsHoveredAsState()

    var editing by remember(whisper.id) { mutableStateOf(false) }
    var editText by remember(whisper.id) { mutableStateOf(TextFieldValue(whisper.what)) }

    val isMachine = whisper.kind == WhisperKind.MACHINE
    val isSystem = whisper.kind == WhisperKind.SYSTEM
    val cardShape = RoundedCornerShape(8.dp)
    val baseFill = when {
        isHovered || editing -> LocalContentColor.current.copy(alpha = 0.055f)
        isSystem -> LocalContentColor.current.copy(alpha = 0.015f)
        else -> LocalContentColor.current.copy(alpha = 0.03f)
    }
    val borderColor = when {
        editing -> JewelTheme.globalColors.outlines.focused.copy(alpha = 0.8f)
        isHovered -> JewelTheme.globalColors.borders.normal.copy(alpha = 0.85f)
        isSystem -> JewelTheme.globalColors.borders.normal.copy(alpha = 0.25f)
        else -> JewelTheme.globalColors.borders.normal.copy(alpha = 0.45f)
    }
    val accentColor = JewelTheme.globalColors.outlines.focused

    // A NoteCard sits in a LazyColumn, which gives it unbounded height — fillMaxHeight() on a
    // sibling Box would measure to zero there, so the accent bar is drawn behind the whole card
    // (at its real height) instead, with the content padded clear of it.
    val cardModifier = Modifier
        .fillMaxWidth()
        .hoverable(cardInteraction)
        .clip(cardShape)
        .background(baseFill, cardShape)
        .border(1.dp, borderColor, cardShape)
        .then(
            if (isMachine) {
                Modifier
                    .drawBehind {
                        drawRoundRect(
                            color = accentColor,
                            topLeft = Offset.Zero,
                            size = Size(3.dp.toPx(), size.height),
                            cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
                        )
                    }
                    .padding(start = 3.dp)
            } else {
                Modifier
            },
        )
        .padding(horizontal = 10.dp, vertical = 8.dp)

    Column(
        modifier = cardModifier,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // Header row: location + badge on the left, timestamp + hover actions on the right.
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CompositionLocalProvider(LocalContentColor provides LocalContentColor.current.copy(alpha = 0.72f)) {
                LocationLabel(whisper, anchor, compactLocation = compactLocation, onNavigate = { onNavigate(whisper) })

                // Machine whispers have no `how`; the agent badge stands in its place (D28).
                if (isMachine) {
                    BadgeChip(label = "AI · ${whisper.who}", tint = JewelTheme.globalColors.outlines.focused)
                } else {
                    whisper.how?.let { how ->
                        BadgeChip(label = how.chipLabel(), tint = how.chipColor())
                    }
                }
            }

            Spacer(modifier = Modifier.weight(1f))

            if (isHovered && !editing) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Tooltip(tooltip = { Text("Copy whisper") }) {
                        IconButton(
                            onClick = {
                                CopyPasteManager.getInstance().setContents(StringSelection(whisper.what))
                            },
                            modifier = Modifier.size(20.dp).pointerHoverIcon(PointerIcon.Hand),
                        ) {
                            Icon(
                                key = AllIconsKeys.Actions.Copy,
                                contentDescription = "Copy",
                                modifier = Modifier.size(13.dp),
                            )
                        }
                    }
                    Tooltip(tooltip = { Text("Edit whisper") }) {
                        IconButton(
                            onClick = {
                                editText = TextFieldValue(whisper.what)
                                editing = true
                            },
                            modifier = Modifier.size(20.dp).pointerHoverIcon(PointerIcon.Hand),
                        ) {
                            Icon(
                                key = AllIconsKeys.Actions.Edit,
                                contentDescription = "Edit",
                                modifier = Modifier.size(13.dp),
                            )
                        }
                    }
                    Tooltip(tooltip = { Text("Delete whisper") }) {
                        IconButton(
                            onClick = {
                                val yes = Messages.showYesNoDialog(
                                    project, "Delete this whisper?", "Delete Whisper", null,
                                ) == Messages.YES
                                if (yes) onDelete(whisper.id)
                            },
                            modifier = Modifier.size(20.dp).pointerHoverIcon(PointerIcon.Hand),
                        ) {
                            Icon(
                                key = AllIconsKeys.Actions.GC,
                                contentDescription = "Delete",
                                modifier = Modifier.size(13.dp),
                            )
                        }
                    }
                }
            } else {
                CompositionLocalProvider(LocalContentColor provides LocalContentColor.current.copy(alpha = 0.5f)) {
                    Tooltip(tooltip = { Text(absoluteTime(whisper.instant)) }) {
                        Text(relativeTime(whisper.instant), fontSize = 11.sp)
                    }
                }
            }
        }

        // Body
        if (editing) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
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
                CompositionLocalProvider(LocalContentColor provides LocalContentColor.current.copy(alpha = 0.55f)) {
                    Text("Enter to save · Esc to cancel", fontSize = 10.sp)
                }
            }
        } else {
            WhisperMarkdown(
                whisper.what,
                modifier = Modifier
                    .fillMaxWidth()
                    .let { base ->
                        if (whisper.where != null && anchor?.status != AnchorStatus.DELETED) {
                            base.clickable { onNavigate(whisper) }
                        } else {
                            base
                        }
                    },
            )
        }

        // Why / context caption
        whisper.why?.let { why ->
            val quoteBarColor = LocalContentColor.current.copy(alpha = 0.25f)
            CompositionLocalProvider(LocalContentColor provides LocalContentColor.current.copy(alpha = 0.6f)) {
                Text(
                    text = MarkdownText.toPlain(why),
                    fontSize = 11.sp,
                    fontStyle = FontStyle.Italic,
                    modifier = Modifier
                        .drawBehind {
                            drawRect(color = quoteBarColor, size = Size(2.dp.toPx(), size.height))
                        }
                        .padding(start = 7.dp),
                )
            }
        }

        // Attachments
        if (whisper.attachments.isNotEmpty() && paths != null) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(top = 2.dp),
            ) {
                whisper.attachments.forEach { rel -> AttachmentThumbnail(paths.resolveAttachment(rel), project) }
            }
        }
    }
}

@Composable
private fun BadgeChip(label: String, tint: Color? = null) {
    val bg = tint?.copy(alpha = 0.16f) ?: LocalContentColor.current.copy(alpha = 0.08f)
    Text(
        text = label,
        fontSize = 10.sp,
        fontWeight = FontWeight.Medium,
        color = tint ?: LocalContentColor.current,
        modifier = Modifier
            .background(bg, RoundedCornerShape(4.dp))
            .padding(horizontal = 5.dp, vertical = 1.dp),
    )
}
