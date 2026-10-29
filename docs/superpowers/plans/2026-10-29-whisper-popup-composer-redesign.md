# Whisper Popup Composer Redesign Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Redesign `WhisperPopup`'s layout into a single composer box (multi-line text, attachment chips, a bottom toolbar) with minimal icon-based record-button states and a working (if single-entry) engine picker, so a later project can add a second STT engine without touching this layout again.

**Architecture:** Two small, independently-testable new units — an `SttEngine` model with a persisted "current selection" (plain Kotlin + `PropertiesComponent`, no UI) and a `MicButtonIcons` object providing the three minimal record-button icons (plain `javax.swing.Icon` implementations) — are built first, then consumed by a restructure of `WhisperPopup.kt`'s existing Swing layout. No new recording/transcription behavior; only how it's drawn and how an engine would be chosen later.

**Tech Stack:** Kotlin, Swing/AWT (`JButton`, `JLabel`, `JPanel`, `Icon`), IntelliJ Platform (`PropertiesComponent`, `JBPopupFactory`).

**Spec:** [docs/superpowers/specs/2026-10-29-whisper-popup-composer-redesign-design.md](../specs/2026-10-29-whisper-popup-composer-redesign-design.md)

## Global Constraints

- The text area stays multi-line, same widget kind and key handling as today (Shift+Enter inserts a newline, Enter saves, Ctrl/Cmd+V intercepts a clipboard image) — only what's drawn around it changes.
- The attach button keeps its exact current behavior (file-chooser, extension filter, image validation, chip add/remove) — only its position and glyph change.
- The record button's state machine (`PttState.IDLE`/`RECORDING`/`TRANSCRIBING`) and the model-install-prompt-on-idle-click behavior are unchanged — only its visual representation (icon instead of emoji text, background instead of plain button) changes.
- The recording-state background color is read from the IDE's current theme/accent at paint time — never a hardcoded color (explicitly rejected: red).
- This layout applies uniformly to both current callers of `WhisperPopup.show(...)` (`WhisperAction`, `NewFloatingWhisperAction`) — no caller-specific variation.
- The engine picker lists real data (`SttEngine.values()`) and persists a real selection now, even though exactly one engine exists today and selecting it has no effect on transcription yet (explicitly deferred to the follow-up Apple-Speech project).

## Review Focus

- Selecting an engine, then reopening the popup later (even a fresh `WhisperPopup.show()` call), must show the previously-selected engine's name, not reset to a default — a user who picks something expects it to stick.
- Clicking the record button while idle and no model is installed yet must still trigger the existing `ModelInstallPrompt.offer(...)` flow, not silently do nothing just because the button is now icon-based instead of text-based.
- With only one engine ever registered, opening the picker must show exactly that one entry and behave sanely (no empty list, no crash) — this is the only configuration that exists until the follow-up project ships.
- Attaching an image (via the relocated `+` button or Ctrl/Cmd+V) must still show its chip and remain removable — the layout move must not silently detach `imagesPanel`'s existing add/remove wiring.
- A corrupted or unrecognized persisted engine value (e.g. from a future downgrade, or a renamed/removed enum constant) must fall back to the default engine rather than crashing the popup on open.

---

## Task 1: `SttEngine` model and persisted selection

**Files:**
- Create: `src/main/kotlin/ai/roticagas/justawhisper/voice/stt/SttEngine.kt`
- Test: `src/test/kotlin/ai/roticagas/justawhisper/voice/stt/SttEngineTest.kt`

**Interfaces:**
- Produces: `enum class SttEngine(val displayName: String) { WHISPER_CPP("whisper.cpp") }` — exactly one case today; a follow-up project adds a second case, nothing else in this enum's shape changes.
- Produces: `object SttEngineSelection { fun current(): SttEngine; fun select(engine: SttEngine) }`.

- [ ] **Step 1: Write the failing tests**

```kotlin
class SttEngineTest {
    @Test fun `current defaults to WHISPER_CPP when nothing is persisted`() {
        PropertiesComponent.getInstance().unsetValue(SttEngineSelection.KEY)
        assertEquals(SttEngine.WHISPER_CPP, SttEngineSelection.current())
    }

    @Test fun `select persists the choice and current reads it back`() {
        SttEngineSelection.select(SttEngine.WHISPER_CPP)
        assertEquals(SttEngine.WHISPER_CPP, SttEngineSelection.current())
    }

    @Test fun `an unrecognized persisted value falls back to the default instead of throwing`() {
        PropertiesComponent.getInstance().setValue(SttEngineSelection.KEY, "SOME_FUTURE_REMOVED_ENGINE")
        assertEquals(SttEngine.WHISPER_CPP, SttEngineSelection.current())
    }
}
```

(`SttEngineSelection.KEY` is the `PropertiesComponent` key this object stores under — expose it as an `internal const val` so the test can reset/corrupt state directly, matching how this codebase already favors testing real behavior over mocks.)

- [ ] **Step 2: Run tests to verify they fail**

