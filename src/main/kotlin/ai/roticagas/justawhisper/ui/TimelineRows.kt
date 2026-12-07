package ai.roticagas.justawhisper.ui

import ai.roticagas.justawhisper.anchor.ResolvedAnchor
import ai.roticagas.justawhisper.model.Whisper
import ai.roticagas.justawhisper.model.WhisperKind
import ai.roticagas.justawhisper.model.instant
import ai.roticagas.justawhisper.text.MarkdownText
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

sealed interface TimelineRow {
    val key: String
}

data class DateDividerRow(val date: LocalDate, val label: String) : TimelineRow {
    override val key: String get() = "date:$date"
}

data class NoteRow(val whisper: Whisper, val anchor: ResolvedAnchor?) : TimelineRow {
    override val key: String get() = whisper.id
}

data class SystemGroupRow(
    override val key: String,
    val whispers: List<Whisper>,
    val expanded: Boolean,
    val anchors: Map<String, ResolvedAnchor> = emptyMap(),
) :
    TimelineRow {
    val summary: String
        get() {
            val count = whispers.size
            val noun = if (count == 1) "search" else "searches"
            val whats = whispers.take(2).joinToString(", ") { MarkdownText.toPlain(it.what) }
            val ellipsis = if (count > 2) "…" else ""
            return "🔍 $count $noun · $whats$ellipsis"
        }
}

object TimelineRows {
    private val SAME_YEAR_FMT = DateTimeFormatter.ofPattern("EEE, MMM d", Locale.ENGLISH)
    private val OTHER_YEAR_FMT = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.ENGLISH)

    fun formatDateLabel(date: LocalDate, today: LocalDate): String = when (date) {
        today -> "Today"
        today.minusDays(1) -> "Yesterday"
        else -> if (date.year == today.year) SAME_YEAR_FMT.format(date) else OTHER_YEAR_FMT.format(date)
    }

    fun build(
        whispers: List<Whisper>,
        anchors: Map<String, ResolvedAnchor>,
        expanded: Set<String>,
        includeDateDividers: Boolean = false,
        zoneId: ZoneId = ZoneId.systemDefault(),
        today: LocalDate = LocalDate.now(zoneId),
    ): List<TimelineRow> {
        val sorted = whispers.sortedBy { it.instant }
        val rawRows = mutableListOf<TimelineRow>()
        var run: MutableList<Whisper>? = null

        fun flushRun() {
            val r = run ?: return
            val key = r.first().id
            rawRows.add(SystemGroupRow(key, r.toList(), key in expanded, anchors))
            run = null
        }

        for (w in sorted) {
            if (w.kind == WhisperKind.SYSTEM) {
                (run ?: mutableListOf<Whisper>().also { run = it }).add(w)
            } else {
                flushRun()
                rawRows.add(NoteRow(w, anchors[w.id]))
            }
        }
        flushRun()

        if (!includeDateDividers) return rawRows

        val withDates = mutableListOf<TimelineRow>()
        var lastDate: LocalDate? = null
        for (row in rawRows) {
            val instant = when (row) {
                is NoteRow -> row.whisper.instant
                is SystemGroupRow -> row.whispers.first().instant
                is DateDividerRow -> continue
            }
            val date = instant.atZone(zoneId).toLocalDate()
            if (date != lastDate) {
                withDates.add(DateDividerRow(date, formatDateLabel(date, today)))
                lastDate = date
            }
            withDates.add(row)
        }
        return withDates
    }
}

sealed interface TreeNode {
    val key: String
    val depth: Int
}

data class FolderTreeNode(
    override val key: String,
    val name: String,
    override val depth: Int,
    val noteCount: Int,
    val expanded: Boolean,
    val isFloating: Boolean = false,
    val isSystem: Boolean = false,
) : TreeNode

data class FileTreeNode(
    override val key: String,
    val fileName: String,
    val filePath: String,
    override val depth: Int,
    val noteCount: Int,
    val expanded: Boolean,
) : TreeNode

data class NoteTreeNode(
    override val key: String,
    val note: NoteRow,
    override val depth: Int,
) : TreeNode

object CompactFolderTree {
    const val FLOATING_KEY = "__floating__"
    const val SYSTEM_KEY = "__system__"

    private class DirTrieNode(val name: String, val fullPath: String) {
        val children = linkedMapOf<String, DirTrieNode>()
        val files = linkedMapOf<String, MutableList<Whisper>>()
    }

    private data class CompactedDir(
        val key: String,
        val name: String,
        val subDirs: List<CompactedDir>,
        val files: List<Pair<String, List<Whisper>>>,
        val totalNotes: Int,
    )

