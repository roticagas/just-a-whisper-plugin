# Block-scoped Whisper Notes Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Let a Whisper note anchor to a selected range of lines (`AnchorType.BLOCK`), not just a single caret line, and scope the STT identifier-biasing prompt to that selection — while removing the now-redundant/unreliable global hold-to-record shortcut.

**Architecture:** `BLOCK` is a second case alongside the existing `POINT`/`FLOATING` anchor types, threaded through the same machinery POINT already uses end-to-end: data model → validator/schema (Kotlin + its TypeScript mirror) → live `RangeMarker` tracking → git-aware history resolution → capture/prompt building → in-editor rendering → tool-window display. Nothing about POINT's existing code paths changes; BLOCK is additive at every layer. Removing `PushToWhisperAction` collapses two recording entry points (and two independently-computed STT prompts) into one (`WhisperPopup`'s mic button), which is also what makes "one call site to scope" true.

**Tech Stack:** Kotlin (IntelliJ Platform plugin, Compose/Jewel UI, kotlinx.serialization/coroutines), TypeScript (`ts/whisper-format`, a parallel format implementation), JSON Schema.

**Spec:** [docs/superpowers/specs/2026-10-27-block-whisper-notes-design.md](../specs/2026-10-27-block-whisper-notes-design.md)

## Global Constraints

- Identifier cap for the block-scoped prompt: 50 (same as the existing `PromptBuilder.identifiers(max = 50)` default).
- No PSI/language-specific dependency anywhere in this feature — block range comes only from `editor.selectionModel`.
- Every new `Where`/`Whisper` field is optional/nullable with a default — existing stored `POINT` whispers (Kotlin and TS sides) must decode and validate unchanged.
- `PushToWhisperAction` (`⌘⌥⇧V`) is removed entirely, including its `plugin.xml` registration. `WhisperAction` (`⌘⌥⇧W`) is the only recording entry point. `PushToWhisperController`/`AudioCapture` are not removed — `WhisperPopup` still uses them directly.
- `POINT` and `FLOATING` behavior, stored data, and existing tests are unchanged by this feature (anti-goal: no regression).

## Review Focus