Run: `./gradlew test --tests "ai.roticagas.justawhisper.voice.stt.SttEngineTest"`
Expected: FAIL (`SttEngine`/`SttEngineSelection` don't exist yet)

- [ ] **Step 3: Implement `SttEngine` and `SttEngineSelection`**

`SttEngineSelection.current()` reads `PropertiesComponent.getInstance().getValue(KEY)`, maps it to an `SttEngine` via `SttEngine.entries.find { it.name == stored }`, and falls back to `SttEngine.WHISPER_CPP` when the stored value is null or matches no known constant. `select(engine)` calls `PropertiesComponent.getInstance().setValue(KEY, engine.name)`.

- [ ] **Step 4: Run tests to verify they pass**

Run: `./gradlew test --tests "ai.roticagas.justawhisper.voice.stt.SttEngineTest"`
Expected: PASS

- [ ] **Step 5: Run full test suite**

Run: `./gradlew test`
Expected: PASS

- [ ] **Step 6: Commit**

```bash
git add src/main/kotlin/ai/roticagas/justawhisper/voice/stt/SttEngine.kt \
  src/test/kotlin/ai/roticagas/justawhisper/voice/stt/SttEngineTest.kt
git commit -m "feat: add SttEngine model with a persisted current-engine selection"
```

---

## Task 2: Minimal record-button icons

**Files:**
- Create: `src/main/kotlin/ai/roticagas/justawhisper/capture/ui/RecordButtonIcons.kt`
- Test: `src/test/kotlin/ai/roticagas/justawhisper/capture/ui/RecordButtonIconsTest.kt`

**Interfaces:**
- Consumes: nothing from Task 1.
- Produces: `object MicButtonIcons { fun idle(): Icon; fun recording(): Icon; fun transcribing(): Icon }` — three distinct, non-null `javax.swing.Icon` instances, each with a positive `iconWidth`/`iconHeight`. `recording()`'s background color comes from a small internal `recordingAccentColor(): Color` helper that reads the IDE's current accent color at call time (exact platform API is this task's own call — e.g. whatever `JBColor`/`UIUtil`/`JBUI.CurrentTheme` method this project's IntelliJ Platform version exposes cleanly for "the current accent/focus color"), not a stored/cached value, so it reflects the active theme each time it's painted.

- [ ] **Step 1: Write the failing test**

```kotlin
class RecordButtonIconsTest {
    @Test fun `idle, recording, and transcribing are distinct non-null icons with positive size`() {
        val icons = listOf(MicButtonIcons.idle(), MicButtonIcons.recording(), MicButtonIcons.transcribing())
        icons.forEach {
            assertTrue(it.iconWidth > 0)
            assertTrue(it.iconHeight > 0)
        }
        assertEquals(3, icons.map { it::class }.toSet().size.coerceAtMost(3)) // at least distinguishable by type or identity
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew test --tests "ai.roticagas.justawhisper.capture.ui.RecordButtonIconsTest"`
Expected: FAIL (`MicButtonIcons` doesn't exist yet)

- [ ] **Step 3: Implement `MicButtonIcons`, three `Icon` implementations, and `recordingAccentColor()`**

Three small classes/objects implementing `javax.swing.Icon`'s `paintIcon`/`iconWidth`/`iconHeight`: an outline mic glyph (idle — a stroked shape, no filled background, using a neutral foreground color such as the platform's default icon/text color), a filled rounded-background square (recording — background painted with `recordingAccentColor()`, a white or foreground-colored square glyph centered on top), and a static spinner/ring glyph (transcribing — a simple stroked circle or ring; an animated icon is explicitly not required by the spec). Follow this codebase's existing custom-painting style (see `WhisperInlayManager.kt`'s `WhisperGhostRenderer` for the established pattern of a small class implementing a Swing/IntelliJ painting interface directly with `Graphics`/`Graphics2D` calls) rather than introducing a new paradigm.

- [ ] **Step 4: Run test to verify it passes**

Run: `./gradlew test --tests "ai.roticagas.justawhisper.capture.ui.RecordButtonIconsTest"`
Expected: PASS

- [ ] **Step 5: Run full test suite**

Run: `./gradlew test`
Expected: PASS

- [ ] **Step 6: Commit**

```bash
git add src/main/kotlin/ai/roticagas/justawhisper/capture/ui/RecordButtonIcons.kt \
  src/test/kotlin/ai/roticagas/justawhisper/capture/ui/RecordButtonIconsTest.kt
git commit -m "feat: add minimal icon-based record-button states (idle/recording/transcribing)"
```

---

## Task 3: Restructure `WhisperPopup`'s layout and wire up the engine picker

**Files:**
- Modify: `src/main/kotlin/ai/roticagas/justawhisper/capture/ui/WhisperPopup.kt`
- Modify: `src/main/kotlin/ai/roticagas/justawhisper/capture/ui/WhisperPopupKeyRouting.kt`
- Test: `src/test/kotlin/ai/roticagas/justawhisper/capture/ui/WhisperPopupKeyRoutingTest.kt`

**Interfaces:**
- Consumes: `SttEngine`, `SttEngineSelection.current()`/`.select(...)` (Task 1); `MicButtonIcons.idle()`/`.recording()`/`.transcribing()` (Task 2).
- Produces: `internal fun engineLabelText(engine: SttEngine): String` in `WhisperPopupKeyRouting.kt` — the exact string shown on the engine-picker row (e.g. `"whisper.cpp ⌄"`).