    fun build(
        whispers: List<Whisper>,
        anchors: Map<String, ResolvedAnchor>,
        collapsedKeys: Set<String>,
        includeSystem: Boolean = false,
    ): List<TreeNode> {
        val noteWhispers = if (includeSystem) whispers else whispers.filter { it.kind != WhisperKind.SYSTEM }
        if (noteWhispers.isEmpty()) return emptyList()

        val root = DirTrieNode(name = "", fullPath = "")
        val floating = mutableListOf<Whisper>()
        val system = mutableListOf<Whisper>()

        for (w in noteWhispers) {
            if (w.kind == WhisperKind.SYSTEM && w.where == null) {
                system.add(w)
                continue
            }
            val where = w.where
            if (where == null) {
                floating.add(w)
                continue
            }
            val segments = where.filePath.split('/')
            val dirSegments = segments.dropLast(1)
            var current = root
            val pathBuilder = StringBuilder()
            for (seg in dirSegments) {
                if (pathBuilder.isNotEmpty()) pathBuilder.append('/')
                pathBuilder.append(seg)
                current = current.children.getOrPut(seg) { DirTrieNode(seg, pathBuilder.toString()) }
            }
            current.files.getOrPut(where.filePath) { mutableListOf() }.add(w)
        }

        fun compact(node: DirTrieNode): CompactedDir {
            var cur = node
            val nameParts = mutableListOf(cur.name)
            while (cur.files.isEmpty() && cur.children.size == 1) {
                cur = cur.children.values.first()
                nameParts.add(cur.name)
            }
            val subDirs = cur.children.values
                .map { compact(it) }
                .sortedBy { it.name.lowercase() }
            val files = cur.files.entries
                .map { it.key to it.value.toList() }
                .sortedBy { it.first.substringAfterLast('/').lowercase() }
            val total = subDirs.sumOf { it.totalNotes } + files.sumOf { it.second.size }
            return CompactedDir(
                key = "dir:${cur.fullPath}",
                name = nameParts.joinToString("/"),
                subDirs = subDirs,
                files = files,
                totalNotes = total,
            )
        }

        val out = mutableListOf<TreeNode>()

        fun emitFile(filePath: String, fileWhispers: List<Whisper>, depth: Int) {
            val fileKey = "file:$filePath"
            val expanded = fileKey !in collapsedKeys
            val fileName = filePath.substringAfterLast('/')
            val sortedNotes = fileWhispers.sortedWith(
                compareBy<Whisper>(
                    { anchors[it.id]?.line ?: it.where?.originalLine ?: Int.MAX_VALUE },
                    { it.instant },
                ),
            )
            out.add(
                FileTreeNode(
                    key = fileKey,
                    fileName = fileName,
                    filePath = filePath,
                    depth = depth,
                    noteCount = sortedNotes.size,
                    expanded = expanded,
                ),
            )
            if (expanded) {
                for (w in sortedNotes) {
                    out.add(NoteTreeNode(key = "note:${w.id}", note = NoteRow(w, anchors[w.id]), depth = depth + 1))
                }
            }
        }

        fun emitDir(dir: CompactedDir, depth: Int) {
            val expanded = dir.key !in collapsedKeys
            out.add(
                FolderTreeNode(
                    key = dir.key,
                    name = dir.name,
                    depth = depth,
                    noteCount = dir.totalNotes,
                    expanded = expanded,
                ),
            )
            if (expanded) {
                for (sub in dir.subDirs) {
                    emitDir(sub, depth + 1)
                }
                for ((filePath, fileWhispers) in dir.files) {
                    emitFile(filePath, fileWhispers, depth + 1)
                }
            }
        }

        val topDirs = root.children.values.map { compact(it) }.sortedBy { it.name.lowercase() }
        for (dir in topDirs) {
            emitDir(dir, depth = 0)
        }
        val rootFiles = root.files.entries
            .map { it.key to it.value.toList() }
            .sortedBy { it.first.lowercase() }
        for ((filePath, fileWhispers) in rootFiles) {
            emitFile(filePath, fileWhispers, depth = 0)
        }

        if (floating.isNotEmpty()) {
            val expanded = FLOATING_KEY !in collapsedKeys
            val sortedFloating = floating.sortedBy { it.instant }
            out.add(
                FolderTreeNode(
                    key = FLOATING_KEY,
                    name = "Floating",
                    depth = 0,
                    noteCount = sortedFloating.size,
                    expanded = expanded,
                    isFloating = true,
                ),
            )
            if (expanded) {
                for (w in sortedFloating) {
                    out.add(NoteTreeNode(key = "note:${w.id}", note = NoteRow(w, anchors[w.id]), depth = 1))
                }
            }
        }

        if (system.isNotEmpty()) {
            val expanded = SYSTEM_KEY !in collapsedKeys
            val sortedSystem = system.sortedBy { it.instant }
            out.add(
                FolderTreeNode(
                    key = SYSTEM_KEY,
                    name = "System Searches",
                    depth = 0,
                    noteCount = sortedSystem.size,
                    expanded = expanded,
                    isSystem = true,
                ),
            )
            if (expanded) {
                for (w in sortedSystem) {
                    out.add(NoteTreeNode(key = "note:${w.id}", note = NoteRow(w, anchors[w.id]), depth = 1))
                }
            }
        }

        return out
    }
}
