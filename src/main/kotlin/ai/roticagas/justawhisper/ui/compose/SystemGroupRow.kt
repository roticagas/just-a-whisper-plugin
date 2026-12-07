package ai.roticagas.justawhisper.ui.compose

import ai.roticagas.justawhisper.anchor.AnchorStatus
import ai.roticagas.justawhisper.anchor.ResolvedAnchor
import ai.roticagas.justawhisper.model.How
import ai.roticagas.justawhisper.model.Whisper
import ai.roticagas.justawhisper.model.instant
import ai.roticagas.justawhisper.text.MarkdownText
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jetbrains.jewel.foundation.theme.LocalContentColor
import org.jetbrains.jewel.ui.component.Icon
import org.jetbrains.jewel.ui.component.Text
import org.jetbrains.jewel.ui.icons.AllIconsKeys

private typealias SystemGroupRowModel = ai.roticagas.justawhisper.ui.SystemGroupRow

@Composable
fun SystemGroupRow(row: SystemGroupRowModel, onToggle: () -> Unit, onNavigate: (Whisper) -> Unit) {
    val headerInteraction = remember { MutableInteractionSource() }
    val headerHovered by headerInteraction.collectIsHoveredAsState()
    val headerShape = RoundedCornerShape(6.dp)

    Column(modifier = Modifier.fillMaxWidth()) {
        CompositionLocalProvider(LocalContentColor provides LocalContentColor.current.copy(alpha = 0.62f)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .hoverable(headerInteraction)
                    .pointerHoverIcon(PointerIcon.Hand)
                    .clip(headerShape)
                    .background(
                        LocalContentColor.current.copy(alpha = if (headerHovered) 0.06f else 0.025f),
                        headerShape,
                    )
                    .clickable { onToggle() }
                    .padding(horizontal = 8.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    key = if (row.expanded) AllIconsKeys.General.ChevronDown else AllIconsKeys.General.ChevronRight,
                    contentDescription = if (row.expanded) "Collapse" else "Expand",
                    modifier = Modifier.size(12.dp),
                )
                Text(
                    text = row.summary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }

            if (row.expanded) {
                val guideColor = LocalContentColor.current.copy(alpha = 0.18f)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 13.dp, top = 3.dp, bottom = 2.dp)
                        .drawBehind {
                            drawRect(
                                color = guideColor,
                                topLeft = Offset.Zero,
                                size = Size(1.5.dp.toPx(), size.height),
                            )
                        }
                        .padding(start = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    row.whispers.forEach { w ->
                        val itemInteraction = remember(w.id) { MutableInteractionSource() }
                        val itemHovered by itemInteraction.collectIsHoveredAsState()
                        val itemShape = RoundedCornerShape(4.dp)
                        val anchor = row.anchors[w.id]
                        val locationText = formatSystemLocation(w, anchor)
                        val isDeleted = anchor?.status == AnchorStatus.DELETED

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .hoverable(itemInteraction)
                                .then(if (!isDeleted && w.where != null) Modifier.pointerHoverIcon(PointerIcon.Hand) else Modifier)
                                .clip(itemShape)
                                .background(
                                    LocalContentColor.current.copy(alpha = if (itemHovered) 0.05f else 0f),
                                    itemShape,
                                )
                                .then(if (!isDeleted && w.where != null) Modifier.clickable { onNavigate(w) } else Modifier)
                                .padding(horizontal = 6.dp, vertical = 3.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val tagLabel = when (w.how) {
                                How.FIND_TEXT -> "Find Text"
                                How.FIND_USAGES -> "Find Usages"
                                else -> "Search"
                            }
                            Text(
                                text = tagLabel,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier
                                    .background(STATUS_SHIFTED_COLOR.copy(alpha = 0.14f), RoundedCornerShape(3.dp))
                                    .padding(horizontal = 4.dp, vertical = 1.dp),
                            )
                            Text(
                                text = MarkdownText.toPlain(w.what),
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            if (locationText != null) {
                                Text(
                                    text = locationText,
                                    fontSize = 10.sp,
                                    color = when (anchor?.status) {
                                        AnchorStatus.SHIFTED -> STATUS_SHIFTED_COLOR
                                        AnchorStatus.DELETED -> STATUS_DELETED_COLOR
                                        else -> LocalContentColor.current.copy(alpha = 0.75f)
                                    },
                                    textDecoration = if (isDeleted) TextDecoration.LineThrough else TextDecoration.None,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            w.why?.let {
                                Text(
                                    text = "· ${MarkdownText.toPlain(it)}",
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                            }
                            Spacer(modifier = Modifier.weight(1f))
                            Text(
                                text = relativeTime(w.instant),
                                fontSize = 10.sp,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun formatSystemLocation(w: Whisper, anchor: ResolvedAnchor?): String? {
    val where = w.where ?: return null
    val fileName = where.filePath.substringAfterLast('/')
    return when (anchor?.status) {
        AnchorStatus.SHIFTED -> "$fileName:${where.originalLine}→${anchor.line}"
        AnchorStatus.DELETED -> "$fileName:${where.originalLine}"
        AnchorStatus.UNCHANGED, null -> "$fileName:${anchor?.line ?: where.originalLine}"
    }
}
