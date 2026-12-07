@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package ai.roticagas.justawhisper.ui.compose

import ai.roticagas.justawhisper.ui.DateDividerRow
import ai.roticagas.justawhisper.ui.FileTreeNode
import ai.roticagas.justawhisper.ui.FolderTreeNode
import ai.roticagas.justawhisper.ui.NoteRow
import ai.roticagas.justawhisper.ui.NoteTreeNode
import ai.roticagas.justawhisper.ui.TimelineViewModel
import ai.roticagas.justawhisper.ui.ViewMode
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.intellij.openapi.fileEditor.OpenFileDescriptor
import com.intellij.openapi.keymap.KeymapUtil
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.LocalFileSystem
import org.jetbrains.jewel.foundation.theme.JewelTheme
import org.jetbrains.jewel.foundation.theme.LocalContentColor
import org.jetbrains.jewel.ui.component.Icon
import org.jetbrains.jewel.ui.component.Text
import org.jetbrains.jewel.ui.component.Tooltip
import org.jetbrains.jewel.ui.icon.IconKey
import org.jetbrains.jewel.ui.icons.AllIconsKeys

@Composable
fun TimelineScreen(vm: TimelineViewModel) {
    val rows by vm.rows.collectAsState()
    val treeNodes by vm.treeNodes.collectAsState()
    val viewMode by vm.viewMode.collectAsState()
    val showSystem by vm.showSystem.collectAsState()
    val listState = rememberLazyListState()

    var previousRowCount by remember { mutableStateOf(rows.size) }
    LaunchedEffect(rows.size) {
        if (viewMode == ViewMode.TIMELINE && rows.size > previousRowCount && rows.isNotEmpty()) {
            listState.animateScrollToItem(rows.size - 1)
        }
        previousRowCount = rows.size
    }

    val pendingReveal by vm.reveal.collectAsState()
    LaunchedEffect(pendingReveal, rows, viewMode) {
        val id = pendingReveal ?: return@LaunchedEffect
        if (viewMode != ViewMode.TIMELINE) {
            vm.setViewMode(ViewMode.TIMELINE)
            return@LaunchedEffect
        }
        val index = rows.indexOfFirst { it.key == id }
        if (index >= 0) {
            listState.animateScrollToItem(index)
            vm.consumeReveal()
        }
    }

    val totalNotes = remember(treeNodes) {
        treeNodes.filterIsInstance<FolderTreeNode>().sumOf { it.noteCount } +
            treeNodes.filterIsInstance<FileTreeNode>().filter { it.depth == 0 }.sumOf { it.noteCount }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        ViewModeBar(
            viewMode = viewMode,
            showSystem = showSystem,
            noteCount = totalNotes,
            onSelectMode = vm::setViewMode,
            onToggleSystem = vm::toggleShowSystem,
        )

        val isEmpty = if (viewMode == ViewMode.TIMELINE) rows.isEmpty() else treeNodes.isEmpty()
        if (isEmpty) {
            EmptyTimelineState(modifier = Modifier.weight(1f).fillMaxWidth())
        } else {
            when (viewMode) {
                ViewMode.TIMELINE -> {
                    LazyColumn(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        state = listState,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(rows, key = { it.key }) { row ->
                            when (row) {
                                is DateDividerRow -> DateDividerItem(label = row.label)
                                is NoteRow -> NoteCard(
                                    whisper = row.whisper,
                                    anchor = row.anchor,
                                    paths = vm.paths,
                                    project = vm.project,
                                    onNavigate = vm::navigate,
                                    onEdit = vm::edit,
                                    onDelete = vm::delete,
                                )
                                is ai.roticagas.justawhisper.ui.SystemGroupRow -> SystemGroupRow(
                                    row = row,
                                    onToggle = { vm.toggleGroup(row.key) },
                                    onNavigate = vm::navigate,
                                )
                            }
                        }
                    }
                }
                ViewMode.BY_FOLDER -> {
                    LazyColumn(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(treeNodes, key = { it.key }) { node ->
                            val indent = (node.depth * 12).dp
                            Box(modifier = Modifier.fillMaxWidth().padding(start = indent)) {
                                when (node) {
                                    is FolderTreeNode -> TreeHeaderRow(
                                        title = node.name,
                                        iconKey = when {
                                            node.isSystem -> AllIconsKeys.Actions.Find
                                            node.isFloating -> AllIconsKeys.Actions.IntentionBulb
                                            else -> AllIconsKeys.Nodes.Folder
                                        },
                                        count = node.noteCount,
                                        expanded = node.expanded,
                                        bold = true,
                                        onToggle = { vm.toggleFolder(node.key) },
                                    )
                                    is FileTreeNode -> TreeHeaderRow(
                                        title = node.fileName,
                                        iconKey = AllIconsKeys.FileTypes.Text,
                                        count = node.noteCount,
                                        expanded = node.expanded,
                                        bold = false,
                                        onToggle = { vm.toggleFolder(node.key) },
                                        onOpenFile = { openFile(vm.project, node.filePath) },
                                    )
                                    is NoteTreeNode -> NoteCard(
                                        whisper = node.note.whisper,
                                        anchor = node.note.anchor,
                                        paths = vm.paths,
                                        project = vm.project,
                                        onNavigate = vm::navigate,
                                        onEdit = vm::edit,
                                        onDelete = vm::delete,
                                        compactLocation = true,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        ComposerBar(onSubmit = { text, onResult -> vm.submitFloating(text, onResult) })
    }
}

private fun openFile(project: Project, relativePath: String) {
    val basePath = project.basePath ?: return
    val vf = LocalFileSystem.getInstance().findFileByPath("$basePath/$relativePath") ?: return
    OpenFileDescriptor(project, vf, 0, 0).navigate(true)
}

@Composable
private fun DateDividerItem(label: String) {
    val lineColor = JewelTheme.globalColors.borders.normal.copy(alpha = 0.45f)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(modifier = Modifier.weight(1f).height(1.dp).background(lineColor))
        CompositionLocalProvider(LocalContentColor provides LocalContentColor.current.copy(alpha = 0.55f)) {
            Text(
                text = label,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Box(modifier = Modifier.weight(1f).height(1.dp).background(lineColor))
    }
}

@Composable
private fun ViewModeBar(
    viewMode: ViewMode,
    showSystem: Boolean,
    noteCount: Int,
    onSelectMode: (ViewMode) -> Unit,
    onToggleSystem: () -> Unit,
) {
    val containerShape = RoundedCornerShape(6.dp)
    val borderColor = JewelTheme.globalColors.borders.normal.copy(alpha = 0.5f)

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier
                    .background(LocalContentColor.current.copy(alpha = 0.04f), containerShape)
                    .border(1.dp, borderColor, containerShape)
                    .padding(2.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                ViewModeSegment(
                    label = "Timeline",
                    iconKey = AllIconsKeys.Vcs.History,
                    selected = viewMode == ViewMode.TIMELINE,
                    onClick = { onSelectMode(ViewMode.TIMELINE) },
                )
                ViewModeSegment(
                    label = "By Folder",
                    iconKey = AllIconsKeys.Nodes.Folder,
                    selected = viewMode == ViewMode.BY_FOLDER,
                    onClick = { onSelectMode(ViewMode.BY_FOLDER) },
                )
            }

            SystemToggleChip(
                enabled = showSystem,
                onClick = onToggleSystem,
            )

            Spacer(modifier = Modifier.weight(1f))

            if (noteCount > 0) {
                CompositionLocalProvider(LocalContentColor provides LocalContentColor.current.copy(alpha = 0.5f)) {
                    val label = if (noteCount == 1) "1 note" else "$noteCount notes"
                    Text(label, fontSize = 11.sp)
                }
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(JewelTheme.globalColors.borders.normal.copy(alpha = 0.4f)),
        )
    }
}

@Composable
private fun SystemToggleChip(enabled: Boolean, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val shape = RoundedCornerShape(6.dp)
    val borderColor = if (enabled) {
        JewelTheme.globalColors.outlines.focused.copy(alpha = 0.55f)
    } else {
        JewelTheme.globalColors.borders.normal.copy(alpha = 0.45f)
    }
    val bg = when {
        enabled -> JewelTheme.globalColors.outlines.focused.copy(alpha = if (hovered) 0.16f else 0.1f)
        hovered -> LocalContentColor.current.copy(alpha = 0.06f)
        else -> Color.Transparent
    }
    val alpha = if (enabled) 0.95f else 0.55f

    Tooltip(tooltip = { Text(if (enabled) "Hide system search breadcrumbs" else "Show system search breadcrumbs") }) {
        CompositionLocalProvider(LocalContentColor provides LocalContentColor.current.copy(alpha = alpha)) {
            Row(
                modifier = Modifier
                    .hoverable(interaction)
                    .pointerHoverIcon(PointerIcon.Hand)
                    .clip(shape)
                    .background(bg, shape)
                    .border(1.dp, borderColor, shape)
                    .clickable(onClick = onClick)
                    .padding(horizontal = 7.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(key = AllIconsKeys.Actions.Find, contentDescription = null, modifier = Modifier.size(12.dp))
                Text(
                    text = "System",
                    fontSize = 11.sp,
                    fontWeight = if (enabled) FontWeight.Medium else FontWeight.Normal,
                )
            }
        }
    }
}

@Composable
private fun ViewModeSegment(
    label: String,
    iconKey: IconKey,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val shape = RoundedCornerShape(4.dp)
    val bg = when {
        selected -> LocalContentColor.current.copy(alpha = 0.11f)
        hovered -> LocalContentColor.current.copy(alpha = 0.05f)
        else -> Color.Transparent
    }
    val alpha = if (selected) 0.95f else 0.62f

    CompositionLocalProvider(LocalContentColor provides LocalContentColor.current.copy(alpha = alpha)) {
        Row(
            modifier = Modifier
                .hoverable(interaction)
                .pointerHoverIcon(PointerIcon.Hand)
                .clip(shape)
                .background(bg, shape)
                .clickable(onClick = onClick)
                .padding(horizontal = 8.dp, vertical = 3.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(key = iconKey, contentDescription = null, modifier = Modifier.size(13.dp))
            Text(
                text = label,
                fontSize = 11.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            )
        }
    }
}

@Composable
private fun TreeHeaderRow(
    title: String,
    iconKey: IconKey,
    count: Int,
    expanded: Boolean,
    bold: Boolean,
    onToggle: () -> Unit,
    onOpenFile: (() -> Unit)? = null,
) {
    val rowInteraction = remember { MutableInteractionSource() }
    val rowHovered by rowInteraction.collectIsHoveredAsState()
    val shape = RoundedCornerShape(6.dp)
    val bg = LocalContentColor.current.copy(alpha = if (rowHovered) 0.07f else if (bold) 0.035f else 0.015f)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .hoverable(rowInteraction)
            .pointerHoverIcon(PointerIcon.Hand)
            .clip(shape)
            .background(bg, shape)
            .clickable(onClick = onToggle)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            key = if (expanded) AllIconsKeys.General.ChevronDown else AllIconsKeys.General.ChevronRight,
            contentDescription = if (expanded) "Collapse" else "Expand",
            modifier = Modifier.size(12.dp),
        )
        Icon(
            key = iconKey,
            contentDescription = null,
            modifier = Modifier.size(14.dp),
        )
        if (onOpenFile != null) {
            val fileInteraction = remember { MutableInteractionSource() }
            val fileHovered by fileInteraction.collectIsHoveredAsState()
            Box(modifier = Modifier.weight(1f)) {
                Tooltip(tooltip = { Text("Open $title") }) {
                    Text(
                        text = title,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textDecoration = if (fileHovered) TextDecoration.Underline else TextDecoration.None,
                        modifier = Modifier
                            .hoverable(fileInteraction)
                            .pointerHoverIcon(PointerIcon.Hand)
                            .clickable(onClick = onOpenFile),
                    )
                }
            }
        } else {
            Text(
                text = title,
                fontSize = 11.sp,
                fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        CompositionLocalProvider(LocalContentColor provides LocalContentColor.current.copy(alpha = 0.55f)) {
            Text(
                text = "$count",
                fontSize = 10.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .background(LocalContentColor.current.copy(alpha = 0.09f), RoundedCornerShape(4.dp))
                    .padding(horizontal = 5.dp, vertical = 1.dp),
            )
        }
    }
}

@Composable
private fun EmptyTimelineState(modifier: Modifier = Modifier) {
    val shortcut = KeymapUtil.getFirstKeyboardShortcutText("JustAWhisper.Whisper")
    val iconShape = RoundedCornerShape(10.dp)
    val badgeShape = RoundedCornerShape(4.dp)
    val borderColor = JewelTheme.globalColors.borders.normal.copy(alpha = 0.5f)

    Box(
        modifier = modifier.padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .background(LocalContentColor.current.copy(alpha = 0.05f), iconShape)
                    .border(1.dp, borderColor, iconShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    key = AllIconsKeys.Actions.IntentionBulb,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
            }
            Text(
                text = "No whispers yet",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
            )
            CompositionLocalProvider(LocalContentColor provides LocalContentColor.current.copy(alpha = 0.6f)) {
                if (shortcut.isNotBlank()) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Press", fontSize = 11.sp)
                        Text(
                            text = shortcut,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .background(LocalContentColor.current.copy(alpha = 0.1f), badgeShape)
                                .border(1.dp, borderColor, badgeShape)
                                .padding(horizontal = 5.dp, vertical = 1.dp),
                        )
                        Text("in the editor", fontSize = 11.sp)
                    }
                }
                Text(
                    text = "or type below for a floating whisper.",
                    fontSize = 11.sp,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}
