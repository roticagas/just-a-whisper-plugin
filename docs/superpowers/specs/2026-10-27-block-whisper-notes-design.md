# Block-scoped Whisper notes — design

## Status: design, not yet planned or built

## Intent / why

Every Whisper note with a code location anchors to exactly one line
(`AnchorType.POINT`) today — `AnchorType.FLOATING` already exists
separately, for notes with no code location at all; this design doesn't
touch it.
In practice, a user dictating a note is often describing more than one
line — a whole `if`/`try` block, or several statements together — and has
to select that range in the editor before recording even though the note
ends up pinned to just the caret's line.

That mismatch also hurts transcription accuracy: the STT identifier-biasing
prompt (`PromptBuilder`, D22) always scans a fixed ±100-line window around
the caret, regardless of what the user actually selected. For a long or
identifier-dense selection, that window can miss the identifiers that
matter or dilute the prompt with irrelevant ones from neighboring code —
part of why whisper.cpp (forced into Thai, see `docs/decisions/stt-engine.md`)
sometimes transliterates relevant English identifiers into Thai script
instead of keeping them in Latin.

This design adds a second anchor type, `BLOCK`, built from the user's
active editor selection, and scopes the identifier-biasing prompt to that
selection when it's used.

## Goals

- A Whisper note can be anchored to a line range (`BLOCK`), not just a
  single line (`POINT`), captured from the editor's active text selection
  at the moment recording starts.
- A `BLOCK` anchor tracks its range across edits and git history the same
  way `POINT` does today — it can tell whether the range shrank, grew, or
  was deleted entirely, reusing the existing anchor-resolution machinery
  (`LiveAnchorRegistry`, `GitAwareAnchorResolver`, `AnchorService`,
  `SnapshotAnchorResolver`) rather than building a parallel system.
- When recording through the mic button with an active selection, the STT
  identifier-biasing prompt is built from identifiers found within the
  selected line range only — not the existing ±100-line window — capped at
  **50 identifiers** (same cap `PromptBuilder.identifiers` already uses for
  the point case).