- A single-line selection (selection start/end line are the same line) must resolve to `POINT`, not a degenerate one-line `BLOCK` — a user who selects part of one line and records should get exactly today's behavior.
- A `BLOCK` whose range shrinks to fewer lines after an edit (but doesn't vanish) must still resolve both boundaries and report `SHIFTED`, not throw or silently drop the note.
- A `BLOCK` whose underlying lines are entirely deleted must resolve to `DELETED` and must not render a ghost line above a line that no longer corresponds to it.
- An existing, already-stored `POINT` whisper (no `endLine`/`baseEndLine`/`endLineContentSnapshot` keys at all) must still decode, validate, and render exactly as before, on both the Kotlin and the TypeScript side.
- Recording over a selection with zero identifiers in it (blank lines, punctuation-only) must produce an empty prompt (`""`), not an error — same degenerate case `PromptBuilder.prompt(emptyList())` already handles for `POINT`.

---

## Task 1: Data model, validator, and JSON schema for `BLOCK`

**Files:**
- Modify: `src/main/kotlin/ai/roticagas/justawhisper/model/Whisper.kt`
- Modify: `src/main/kotlin/ai/roticagas/justawhisper/storage/WhisperValidator.kt`
- Modify: `schema/whisper.schema.json`
- Create: `schema/fixtures/v1-block.jsonl` (one valid `BLOCK` whisper, one valid `POINT` whisper, for round-trip coverage)
- Test: `src/test/kotlin/ai/roticagas/justawhisper/storage/SchemaFixturesTest.kt`
- Test: new `src/test/kotlin/ai/roticagas/justawhisper/storage/WhisperValidatorTest.kt` (no existing validator unit test file — create one)

**Interfaces:**
- Produces: `AnchorType.BLOCK` (new enum case, `@SerialName("block")`).
- Produces: `Where` gains `val endLine: Int? = null`, `val baseEndLine: Int? = null`, `val endLineContentSnapshot: String? = null` — all after the existing fields, all optional.
- Produces: `WhisperValidator.isValidAnchor` branch for `AnchorType.BLOCK`: `where != null`, `where.originalLine >= 1`, `where.endLine != null && where.endLine >= where.originalLine`, `where.baseLine`/`where.baseEndLine` each null-or->=1, `where.endLineContentSnapshot != null`, valid relative file path — reuses the existing `isValidRelativeFilePath` helper.

- [ ] **Step 1: Write the failing validator tests**

```kotlin
class WhisperValidatorTest {
    private fun pointWhisper(where: Where) = Whisper(
        id = "w-1", kind = WhisperKind.HUMAN, anchorType = AnchorType.POINT,
        what = "note", timestamp = "2026-10-27T00:00:00Z", who = "roticagas", how = How.TYPED, where = where,
    )
    private fun blockWhisper(where: Where) = pointWhisper(where).copy(anchorType = AnchorType.BLOCK)

    @Test fun `existing POINT whisper with no end-line fields is still valid`() {
        assertTrue(WhisperValidator.isValid(pointWhisper(Where(
            filePath = "A.kt", originalLine = 10, lineContentSnapshot = "val x = 1",
        ))))
    }

    @Test fun `BLOCK whisper with endLine gte originalLine is valid`() {
        assertTrue(WhisperValidator.isValid(blockWhisper(Where(
            filePath = "A.kt", originalLine = 10, endLine = 15,
            lineContentSnapshot = "val x = 1", endLineContentSnapshot = "val y = 2",
        ))))
    }

    @Test fun `BLOCK whisper with endLine before originalLine is invalid`() {
        assertFalse(WhisperValidator.isValid(blockWhisper(Where(
            filePath = "A.kt", originalLine = 10, endLine = 9,
            lineContentSnapshot = "val x = 1", endLineContentSnapshot = "val y = 2",
        ))))
    }

    @Test fun `BLOCK whisper missing endLine is invalid`() {
        assertFalse(WhisperValidator.isValid(blockWhisper(Where(
            filePath = "A.kt", originalLine = 10, lineContentSnapshot = "val x = 1",
        ))))
    }
}
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `./gradlew test --tests "ai.roticagas.justawhisper.storage.WhisperValidatorTest"`
Expected: FAIL (`AnchorType.BLOCK`, `Where.endLine` etc. don't exist yet / `isValid` rejects the BLOCK case since `BLOCK` doesn't compile)

- [ ] **Step 3: Add `AnchorType.BLOCK` and the three new `Where` fields in `Whisper.kt`, and the `BLOCK` branch in `WhisperValidator.isValidAnchor`**

One line: `@SerialName("block") BLOCK` added to the `AnchorType` enum; the three new `Where` fields go after `lineContentSnapshot`, each defaulting to `null`, so `encodeDefaults = true` + `explicitNulls = false` (already set in `WhisperJsonl`'s `Json {}`) keeps old `POINT` records byte-identical on re-encode.

- [ ] **Step 4: Run tests to verify they pass**

Run: `./gradlew test --tests "ai.roticagas.justawhisper.storage.WhisperValidatorTest"`
Expected: PASS

- [ ] **Step 5: Update `schema/whisper.schema.json`**

Add `"block"` to the `anchorType` enum. Add `endLine` (`{"type": ["integer","null"], "minimum": 1}`), `baseEndLine` (same shape), `endLineContentSnapshot` (`{"type": ["string","null"]}`) to `where.properties`. Change the trailing `if/then/else` so `where` is required when `anchorType` is `point` **or** `block` (not required when `floating`), and add a second `if/then` requiring `endLine` and `endLineContentSnapshot` on `where` specifically when `anchorType` is `block`.

- [ ] **Step 6: Create `schema/fixtures/v1-block.jsonl`**

One line: a `POINT` whisper identical in shape to an existing canonical fixture entry. Second line: a `BLOCK` whisper with `originalLine < endLine`, both snapshots present, `v: 1`, valid `id`/`kind`/`who`/`how`/timestamp. Model the exact key order/formatting on `schema/fixtures/v1-canonical.jsonl` so `WhisperJsonl.encode(WhisperJsonl.decode(text))` round-trips byte-for-byte (the existing fixture tests assert exactly that).

- [ ] **Step 7: Add a schema-fixture test for the new fixture**

```kotlin
@Test
fun `v1-block gives 2 whispers, one BLOCK with endLine, round-trips`() {
    val text = File("schema/fixtures/v1-block.jsonl").readText()
    val doc = WhisperJsonl.decode(text)
    assertEquals(2, doc.whispers.size)
    assertEquals(AnchorType.BLOCK, doc.whispers[1].anchorType)
    assertTrue((doc.whispers[1].where?.endLine ?: 0) > (doc.whispers[1].where?.originalLine ?: 0))
    assertEquals(text, WhisperJsonl.encode(doc))
    text.lines().filter { it.isNotBlank() }.forEach { validateAgainstSchema(it) }
}
```

- [ ] **Step 8: Run full test suite and verify green**

Run: `./gradlew test`
Expected: PASS, including existing `SchemaFixturesTest` cases (unchanged fixtures must still round-trip).

- [ ] **Step 9: Commit**

```bash
git add src/main/kotlin/ai/roticagas/justawhisper/model/Whisper.kt \
  src/main/kotlin/ai/roticagas/justawhisper/storage/WhisperValidator.kt \
  schema/whisper.schema.json schema/fixtures/v1-block.jsonl \
  src/test/kotlin/ai/roticagas/justawhisper/storage/WhisperValidatorTest.kt \
  src/test/kotlin/ai/roticagas/justawhisper/storage/SchemaFixturesTest.kt
git commit -m "feat: add AnchorType.BLOCK to the whisper data model, validator, and schema"
```

---

## Task 2: TypeScript mirror of the `BLOCK` data model/validator

**Files:**
- Modify: `ts/whisper-format/src/types.ts`
- Modify: `ts/whisper-format/src/validate.ts`
- Test: `ts/whisper-format/test/fixtures.test.ts`

**Interfaces:**
- Consumes: `schema/fixtures/v1-block.jsonl` (Task 1, Step 6).
- Produces: `Where.endLine?: number`, `Where.baseEndLine?: number`, `Where.endLineContentSnapshot?: string`; `Whisper["anchorType"]` gains `"block"`.

- [ ] **Step 1: Write the failing fixture test**

```ts
test("v1-block: 2 whispers, one block with endLine, round-trips", () => {
  const text = fs.readFileSync("../../schema/fixtures/v1-block.jsonl", "utf8");
  const doc = decode(text);
  expect(doc.entries.filter((e) => e.kind === "parsed")).toHaveLength(2);
  const block = doc.entries[1] as { kind: "parsed"; whisper: Whisper };
  expect(block.whisper.anchorType).toBe("block");
  expect(block.whisper.where?.endLine).toBeGreaterThan(block.whisper.where!.originalLine);
  expect(encode(doc)).toBe(text);
});
```

(Match the existing fixture test's actual import style and relative fixture path in `ts/whisper-format/test/fixtures.test.ts` — follow the file's current pattern exactly rather than the sketch above.)

- [ ] **Step 2: Run test to verify it fails**

Run: `cd ts/whisper-format && npm test`
Expected: FAIL (type error or `isValidAnchor` rejects `"block"`)

- [ ] **Step 3: Add the `BLOCK` fields to `types.ts` and `validate.ts`**

`types.ts`: add the three optional fields to `Where`; widen `Whisper["anchorType"]` to `"point" | "floating" | "block"`.

`validate.ts`: `isValidAnchor` gains a `w.anchorType === "block"` branch mirroring Task 1 Step 3's Kotlin branch exactly (`isValidRelativeFilePath`, `isValidInt32(originalLine, 1)`, `isValidInt32(endLine, 1)` plus `endLine >= originalLine`, `baseLine`/`baseEndLine` each absent-or-valid-int32, `lineContentSnapshot`/`endLineContentSnapshot` both strings). `normalizeWhere` gains the three fields using the same `isAbsent(...) ? {} : {...}` spread pattern already used for `baseCommit`/`baseLine`.

- [ ] **Step 4: Run test to verify it passes**

Run: `cd ts/whisper-format && npm test`
Expected: PASS, including pre-existing fixture tests (unchanged).

- [ ] **Step 5: Commit**

```bash
git add ts/whisper-format/src/types.ts ts/whisper-format/src/validate.ts ts/whisper-format/test/fixtures.test.ts
git commit -m "feat: mirror AnchorType.BLOCK in the whisper-format TypeScript package"
```

---

## Task 3: Remove `PushToWhisperAction` (`⌘⌥⇧V`)

**Files:**
- Delete: `src/main/kotlin/ai/roticagas/justawhisper/voice/PushToWhisperAction.kt`
- Modify: `src/main/resources/META-INF/plugin.xml`

**Interfaces:**
- Consumes: none (self-contained removal).
- Produces: none — `PushToWhisperController` and `AudioCapture` are unaffected and keep being used by `WhisperPopup` directly.

- [ ] **Step 1: Delete `PushToWhisperAction.kt`**

- [ ] **Step 2: Remove its `<action id="JustAWhisper.PushToWhisper" ...>` block (with its two `<keyboard-shortcut>` children) from `plugin.xml`**

- [ ] **Step 3: Build and confirm nothing else references `PushToWhisperAction`**

Run: `./gradlew compileKotlin compileTestKotlin`
Expected: PASS — no unresolved reference to `PushToWhisperAction` anywhere (it was only reachable via `plugin.xml`, no test file targets it directly).

- [ ] **Step 4: Run full test suite**

Run: `./gradlew test`
Expected: PASS, unchanged from before this task.

- [ ] **Step 5: Commit**

```bash
git add -u src/main/kotlin/ai/roticagas/justawhisper/voice/PushToWhisperAction.kt src/main/resources/META-INF/plugin.xml
git commit -m "remove: drop the unreliable global Push-to-Whisper (hold) shortcut; WhisperAction (⌘⌥⇧W) is now the only recording entry point"
```

---

## Task 4: `ResolvedAnchor.endLine` and `LiveAnchorRegistry` block tracking

**Files:**
- Modify: `src/main/kotlin/ai/roticagas/justawhisper/anchor/AnchorModel.kt`
- Modify: `src/main/kotlin/ai/roticagas/justawhisper/anchor/LiveAnchorRegistry.kt`
- Test: `src/test/kotlin/ai/roticagas/justawhisper/anchor/LiveAnchorRegistryTest.kt`

**Interfaces:**
- Produces: `ResolvedAnchor(val line: Int?, val status: AnchorStatus, val endLine: Int? = null)` — default keeps every existing `ResolvedAnchor(line, status)` call/assertion in the codebase compiling and passing unchanged.
- Produces: new sealed type `LiveBlock { data class At(val startLine1: Int, val endLine1: Int) : LiveBlock; object Gone : LiveBlock }` in `LiveAnchorRegistry.kt` (or `AnchorModel.kt` — builder's call, keep it next to `LiveLine`).
- Produces: `LiveAnchorRegistry.trackBlock(id: String, document: Document, startLine1: Int, endLine1: Int)` and `LiveAnchorRegistry.currentBlock(id: String): LiveBlock?` — a second, independent map alongside the existing `markers` map (`track`/`currentLine`/their backing map are untouched). `clear()` and `forget(id)` are extended to also clear/remove from the new block map.

- [ ] **Step 1: Write the failing tests** (mirror the existing `LiveAnchorRegistryTest` style exactly)

```kotlin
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
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `./gradlew test --tests "ai.roticagas.justawhisper.anchor.LiveAnchorRegistryTest"`
Expected: FAIL (`trackBlock`/`currentBlock`/`LiveBlock` don't exist yet)

- [ ] **Step 3: Implement `LiveBlock`, `trackBlock`, `currentBlock`, and extend `clear`/`forget`**

One `RangeMarker` per block, spanning `document.getLineStartOffset(startLine1 - 1)` to `document.getLineEndOffset(endLine1 - 1)` — this single marker's own start/end auto-adjust as surrounding text is edited, which is what gives shrink/grow tracking for free (same mechanism `track`'s single-line marker already relies on). `currentBlock` resolves `LiveBlock.Gone` the same way `currentLine` does (`!marker.isValid`, or collapsed-and-wasn't-originally-blank), otherwise `LiveBlock.At(document.getLineNumber(marker.startOffset) + 1, document.getLineNumber(marker.endOffset) + 1)`.

- [ ] **Step 4: Run tests to verify they pass**

Run: `./gradlew test --tests "ai.roticagas.justawhisper.anchor.LiveAnchorRegistryTest"`
Expected: PASS

- [ ] **Step 5: Run full test suite**

Run: `./gradlew test`
Expected: PASS, including every existing `ResolvedAnchor(line, status)` two-arg call site (unaffected by the new default third parameter).

- [ ] **Step 6: Commit**

```bash
git add src/main/kotlin/ai/roticagas/justawhisper/anchor/AnchorModel.kt \
  src/main/kotlin/ai/roticagas/justawhisper/anchor/LiveAnchorRegistry.kt \
  src/test/kotlin/ai/roticagas/justawhisper/anchor/LiveAnchorRegistryTest.kt
git commit -m "feat: add endLine to ResolvedAnchor and block-range live tracking to LiveAnchorRegistry"
```

---

## Task 5: `GitAwareAnchorResolver` block resolution

**Files:**
- Modify: `src/main/kotlin/ai/roticagas/justawhisper/anchor/GitAwareAnchorResolver.kt`
- Modify: `src/main/kotlin/ai/roticagas/justawhisper/anchor/AnchorService.kt` (constructs the resolver's `live`/new `liveBlock` lambdas)
- Test: `src/test/kotlin/ai/roticagas/justawhisper/anchor/GitAwareAnchorResolverTest.kt`

**Interfaces:**
- Consumes: `LiveBlock`, `LiveAnchorRegistry.currentBlock` (Task 4).
- Produces: `GitAwareAnchorResolver`'s constructor gains `private val liveBlock: (String) -> LiveBlock? = { null }` (defaulted, so every existing construction — including this test file's own `resolver(...)` helper — keeps compiling unchanged). `resolve(w: Whisper)` gains a branch for `w.anchorType == AnchorType.BLOCK` that returns a `ResolvedAnchor` with both `line` (resolved start) and `endLine` (resolved end) set.

- [ ] **Step 1: Write the failing tests** (reuse the file's existing `whisper(...)`/`resolver(...)`/`content(...)`/`FakeGitContentSource` helpers; add a `blockWhisper(...)` helper alongside `whisper(...)` that sets `anchorType = AnchorType.BLOCK` and `where.endLine`/`baseEndLine`/`endLineContentSnapshot`)

```kotlin
fun testBlockUnchangedWhenNothingChanged() = runBlocking {
    val source = FakeGitContentSource(root)
    source.setHead("head1")
    val text = content(100, mapOf(45 to "val x = 1", 47 to "val y = 2"))
    source.setContent("base1", "A.kt", text)
    source.setContent("head1", "A.kt", text)
    source.setDiff("base1", "head1", "A.kt", "")
    source.setRenames("base1", "head1", emptyMap())

    val anchor = resolver(source, mapOf("A.kt" to text)).resolve(blockWhisper(originalLine = 45, endLine = 47))
    assertEquals(ResolvedAnchor(45, AnchorStatus.UNCHANGED, endLine = 47), anchor)
}

fun testBlockShiftedAfterCommitInsertingThreeLinesAbove() = runBlocking {
    val source = FakeGitContentSource(root)
    source.setHead("head1")
    val baseText = content(100, mapOf(45 to "val x = 1", 47 to "val y = 2"))
    source.setContent("base1", "A.kt", baseText)
    val headText = content(103, mapOf(48 to "val x = 1", 50 to "val y = 2"))
    source.setContent("head1", "A.kt", headText)
    source.setDiff("base1", "head1", "A.kt", "@@ -1,0 +2,3 @@\n+x\n+y\n+z\n")
    source.setRenames("base1", "head1", emptyMap())

    val anchor = resolver(source, mapOf("A.kt" to headText)).resolve(blockWhisper(originalLine = 45, endLine = 47))
    assertEquals(ResolvedAnchor(48, AnchorStatus.SHIFTED, endLine = 50), anchor)
}

fun testBlockDeletedWhenBothLinesRemoved() = runBlocking {
    val source = FakeGitContentSource(root)
    source.setHead("head1")
    val baseText = content(100, mapOf(45 to "val x = 1", 46 to "val y = 2"))
    source.setContent("base1", "A.kt", baseText)
    val headText = content(98)
    source.setContent("head1", "A.kt", headText)
    source.setDiff("base1", "head1", "A.kt", "@@ -45,2 +44,0 @@\n-val x = 1\n-val y = 2\n")
    source.setRenames("base1", "head1", emptyMap())

    val anchor = resolver(source, mapOf("A.kt" to headText)).resolve(blockWhisper(originalLine = 45, endLine = 46))
    assertEquals(ResolvedAnchor(null, AnchorStatus.DELETED, endLine = null), anchor)
}

fun testBlockLivePreemptsGitWhenTracked() = runBlocking {
    val source = FakeGitContentSource(root)
    val resolver = GitAwareAnchorResolver(
        projectRoot = root, git = source, cache = HunkCache(source), differ = ComparisonManagerLineDiffer,
        live = { null }, liveBlock = { LiveBlock.At(10, 12) }, currentText = { null },
    )
    val anchor = resolver.resolve(blockWhisper(originalLine = 45, endLine = 47))
    assertEquals(ResolvedAnchor(10, AnchorStatus.SHIFTED, endLine = 12), anchor)
}
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `./gradlew test --tests "ai.roticagas.justawhisper.anchor.GitAwareAnchorResolverTest"`
Expected: FAIL (`liveBlock` param, `blockWhisper` helper, `BLOCK` branch don't exist yet)

- [ ] **Step 3: Implement the `BLOCK` branch in `resolve()`**

Recommended approach: extract the existing single-line resolution body (everything from the `live(w.id)` check through computing `finalLine`, i.e. the current lines ~29-95) into a private helper parameterized by `(originalLine: Int, baseLine: Int?, snapshot: String, live: LiveLine?)`, keeping every existing git/cache/diff call exactly as today. The `POINT` branch calls it once (`live(w.id)`, `where.originalLine`, `where.baseLine`, `where.lineContentSnapshot`); the new `BLOCK` branch calls it twice — once for the start boundary and once for the end boundary (`where.endLine`, `where.baseEndLine`, `where.endLineContentSnapshot`), deriving each boundary's `LiveLine?` from `liveBlock(w.id)` (`LiveBlock.At(s, e) → LiveLine.At(s)` / `LiveLine.At(e)` respectively; `LiveBlock.Gone → LiveLine.Gone`; `null → null`) — then combines the two resolved `Int?` results into one `ResolvedAnchor`: both non-null → `line = start, endLine = end, status = if (start == originalLine && end == where.endLine) UNCHANGED else SHIFTED`; either null → `ResolvedAnchor(null, DELETED, null)`.

Update `AnchorService`'s `GitAwareAnchorResolver(...)` construction to pass `liveBlock = { id -> liveRegistry.currentBlock(id) }` alongside the existing `live = { id -> liveRegistry.currentLine(id) }`.

- [ ] **Step 4: Run tests to verify they pass**

Run: `./gradlew test --tests "ai.roticagas.justawhisper.anchor.GitAwareAnchorResolverTest"`
Expected: PASS, including every pre-existing `POINT` test in this file (unchanged).

- [ ] **Step 5: Run full test suite**

Run: `./gradlew test`
Expected: PASS

- [ ] **Step 6: Commit**

```bash
git add src/main/kotlin/ai/roticagas/justawhisper/anchor/GitAwareAnchorResolver.kt \
  src/main/kotlin/ai/roticagas/justawhisper/anchor/AnchorService.kt \
  src/test/kotlin/ai/roticagas/justawhisper/anchor/GitAwareAnchorResolverTest.kt
git commit -m "feat: resolve BLOCK anchors (both boundaries) through git history in GitAwareAnchorResolver"
```

---

## Task 6: `CaptureTarget`/`CaptureTargetResolver` selection detection and capture wiring

**Files:**
- Modify: `src/main/kotlin/ai/roticagas/justawhisper/capture/CaptureTarget.kt`
- Modify: `src/main/kotlin/ai/roticagas/justawhisper/capture/WhisperCaptureService.kt`
- Test: `src/test/kotlin/ai/roticagas/justawhisper/capture/CaptureTargetTest.kt` (file exists — check its current structure and follow its pattern)
- Test: `src/test/kotlin/ai/roticagas/justawhisper/capture/WhisperCaptureServiceTest.kt`

**Interfaces:**
- Consumes: `LiveAnchorRegistry.trackBlock` (Task 4).
- Produces: `CaptureTarget` gains `val endLine1: Int? = null`; its `anchorType` property becomes `when { where == null -> FLOATING; endLine1 != null -> BLOCK; else -> POINT }`.
- Produces: `CaptureTargetResolver.resolve(editor)` builds a `BLOCK` target — `where.endLine`/`endLineContentSnapshot` set, `CaptureTarget.endLine1` set — when `editor.selectionModel.hasSelection()` is true **and** the selection's start and end lines differ; a single-line selection (or no selection) resolves to `POINT` exactly as today.
- Produces: `WhisperCaptureService.captureHuman` gains a parallel branch: `target.anchorType == AnchorType.BLOCK && target.document != null && target.line1 != null && target.endLine1 != null` → `anchors.trackBlock(whisper.id, target.document, target.line1, target.endLine1)` (alongside the existing `POINT` branch's `anchors.track(...)`).

- [ ] **Step 1: Write the failing tests**

```kotlin
// CaptureTargetResolverTest (or appended to CaptureTargetTest.kt, matching its existing structure)
fun testMultiLineSelectionResolvesToBlock() {
    myFixture.configureByText("A.kt", "a\nb\nc\nd\ne\n")
    myFixture.editor.selectionModel.setSelection(
        myFixture.editor.document.getLineStartOffset(1), // start of "b"
        myFixture.editor.document.getLineEndOffset(3), // end of "d"
    )
    val resolver = CaptureTargetResolver(myFixture.file.virtualFile.parent) { null }
    val target = resolver.resolve(myFixture.editor)
    assertEquals(AnchorType.BLOCK, target.anchorType)
    assertEquals(2, target.line1)
    assertEquals(4, target.endLine1)
}

fun testSingleLineSelectionResolvesToPoint() {
    myFixture.configureByText("A.kt", "a\nb\nc\n")
    myFixture.editor.selectionModel.setSelection(0, 1) // part of "a" only
    val resolver = CaptureTargetResolver(myFixture.file.virtualFile.parent) { null }
    val target = resolver.resolve(myFixture.editor)
    assertEquals(AnchorType.POINT, target.anchorType)
    assertNull(target.endLine1)
}
```

```kotlin
// WhisperCaptureServiceTest — follow its existing fixture/helper pattern
fun testCaptureHumanWithBlockTargetTracksBothBoundaries() = runBlocking {
    // ... construct a BLOCK CaptureTarget (document, line1=2, endLine1=4) the same way the
    // existing POINT test constructs its target ...
    captureService.captureHuman(blockTarget, "note text", How.VOICE)
    assertEquals(LiveBlock.At(2, 4), liveAnchorRegistry.currentBlock(whisperId))
}
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `./gradlew test --tests "ai.roticagas.justawhisper.capture.*"`
Expected: FAIL

- [ ] **Step 3: Implement `CaptureTarget.endLine1`/`anchorType`, `CaptureTargetResolver`'s selection branch, and `WhisperCaptureService`'s block-tracking branch**

In `CaptureTargetResolver.resolve`, after computing the existing single-line `where`/`snapshot` (keep exactly as-is for the `POINT`/fallback path), check `editor.selectionModel.hasSelection()`; if true, compute `startLine0 = editor.document.getLineNumber(editor.selectionModel.selectionStart)` and `endLine0 = editor.document.getLineNumber(editor.selectionModel.selectionEnd)` — if `endLine0 > startLine0`, build the `BLOCK` `Where`/`CaptureTarget` (reusing the same `headOf`/`filePath` lookups already in scope) instead of the `POINT` one.

- [ ] **Step 4: Run tests to verify they pass**

Run: `./gradlew test --tests "ai.roticagas.justawhisper.capture.*"`
Expected: PASS

- [ ] **Step 5: Run full test suite**

Run: `./gradlew test`
Expected: PASS

- [ ] **Step 6: Commit**

```bash
git add src/main/kotlin/ai/roticagas/justawhisper/capture/CaptureTarget.kt \
  src/main/kotlin/ai/roticagas/justawhisper/capture/WhisperCaptureService.kt \
  src/test/kotlin/ai/roticagas/justawhisper/capture/
git commit -m "feat: detect a multi-line editor selection as a BLOCK capture target"
```

---

## Task 7: Block-scoped identifier prompt in `PromptBuilder` and `WhisperPopup`

**Files:**
- Modify: `src/main/kotlin/ai/roticagas/justawhisper/voice/PromptBuilder.kt`
- Modify: `src/main/kotlin/ai/roticagas/justawhisper/capture/ui/WhisperPopup.kt`
- Test: `src/test/kotlin/ai/roticagas/justawhisper/voice/PromptBuilderTest.kt`

**Interfaces:**
- Consumes: `CaptureTarget.endLine1` (Task 6).
- Produces: `PromptBuilder.identifiersInRange(text: CharSequence, startLine0: Int, endLine0: Int, max: Int = 50): List<String>` — same ranking/identifier-filtering behavior as `identifiers(...)`, bounded by the given lines instead of a ±100-line radius around a caret. Extract the shared "rank identifiers in this window" logic out of the existing `identifiers(...)` into a private helper both functions call, so the two stay behaviorally identical apart from how the window is chosen.
- Produces: `WhisperPopup`'s `prompt` computation (currently always `editor?.let { ... PromptBuilder.identifiers(doc, caretLine0) } ?: ""`) branches on `target.endLine1`: when non-null, calls `PromptBuilder.identifiersInRange(editor.document.charsSequence, target.line1!! - 1, target.endLine1 - 1)`; otherwise keeps today's caret-radius call unchanged.

- [ ] **Step 1: Write the failing test**

```kotlin
fun `identifiersInRange only scans the given lines, ignoring code outside it`() {
    val text = """
        fun outsideBefore() { val NotIncluded = 1 }
        fun targetMethod() {
            val TokenService = lookup()
            val docNo = TokenService.docNo
        }
        fun outsideAfter() { val AlsoNotIncluded = 2 }
    """.trimIndent()
    val result = PromptBuilder.identifiersInRange(text, startLine0 = 1, endLine0 = 4)
    assertTrue(result.containsAll(listOf("TokenService", "docNo")))
    assertFalse(result.contains("NotIncluded"))
    assertFalse(result.contains("AlsoNotIncluded"))
}

fun `identifiersInRange caps at max like identifiers does`() {
    val lines = (1..60).joinToString("\n") { "val snake_case_$it = $it" }
    val result = PromptBuilder.identifiersInRange(lines, startLine0 = 0, endLine0 = 59, max = 50)
    assertEquals(50, result.size)
}

fun `identifiersInRange on a selection with no identifiers returns empty, and prompt() of that is blank`() {
    val text = "// just a comment\n// another comment\n"
    val result = PromptBuilder.identifiersInRange(text, startLine0 = 0, endLine0 = 1)
    assertEquals(emptyList<String>(), result)
    assertEquals("", PromptBuilder.prompt(result))
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew test --tests "ai.roticagas.justawhisper.voice.PromptBuilderTest"`
Expected: FAIL (`identifiersInRange` doesn't exist yet)

- [ ] **Step 3: Implement `identifiersInRange`, extracting the shared ranking helper**

Extract `identifiers`'s body from "build `counts`" onward (lines ~18-27 today) into a private `private fun rank(window: CharSequence, max: Int): List<String>`. `identifiers(text, caretLine0, radius, max)` keeps computing its `window` via the existing ±radius slicing, then calls `rank(window, max)`. `identifiersInRange(text, startLine0, endLine0, max)` slices `lines.subList(startLine0.coerceAtLeast(0), (endLine0.coerceAtMost(lines.size - 1)) + 1)` and calls the same `rank(window, max)`.

- [ ] **Step 4: Run test to verify it passes**

Run: `./gradlew test --tests "ai.roticagas.justawhisper.voice.PromptBuilderTest"`
Expected: PASS

- [ ] **Step 5: Wire `identifiersInRange` into `WhisperPopup`'s prompt computation**

Replace the current unconditional `editor?.let { PromptBuilder.prompt(PromptBuilder.identifiers(...)) } ?: ""` with the `target.endLine1 != null` branch described above. No new test file here — this is UI wiring covered end-to-end by Task 9's/manual verification; keep the change minimal and re-run the full suite.

- [ ] **Step 6: Run full test suite**

Run: `./gradlew test`
Expected: PASS

- [ ] **Step 7: Commit**

```bash
git add src/main/kotlin/ai/roticagas/justawhisper/voice/PromptBuilder.kt \
  src/main/kotlin/ai/roticagas/justawhisper/capture/ui/WhisperPopup.kt \
  src/test/kotlin/ai/roticagas/justawhisper/voice/PromptBuilderTest.kt
git commit -m "feat: scope the STT identifier-biasing prompt to the selected block instead of a fixed radius"
```

---

## Task 8: Block ghost-text rendering above the first line

**Files:**
- Modify: `src/main/kotlin/ai/roticagas/justawhisper/editor/WhisperInlayManager.kt`
- Test: `src/test/kotlin/ai/roticagas/justawhisper/editor/WhisperInlayManagerTest.kt`

**Interfaces:**
- Consumes: `ResolvedAnchor.endLine` (Task 4), `Whisper.anchorType == BLOCK`.
- Produces: `WhisperInlayManager.refresh(editor)` additionally renders one block inlay (`editor.inlayModel.addBlockElement(offset, /* relatesToPrecedingText */ false, /* showAbove */ true, /* priority */ 0, renderer)`) positioned at the start offset of the block's first line, for every non-`DELETED` `BLOCK` whisper in the file — reusing the existing truncation/prefix formatting (`WhisperGhostRenderer`, 60-char truncation, 🍃/🤖 prefix) as-is.

- [ ] **Step 1: Write the failing test** (follow `ourInlays()`'s existing pattern, adding a `ourBlockInlays()` filtering `getBlockElementsInRange` instead)

```kotlin
private fun ourBlockInlays(editor: Editor) =
    editor.inlayModel.getBlockElementsInRange(0, editor.document.textLength)
        .filter { it.getUserData(WhisperInlayManager.WHISPER_INLAY_KEY) == true }

private fun blockWhisper(id: String, startLine: Int, endLine: Int, what: String = "note") = Whisper(
    id = id, kind = WhisperKind.HUMAN, anchorType = AnchorType.BLOCK,
    what = what, timestamp = "2026-10-25T00:00:00Z", who = "roticagas", how = How.TYPED,
    where = Where(
        filePath = "A.kt", originalLine = startLine, endLine = endLine,
        lineContentSnapshot = "line$startLine", endLineContentSnapshot = "line$endLine",
    ),
)

fun testBlockWhisperShowsInlayAboveFirstLine() = runBlocking {
    myFixture.configureByText("A.kt", "line1\nline2\nline3\nline4\n")
    val store = newStore()
    store.add(blockWhisper("w-1", startLine = 2, endLine = 3))

    manager(store, mapOf("w-1" to ResolvedAnchor(2, AnchorStatus.UNCHANGED, endLine = 3))).refresh(myFixture.editor)

    val inlays = ourBlockInlays(myFixture.editor)
    assertEquals(1, inlays.size)
    assertEquals(myFixture.editor.document.getLineStartOffset(1), inlays.single().offset)
}

fun testDeletedBlockWhisperShowsNoInlay() = runBlocking {
    myFixture.configureByText("A.kt", "line1\nline2\nline3\n")
    val store = newStore()
    store.add(blockWhisper("w-1", startLine = 2, endLine = 3))

    manager(store, mapOf("w-1" to ResolvedAnchor(null, AnchorStatus.DELETED, endLine = null))).refresh(myFixture.editor)

    assertEquals(0, ourBlockInlays(myFixture.editor).size)
    assertEquals(0, ourInlays(myFixture.editor).size) // no stray after-line-end inlay either
}
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `./gradlew test --tests "ai.roticagas.justawhisper.editor.WhisperInlayManagerTest"`
Expected: FAIL (no block inlay rendered yet)

- [ ] **Step 3: Implement block-inlay rendering in `refresh(editor)`**

Alongside the existing `.filter { it.kind != WhisperKind.SYSTEM && it.anchorType == AnchorType.POINT }...forEach` loop, add a second loop over `.filter { it.anchorType == AnchorType.BLOCK }`, reading `anchor?.line` as the resolved start line (falling back to `where.originalLine` exactly like the existing POINT loop does) and skipping (same as POINT) when `anchor?.status == AnchorStatus.DELETED`. Also extend the existing `.getAfterLineEndElementsInRange(...).filter { WHISPER_INLAY_KEY }.forEach { it.dispose() }` cleanup at the top of `refresh` to likewise dispose stale `getBlockElementsInRange(...)` inlays tagged with `WHISPER_INLAY_KEY`, so re-refreshing doesn't accumulate duplicates.

- [ ] **Step 4: Run tests to verify they pass**

Run: `./gradlew test --tests "ai.roticagas.justawhisper.editor.WhisperInlayManagerTest"`
Expected: PASS, including every pre-existing `POINT`/`FLOATING`/`SYSTEM` test in this file (unchanged).

- [ ] **Step 5: Run full test suite**

Run: `./gradlew test`
Expected: PASS

- [ ] **Step 6: Commit**

```bash
git add src/main/kotlin/ai/roticagas/justawhisper/editor/WhisperInlayManager.kt \
  src/test/kotlin/ai/roticagas/justawhisper/editor/WhisperInlayManagerTest.kt
git commit -m "feat: render BLOCK whisper ghost text as a block element above the first line"
```

---

## Task 9: Gutter icon for `POINT` and `BLOCK` whispers

**Files:**
- Modify: `src/main/kotlin/ai/roticagas/justawhisper/editor/WhisperInlayManager.kt`
- Test: `src/test/kotlin/ai/roticagas/justawhisper/editor/WhisperInlayManagerTest.kt`

**Interfaces:**
- Consumes: Task 8's block-rendering loop and the existing POINT loop (same two loops gain a gutter-icon side effect each).
- Produces: every rendered `POINT` whisper's line, and every rendered `BLOCK` whisper's first line, gets a `RangeHighlighter`-attached `GutterIconRenderer` (via `editor.markupModel.addLineHighlighter(...).gutterIconRenderer = ...`) whose tooltip is the whisper's full plain text and whose click opens the tool window to that whisper — same destination `GhostTextMouseAdapter.mouseClicked` already navigates to. Icon asset: any existing `com.intellij.icons.AllIcons` constant that reads as "note/comment" (verify by inspection during implementation — not a branding decision, just needs to exist and be visually distinct from other gutter icons already in use); swapping it for a custom one later is explicitly deferred (design doc Non-goals).

- [ ] **Step 1: Write the failing test**

```kotlin
private fun ourGutterIcons(editor: Editor): List<com.intellij.openapi.editor.markup.RangeHighlighter> =
    editor.markupModel.allHighlighters.filter { it.gutterIconRenderer != null }

fun testPointWhisperGetsGutterIcon() = runBlocking {
    myFixture.configureByText("A.kt", "line1\nline2\nline3\n")
    val store = newStore()
    store.add(pointWhisper("w-1", line = 2))

    manager(store, mapOf("w-1" to ResolvedAnchor(2, AnchorStatus.UNCHANGED))).refresh(myFixture.editor)

    val icons = ourGutterIcons(myFixture.editor)
    assertEquals(1, icons.size)
    assertEquals(1, icons.single().document.getLineNumber(icons.single().startOffset)) // line2 is index 1
}

fun testBlockWhisperGetsGutterIconOnFirstLine() = runBlocking {
    myFixture.configureByText("A.kt", "line1\nline2\nline3\nline4\n")
    val store = newStore()
    store.add(blockWhisper("w-1", startLine = 2, endLine = 3))

    manager(store, mapOf("w-1" to ResolvedAnchor(2, AnchorStatus.UNCHANGED, endLine = 3))).refresh(myFixture.editor)

    val icons = ourGutterIcons(myFixture.editor)
    assertEquals(1, icons.size)
    assertEquals(1, icons.single().document.getLineNumber(icons.single().startOffset))
}
```

- [ ] **Step 2: Run tests to verify they fail**

Run: `./gradlew test --tests "ai.roticagas.justawhisper.editor.WhisperInlayManagerTest"`
Expected: FAIL (no gutter icons rendered yet)

- [ ] **Step 3: Implement gutter-icon attachment in both loops, plus cleanup**

Extend `refresh`'s top-of-function cleanup to also remove any `markupModel` highlighter this manager previously added (tag via a `putUserData` key the same way inlays already are, e.g. reuse `WHISPER_INLAY_KEY` on the highlighter too, or a sibling key — builder's call) before re-adding, so repeated refreshes don't accumulate stale icons. Click behavior: reuse `GhostTextMouseAdapter`'s existing tool-window-reveal logic (extract it to a small shared function both the inlay's mouse adapter and the new `GutterIconRenderer.getClickAction()` call, rather than duplicating it).

- [ ] **Step 4: Run tests to verify they pass**

Run: `./gradlew test --tests "ai.roticagas.justawhisper.editor.WhisperInlayManagerTest"`
Expected: PASS

- [ ] **Step 5: Run full test suite**

Run: `./gradlew test`
Expected: PASS

- [ ] **Step 6: Commit**

```bash
git add src/main/kotlin/ai/roticagas/justawhisper/editor/WhisperInlayManager.kt \
  src/test/kotlin/ai/roticagas/justawhisper/editor/WhisperInlayManagerTest.kt
git commit -m "feat: add a hoverable gutter icon for POINT and BLOCK whispers alongside the existing ghost text"
```

---

## Task 10: Tool-window and popup-header range display

**Files:**
- Modify: `src/main/kotlin/ai/roticagas/justawhisper/ui/compose/NoteCard.kt`
- Modify: `src/main/kotlin/ai/roticagas/justawhisper/capture/ui/WhisperPopup.kt`
- Test: `src/test/kotlin/ai/roticagas/justawhisper/ui/TimelineRowsTest.kt` (or a new focused test if `LocationLabel` isn't already reachable from there — check its current coverage of `NoteCard`/location formatting first and follow whatever pattern it already uses for POINT location strings)

**Interfaces:**
- Consumes: `ResolvedAnchor.endLine`, `Whisper.where?.endLine` (Task 1, Task 4).
- Produces: `NoteCard`'s `LocationLabel` reads `where.endLine` when present and renders `file:start-end` (e.g. `file:10-15`) instead of `file:start`, for every `AnchorStatus` branch (`UNCHANGED`/`SHIFTED` uses `anchor?.endLine ?: where.endLine` the same way it already falls back for the start line; `DELETED` strikes through the whole `start-end` span). `POINT`/`FLOATING` rendering is byte-identical to today.
- Produces: `WhisperPopup.headerFor(target)` renders `📍 fileName:start-end` when `target.endLine1 != null`, else the existing `📍 fileName:line` / `☁ Floating`.

- [ ] **Step 1: Write the failing test(s)**

Find `LocationLabel`'s current test coverage (likely indirect, via a Compose UI test or via `TimelineRowsTest`/a snapshot-style test — read the relevant test file first) and add the `BLOCK` equivalent of whatever already exists for `POINT`'s `UNCHANGED`/`SHIFTED`/`DELETED` cases. Also add to `WhisperPopupKeyRoutingTest.kt` (or wherever `headerFor` is already reachable/tested) a case asserting a `BLOCK` target's header string contains `start-end`.

If neither `LocationLabel` nor `headerFor` has any existing direct test, write a plain unit test extracting the string-building logic isn't necessary — add a minimal Compose/`BasePlatformTestCase` test calling them directly, matching whatever the nearest existing test in the same file does for the `POINT` case.

- [ ] **Step 2: Run tests to verify they fail**

Run: `./gradlew test`
Expected: FAIL on the new assertions only.

- [ ] **Step 3: Implement the `BLOCK` formatting in `LocationLabel` and `headerFor`**

- [ ] **Step 4: Run tests to verify they pass**

Run: `./gradlew test`
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add src/main/kotlin/ai/roticagas/justawhisper/ui/compose/NoteCard.kt \
  src/main/kotlin/ai/roticagas/justawhisper/capture/ui/WhisperPopup.kt
git commit -m "feat: show a BLOCK whisper's line range (not just its start line) in the tool window and popup header"
```

---

## Final verification

- [ ] Run `./gradlew test` (full Kotlin suite) and `cd ts/whisper-format && npm test` (TypeScript suite) one more time from a clean checkout of the branch; both green.
- [ ] Manually (per `superpowers:verification-before-completion`): select a multi-line block in a real file, open the Whisper popup (`⌘⌥⇧W`), click 🎙, speak, confirm the note is anchored to the block (tool window shows `file:start-end`), ghost text appears above the first line, and a gutter icon appears and is hoverable/clickable on both a `POINT` and a `BLOCK` note. Confirm `⌘⌥⇧V` no longer does anything (action removed).