- [ ] **Step 1: Write the failing test**

```kotlin
// WhisperPopupKeyRoutingTest.kt — new test alongside the existing ones in this file
@Test
fun `engine label shows the engine's display name with a dropdown caret`() {
    assertEquals("whisper.cpp ⌄", engineLabelText(SttEngine.WHISPER_CPP))
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew test --tests "ai.roticagas.justawhisper.capture.ui.WhisperPopupKeyRoutingTest"`
Expected: FAIL (`engineLabelText` doesn't exist yet)

- [ ] **Step 3: Implement `engineLabelText` in `WhisperPopupKeyRouting.kt`**

One line: `internal fun engineLabelText(engine: SttEngine): String = "${engine.displayName} ⌄"`.

- [ ] **Step 4: Run test to verify it passes**

Run: `./gradlew test --tests "ai.roticagas.justawhisper.capture.ui.WhisperPopupKeyRoutingTest"`
Expected: PASS (this and all three pre-existing tests in the file)

- [ ] **Step 5: Restructure `WhisperPopup.show(...)`'s Swing layout**

Replace the current `headerRow` (label + `buttonsPanel` with mic/attach side by side) and the `root` `BorderLayout` assembly (`headerRow` NORTH / scrollpane CENTER / `imagesPanel` SOUTH) with:
- `headerRow`: unchanged — just `headerLabel` (`headerFor(target)`), no buttons on it anymore.
- A new bottom toolbar row containing, left to right: the `attachButton` (now icon-only, glyph relocated here) and a new clickable engine label (`JLabel`/`JButton`-styled, text from `engineLabelText(SttEngineSelection.current())`) on the left side of that row, and the `micButton` at the right edge of that same row.
- `micButton` stops using `.text = "🎙"/"⏹"/"⏳"` and instead sets `.icon = MicButtonIcons.idle()` / `.recording()` / `.transcribing()` in the existing `controller.state.collect { ... }` block (same three-way `when`, same `isEnabled` logic — only swap `.text =` for `.icon =`).
- `root`'s vertical order becomes: `headerRow` (NORTH) → a new container stacking, top to bottom, the text area's scroll pane, then `imagesPanel` (visible only when non-empty, same as today — no change to `refreshImages()`'s own logic), then the new bottom toolbar row (all three inside one bordered composer area, per the spec) — exact `JPanel`/layout-manager composition to achieve this nesting is your call, as long as the visual order and grouping match the spec.
- Engine label's click handler: `JBPopupFactory.getInstance().createListPopup(...)` (or the simplest `JBPopupFactory` list-popup API available) listing `SttEngine.entries.map { it.displayName }`, with the current selection indicated; choosing an entry calls `SttEngineSelection.select(...)` for the matching `SttEngine` and updates the label's displayed text via `engineLabelText(...)` — no other effect (the `transcribe` lambda passed to `PushToWhisperController` is unchanged by this task, per the spec's explicit deferral).

- [ ] **Step 6: Run full test suite**

Run: `./gradlew test`
Expected: PASS, including every pre-existing test in `WhisperPopupKeyRoutingTest.kt` (the three from before this task) and anything touching `CaptureTarget`/`WhisperCaptureService` (unaffected by this task).

- [ ] **Step 7: Manual verification** (per `superpowers:verification-before-completion` — this task's core deliverable is a Swing layout with no automated rendering test in this codebase's established convention)

Run the plugin (`./gradlew buildPlugin`, install, or `./gradlew runIde` if available) and open the popup via both "Whisper…" and "New Floating Whisper": confirm the header shows only the location, the composer box holds the text area with the bottom toolbar beneath it, attaching an image still shows a removable chip above the toolbar, the record button shows the outline mic / accent-colored stop square / spinner across its three states, clicking the engine label opens a one-entry list showing "whisper.cpp", and reopening the popup after any interaction still shows "whisper.cpp" (the only possible state, but confirms the read-back wiring runs). Also confirm, with no speech model downloaded yet, that clicking the idle record button still opens the existing model-install prompt (`ModelInstallPrompt.offer(...)`) exactly as it did before this task — this task must not have touched that click-handler branch, only the icon shown in each state.

- [ ] **Step 8: Commit**

```bash
git add src/main/kotlin/ai/roticagas/justawhisper/capture/ui/WhisperPopup.kt \
  src/main/kotlin/ai/roticagas/justawhisper/capture/ui/WhisperPopupKeyRouting.kt \
  src/test/kotlin/ai/roticagas/justawhisper/capture/ui/WhisperPopupKeyRoutingTest.kt
git commit -m "feat: restructure WhisperPopup into a composer box with a bottom toolbar and engine picker"
```

---

## Final verification

- [ ] Run `./gradlew test` (full suite) one more time from a clean checkout of the branch; green.
- [ ] Manually re-run Task 3 Step 7's checklist once more against the final merged state of all three tasks together (icons from Task 2 and persistence from Task 1 both exercised live in the popup, not just in isolation).