- Display:
  - `POINT` notes are unchanged (ghost text after the line, as today) and
    additionally get a hoverable **gutter icon** on that line — a second,
    always-visible way to notice and open the note, not a replacement for
    the inline text.
  - `BLOCK` notes render as their own ghost-text line **above** the
    block's first line, plus the same gutter icon on that first line.
  - Gutter icon behavior (both anchor types): hover shows the full note
    text in a tooltip; click opens the "Just A Whisper" tool window to
    that note — the same affordance the existing inline ghost text already
    has on click, just reachable from the gutter too.
  - Outside the editor — the tool window's timeline (`NoteCard.kt`) and
    the compose popup's header (`WhisperPopup.headerFor`) — a `BLOCK`
    note's location reads `file:startLine-endLine` instead of the
    existing single-line `file:line`, extending (not replacing) the
    current format; `POINT`/`FLOATING` are unchanged. The existing
    shift-arrow (`origLine→newLine`) and strikethrough-when-deleted
    conventions extend the same way to a range. (Settled here as the
    obvious extension of the existing one-line convention — not asked
    back to the document's author.)

## Non-goals

- **No "method" scope.** Only `POINT` (caret line) and `BLOCK` (editor
  selection) exist. Detecting an enclosing function/method (via PSI or
  the platform's `BreadcrumbsProvider` extension point) was considered and
  explicitly dropped — selection is simpler, needs no per-language
  integration, and matches how the user already works (select, then
  record).
- **Branding / "doesn't look like a Whisper note" fix.** Raised during
  design, explicitly deferred — it's a color/icon question for later
  branding work, unrelated to this feature.

## Anti-goals

- Don't regress `POINT` notes in any way — existing behavior, existing
  stored data, and existing tests must keep working unchanged.
- Don't make `BLOCK` tracking a second, divergent implementation of
  git-aware line resolution. If `GitAwareAnchorResolver`'s single-line
  logic can be reused twice (once per boundary) instead of duplicated,
  prefer that.

## Constraints

- Must stay language-agnostic / cross-platform (no per-language PSI
  dependency) — this is why "method" scope was cut.
- `Where` is persisted as JSONL (`WhisperStore`/`WhisperJsonl`) and must
  stay backward-compatible: existing stored `POINT` whispers have no
  concept of an end line, so any new field is optional/nullable with a
  default, same pattern `baseLine` already follows.
- `WhisperFullParams.initialPrompt` has a limited effective size
  (whisper.cpp's prompt token budget) — the 50-identifier cap exists to
  protect that budget, same reasoning as the existing `PromptBuilder` cap.

## Decided (as decided in conversation, not left to the builder)

- `AnchorType.BLOCK`'s range comes **only** from `editor.selectionModel`'s
  active selection at capture time (start line, end line). No other way
  to create a block anchor.
- Identifier cap for the block-scoped prompt: **50**, matching the
  existing `PromptBuilder.identifiers(max = 50)` default for `POINT`.
- Display placement:
  - `POINT`: unchanged inline end-of-line ghost text, **plus** a new
    gutter icon on the same line.
  - `BLOCK`: a ghost-text line **above** the first line of the block,
    **plus** a gutter icon on that first line.
- Gutter icon hover = tooltip with full note text; click = open the tool
  window to that note. (Proposed by the author of this document as the
  obvious default, matching the existing inline ghost text's click
  behavior; not pushed back on.)

## Related simplification: one recording entry point, not two

`CaptureTargetResolver` is shared by three actions — `WhisperAction`
(`⌘⌥⇧W`, opens `WhisperPopup`), `NewFloatingWhisperAction` (also opens
`WhisperPopup`, with no editor/selection), and `voice/PushToWhisperAction`
(`⌘⌥⇧V`, a *separate* global hold-to-record-and-auto-transcribe flow with
its own `PushToWhisperController`/`AudioCapture` wiring and its own,
independently-computed STT prompt — a hard-coded ±100-line window,
`PushToWhisperAction.kt` lines 74-77). Once `CaptureTargetResolver`
detects a selection, all three would start producing `BLOCK` anchors —
but only `WhisperPopup`'s own mic-button prompt was in scope for the
block-scoped-prompt fix, which would leave `PushToWhisperAction` creating
`BLOCK` whispers with the old, unscoped prompt: the exact problem this
design exists to fix, just not for that entry point.

Rather than fixing both call sites, **`PushToWhisperAction` (the `⌘⌥⇧V`
shortcut and its standalone hold-to-record-and-auto-transcribe behavior)
is removed entirely** — including its `plugin.xml` action registration
and its `IdeEventQueue`-based key-release dispatcher. `WhisperAction`
(`⌘⌥⇧W`) becomes the only recording entry point; it already opens
`WhisperPopup`, whose 🎙 button (click to start, click to stop) is the
only place recording happens. This isn't just a workaround for the
prompt-scope question — it was an explicit call to not maintain two
separate recording code paths/shortcuts, and the shortcut had never
reliably worked for the author in practice anyway (its
`IdeEventQueue`-based key-release detection is the suspected cause,
though this wasn't root-caused before the decision to remove it). `PushToWhisperController` and
`AudioCapture` themselves are unaffected (still used by `WhisperPopup`'s
own instance); only the `PushToWhisperAction` class, its action
registration, and its key-dispatcher scaffolding go away.

**Consequence accepted knowingly:** this removes genuine hands-free
hold-key-and-release dictation from the plugin — recording now always
requires opening the popup and clicking the mic button, not just holding
a shortcut. That trade-off was made explicitly in favor of a single,
simpler recording path.

With this change there is exactly one place that builds an STT prompt for
a code-anchored whisper (`WhisperPopup`), so the block-scoped-prompt fix
only ever needs to touch that one call site — no second call site, no
asymmetry between entry points.

## Left to the builder

- **`Where`/`Whisper` schema change** for storing a block's second
  boundary (end line, end-line content snapshot, base end line) —
  nullable/optional, present only when `anchorType == BLOCK`. Needs a
  migration-safe `WhisperJsonl`/`WhisperValidator` update and schema
  fixture update (see `storage/SchemaFixturesTest.kt`).
- **Tracking mechanism**: recommend a single `RangeMarker` spanning the
  whole block (start of first line to end of last line) rather than two
  separate markers — `RangeMarker` already adjusts both ends as the
  surrounding text is edited, which gives "did the block shrink/grow"
  detection for free, the same way `LiveAnchorRegistry`'s existing
  single-line marker does today. Full collapse (all lines deleted) reuses
  the existing `LiveLine.Gone` semantics, generalized to a range.
- **`GitAwareAnchorResolver` extension** to resolve a range through git
  history instead of one line. The existing single-line resolution
  (`baseLine` → `headLine` → working-copy line, via `HunkCache`/
  `LineDiffer`) likely runs once per boundary (start and end
  independently) rather than needing new diff logic — but confirm the
  two results stay consistent (e.g., start should never resolve past end)
  and decide what `AnchorStatus` means for a block whose two boundaries
  shifted by different amounts.
- **Prompt scanning for `BLOCK`**: reuse `PromptBuilder.identifiers`'s
  existing regex/ranking logic, but bounded by the selection's actual
  start/end line instead of a ±100-line radius. Where this plugs into
  `WhisperPopup`'s mic button (which currently computes its prompt once,
  at popup-open time, from the caret line) needs to instead branch on
  whether there's an active selection.
- **Rendering**: exact `Inlay` APIs — a block inlay via
  `addBlockElement(offset, /* above */ true, renderer)` placed before the
  block's first line for the "above" ghost text, and a gutter icon
  (`LineMarkerProvider` or per-editor gutter icon renderer) for both
  anchor types. Icon asset is whatever's already available in
  `JustAWhisperIcons`, or a new one if nothing fits.
- **`CaptureTarget`/`CaptureTargetResolver`**: detect
  `editor.selectionModel.hasSelection()` and build a `BLOCK` target
  (start/end line) instead of `POINT` when present; decide what happens
  if the selection is a single line (treat as `POINT`, or as a
  degenerate `BLOCK`? — builder's call, `POINT` is simpler and loses
  nothing).
