# Voice Record Button + Discoverable Floating Whisper Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add a 🎙 record button to the Whisper popup (voice capture reviewable before save, instead of auto-save) and make Floating Whisper creation discoverable from the tool window (a title action that opens the full popup in floating mode), per the two UX gaps in roticagas/just-a-whisper-plugin#2.

**Architecture:** Both features reuse existing, already-tested machinery rather than building new pipelines. The record button wires a second `PushToWhisperController` instance (same class `PushToWhisperAction` already uses) into `WhisperPopup`, routing its `onResult` into the popup's existing `JBTextArea` instead of auto-saving. The model-install consent flow (`Messages.showYesNoDialog` + `Task.Backgroundable`) is extracted out of `PushToWhisperAction` into a small shared object so both callers use the identical flow. The floating-entry feature is a new `AnAction` (same shape as the existing `CopyFormatForAiAction`) that calls `WhisperPopup.show(...)` with a floating `CaptureTarget`, registered as a second tool-window title action, plus two copy edits (`ComposerBar` placeholder, `TimelineScreen` empty-state hint).

**Tech Stack:** Kotlin, IntelliJ Platform SDK (Swing `JBPopup`/`JBTextArea` for the popup; Jewel/Compose for the tool window), Kotlin coroutines, JUnit4 (`BasePlatformTestCase` for IDE-registration tests, plain JUnit for pure logic).

**Spec:** GitHub issue [roticagas/just-a-whisper-plugin#2](https://github.com/roticagas/just-a-whisper-plugin/issues/2) — no local spec file exists for this change; this plan treats the issue body verbatim as the spec. (That issue itself follows up on `roticagas/just-a-whisper-plugin#1`, which is out of scope here.)

## Global Constraints

- Reuse the existing `AudioCapture`, `SttClient` (app-level service), and `ModelManager`/`ModelCatalog` — do not build a second audio or STT pipeline (issue §1).
- The existing global push-to-talk shortcut (`PushToWhisperAction`, Ctrl/Cmd+Alt+Shift+V) must keep working unmodified outside the popup (issue, Acceptance Criteria).
- `CaptureTargetResolver`'s existing floating/point-in-code auto-detection must not change (issue, Acceptance Criteria).
- Emoji-glyph buttons only, no new icon asset files. `NewFloatingWhisperAction` is registered with no `icon` attribute (text-only title action) rather than guessing at an `AllIcons.*` constant that cannot be verified against the platform jar from this plan — an implementer with the IDE's icon browser open can add one later without touching any interface in this plan.
- New Swing (`WhisperPopup`) and Compose (`ComposerBar`, `TimelineScreen`) wiring follows this codebase's existing testing boundary: `WhisperPopup`, `PushToWhisperAction`, `ComposerBar`, and `CopyFormatForAiAction` have no unit tests today (pure Swing/Compose/dialog glue is verified by running the plugin sandbox, not by `BasePlatformTestCase`/JUnit). This plan does not invent a new boundary — only genuinely pure, extractable logic gets a unit test; everything else gets an explicit manual sandbox-verification step.
- `PushToWhisperController.press`/`release`/`cancel`/`deactivate` and its `PttState`/`PttOutcome` are already fully unit-tested (`PushToWhisperControllerTest`) — do not re-test the controller itself, only the new code that calls it.

## Review Focus

- **Model not installed, user declines the download dialog.** The 🎙 button's click handler must return to a clickable `IDLE`-equivalent state immediately — nothing should get stuck disabled or require closing/reopening the popup. (Task 1, manual verification step.)
- **Enter pressed while a recording is in progress.** Today's `save()` triggers on any Enter and closes the popup on success; if that fires while the mic is open (`RECORDING`/`TRANSCRIBING`), the popup closes with the controller never released, leaking an open microphone. Task 1 gates Enter-to-save on `PttState` via a pure, unit-tested routing function. (Task 1, `WhisperPopupKeyRoutingTest`.)
- **Esc pressed while a recording is in progress.** Must stop the recording, not immediately close the popup (issue §1 requirement). Routed through the same pure function as above. (Task 1, `WhisperPopupKeyRoutingTest`.)
- **Popup disposed by any path while the controller is not `IDLE`** (e.g., a future code path other than Esc/save ends up calling `popup.cancel()`). The mic and the popup's own coroutine scope must not leak. Task 1 adds a disposal listener that unconditionally cancels the controller and the scope. (Task 1, manual verification step — disposal listeners are IDE lifecycle plumbing, no existing test pattern for this in the codebase.)
- **The new floating-entry action is invoked with no file open / from a tool window with no editor context.** `WhisperPopup.show` must still open correctly with `editor = null` (it already supports this today for the existing auto-detected floating path; the new action just calls the same, unchanged `show` signature explicitly). (Task 2, `NewFloatingWhisperActionTest` + manual verification.)

---

### Task 1: 🎙 record button in WhisperPopup, with a shared model-install prompt

**Files:**
- Create: `src/main/kotlin/ai/roticagas/justawhisper/voice/ModelInstallPrompt.kt`
- Create: `src/main/kotlin/ai/roticagas/justawhisper/capture/ui/WhisperPopupKeyRouting.kt`
- Create: `src/test/kotlin/ai/roticagas/justawhisper/capture/ui/WhisperPopupKeyRoutingTest.kt`
- Modify: `src/main/kotlin/ai/roticagas/justawhisper/voice/PushToWhisperAction.kt` (use the extracted `ModelInstallPrompt`, behavior unchanged)
- Modify: `src/main/kotlin/ai/roticagas/justawhisper/capture/ui/WhisperPopup.kt` (add the 🎙 button, voice wiring, disposal listener, key-routing use)

**Interfaces:**
- Consumes: `PushToWhisperController` (existing, unchanged — constructor `(scope, clock, capture, transcribe, onResult)`, `state: StateFlow<PttState>`, `press(CaptureTarget)`, `release()`, `cancel()`), `AudioCapture()`, `ModelManager`/`ModelCatalog.DEFAULT`/`ModelCatalog.LANGUAGE`, `SttClient` (`ApplicationManager.getApplication().service()`), all exactly as `PushToWhisperAction` already uses them.
- Produces: `ModelInstallPrompt.offer(project: Project, modelManager: ModelManager, installInProgress: AtomicBoolean, readyMessage: String)` — Task 2 does not use this. `internal fun shouldSaveOnEnter(voiceState: PttState): Boolean` and `internal enum class EscAction { CANCEL_RECORDING, CLOSE_POPUP }` / `internal fun escActionFor(voiceState: PttState): EscAction` in `WhisperPopupKeyRouting.kt` — used only inside `WhisperPopup.kt` in this same task.

- [ ] **Step 1: Write the failing tests for the pure key-routing functions**

```kotlin
package ai.roticagas.justawhisper.capture.ui

import ai.roticagas.justawhisper.voice.PttState
import org.junit.Assert.assertEquals
import org.junit.Test

class WhisperPopupKeyRoutingTest {
    @Test
    fun `save on Enter allowed only when voice is idle`() {
        assertEquals(true, shouldSaveOnEnter(PttState.IDLE))
        assertEquals(false, shouldSaveOnEnter(PttState.RECORDING))
        assertEquals(false, shouldSaveOnEnter(PttState.TRANSCRIBING))
    }

    @Test
    fun `escape cancels recording first, only closes the popup when idle`() {
        assertEquals(EscAction.CLOSE_POPUP, escActionFor(PttState.IDLE))
        assertEquals(EscAction.CANCEL_RECORDING, escActionFor(PttState.RECORDING))
        assertEquals(EscAction.CANCEL_RECORDING, escActionFor(PttState.TRANSCRIBING))
    }
}
```

- [ ] **Step 2: Run the test to verify it fails**

Run: `./gradlew test --tests "ai.roticagas.justawhisper.capture.ui.WhisperPopupKeyRoutingTest"`
Expected: FAIL to compile — `shouldSaveOnEnter`, `escActionFor`, `EscAction` are not defined yet.

- [ ] **Step 3: Implement `WhisperPopupKeyRouting.kt`**

```kotlin
package ai.roticagas.justawhisper.capture.ui

import ai.roticagas.justawhisper.voice.PttState

internal fun shouldSaveOnEnter(voiceState: PttState): Boolean = voiceState == PttState.IDLE

internal enum class EscAction { CANCEL_RECORDING, CLOSE_POPUP }

internal fun escActionFor(voiceState: PttState): EscAction =
    if (voiceState == PttState.IDLE) EscAction.CLOSE_POPUP else EscAction.CANCEL_RECORDING
```

- [ ] **Step 4: Run the test to verify it passes**

Run: `./gradlew test --tests "ai.roticagas.justawhisper.capture.ui.WhisperPopupKeyRoutingTest"`
Expected: PASS, 2/2.

- [ ] **Step 5: Commit**

```bash
git add src/main/kotlin/ai/roticagas/justawhisper/capture/ui/WhisperPopupKeyRouting.kt src/test/kotlin/ai/roticagas/justawhisper/capture/ui/WhisperPopupKeyRoutingTest.kt
git commit -m "test: add pure key-routing rules for the Whisper popup's voice state"
```

- [ ] **Step 6: Extract `ModelInstallPrompt.offer` from `PushToWhisperAction.offerModelInstall`**

In `src/main/kotlin/ai/roticagas/justawhisper/voice/ModelInstallPrompt.kt`:

```kotlin
package ai.roticagas.justawhisper.voice

import ai.roticagas.justawhisper.voice.stt.ModelCatalog
import ai.roticagas.justawhisper.voice.stt.ModelManager
import com.intellij.notification.NotificationGroupManager
import com.intellij.notification.NotificationType
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.progress.ProgressIndicator
import com.intellij.openapi.progress.Task
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.Messages
import java.util.concurrent.atomic.AtomicBoolean

object ModelInstallPrompt {
    /** Same consent + download flow `PushToWhisperAction` originally owned; [readyMessage] is the
     * only thing that differs between callers. [installInProgress] is the caller's own guard —
     * each caller (the global shortcut, the popup's record button) owns one instance. */
    fun offer(project: Project, modelManager: ModelManager, installInProgress: AtomicBoolean, readyMessage: String) {
        // body: identical logic to the current PushToWhisperAction.offerModelInstall, parameterized
        // by readyMessage; keep the same CAS guard, Messages.showYesNoDialog copy, and
        // Task.Backgroundable progress/notify behavior verbatim.
    }
}
```

Move the body of `PushToWhisperAction.offerModelInstall` here verbatim (including its `notify` calls), replacing the hardcoded `"Speech model ready — hold the shortcut to try it."` string with the `readyMessage` parameter.

- [ ] **Step 7: Update `PushToWhisperAction` to call `ModelInstallPrompt.offer`**

Replace `PushToWhisperAction.offerModelInstall(project)` and its body with:

```kotlin
private fun offerModelInstall(project: Project) {
    ModelInstallPrompt.offer(project, modelManager, installInProgress, "Speech model ready — hold the shortcut to try it.")
}
```

(Keep `installInProgress` and `modelManager` fields as they are.) Delete the now-dead private `notify` duplication only if `ModelInstallPrompt` fully subsumes it — `PushToWhisperAction.notify` is still used elsewhere in the class (`handleResult`/`saveAndNotify`), so leave that one in place.

- [ ] **Step 8: Run the full suite to verify no regression**

Run: `./gradlew test`
Expected: PASS, same pass count as before this step (no behavior change — this is a pure extraction). If the count differs, treat it as the plan being wrong about "no behavior change" and use systematic-debugging before continuing.

- [ ] **Step 9: Commit**

```bash
git add src/main/kotlin/ai/roticagas/justawhisper/voice/ModelInstallPrompt.kt src/main/kotlin/ai/roticagas/justawhisper/voice/PushToWhisperAction.kt
git commit -m "refactor: extract ModelInstallPrompt so the popup's record button can reuse it"
```

- [ ] **Step 10: Add the 🎙 button and voice wiring to `WhisperPopup.kt`**

In `WhisperPopup.show(project, target, editor)`:

1. Add a per-popup `val installInProgress = AtomicBoolean(false)`, `val modelManager = ModelManager(ModelCatalog.modelsDir(), ModelManager.httpDownloader())`, and `val voiceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)`.
2. Construct `val controller = PushToWhisperController(voiceScope, { System.currentTimeMillis() }, AudioCapture(), { samples -> ApplicationManager.getApplication().service<SttClient>().transcribe(samples, ModelCatalog.LANGUAGE, "") }, { outcome, _ -> handleVoiceOutcome(outcome) })`. (No `PromptBuilder` identifier-priming here — out of scope for this task; it can be added later without touching this interface.)
3. Add `val micButton = JButton("🎙")` next to the existing `attachButton`; wrap both in a small `JPanel(FlowLayout(FlowLayout.RIGHT, 4, 0))` placed at `headerRow`'s `BorderLayout.EAST` (replacing the direct `headerRow.add(attachButton, BorderLayout.EAST)`).
4. `micButton`'s `ActionListener`: on `PttState.IDLE`, if `modelManager.installed(ModelCatalog.DEFAULT) == null`, call `ModelInstallPrompt.offer(project, modelManager, installInProgress, "Speech model ready — click 🎙 to try it.")` and return; otherwise `controller.press(target)`. On `PttState.RECORDING`, call `controller.release()`. On `PttState.TRANSCRIBING`, do nothing (click ignored).
5. Launch `voiceScope.launch { controller.state.collect { state -> ApplicationManager.getApplication().invokeLater { micButton.text = when (state) { PttState.IDLE -> "🎙"; PttState.RECORDING -> "⏹"; PttState.TRANSCRIBING -> "⏳" }; micButton.isEnabled = state != PttState.TRANSCRIBING } } }`.
6. `fun handleVoiceOutcome(outcome: PttOutcome)`, called off-EDT by the controller (mirrors `PushToWhisperAction.handleResult` — wrap every Swing mutation in `ApplicationManager.getApplication().invokeLater { ... }`):
   - `is PttOutcome.Text ->` if `saving` is true, drop it (popup is already closing); otherwise append (or set, if empty) `outcome.text` into `textArea.text` and call `textArea.requestFocusInWindow()`.
   - `is PttOutcome.Empty ->` show the same `NotificationGroupManager`/`"Didn't catch that"` notification `PushToWhisperAction` shows.
   - `is PttOutcome.TooShort, is PttOutcome.Cancelled ->` nothing (silent, matching `PushToWhisperAction`'s existing D21 behavior).
   - `is PttOutcome.Failed ->` show an error notification with `outcome.message`, same pattern as the popup's existing `save()` catch block.
7. In the existing `textArea`'s `KeyAdapter`, change the `VK_ENTER` (non-shift) branch to call `save()` only `if (shouldSaveOnEnter(controller.state.value))`; change the `VK_ESCAPE` branch to `when (escActionFor(controller.state.value)) { EscAction.CANCEL_RECORDING -> controller.cancel(); EscAction.CLOSE_POPUP -> popup.cancel() }`.
8. After `popup` is built, add `popup.addListener(object : JBPopupListener { override fun onClosed(event: LightweightWindowEvent) { controller.cancel(); voiceScope.cancel() } })` so the mic and the collector job are released however the popup closes.

- [ ] **Step 11: Run the full suite**

Run: `./gradlew test`
Expected: PASS (includes the new `WhisperPopupKeyRoutingTest`, plus no regressions elsewhere — `WhisperPopup.kt` itself still has no direct unit test, consistent with the existing testing boundary).

- [ ] **Step 12: Manual sandbox verification (covers this task's Review Focus items)**

Run: `./gradlew runIde`, then in the sandbox IDE open the Whisper popup (editor right-click → Whisper…) and check:
   - First use with no model installed: clicking 🎙 shows the download dialog; declining leaves 🎙 clickable again immediately.
   - After the model is installed, clicking 🎙 records, clicking again (or waiting) transcribes into the text area without closing the popup; the text is editable before pressing Enter to save.
   - Pressing Esc while `RECORDING`/`TRANSCRIBING` stops the recording and keeps the popup open; pressing Esc again (now idle) closes it.
   - Pressing Enter while recording does nothing; pressing Enter once idle (with non-blank text) saves and closes as before.
   - The original Ctrl/Cmd+Alt+Shift+V global push-to-talk shortcut still works outside the popup, unchanged.

Expected: all five behave as described above.

- [ ] **Step 13: Commit**

```bash
git add src/main/kotlin/ai/roticagas/justawhisper/capture/ui/WhisperPopup.kt
git commit -m "feat: add a 🎙 record button to the Whisper popup, reviewable before save"
```

---

### Task 2: Discoverable "New Floating Whisper" title action + copy updates

**Decision carried from the issue ("ตัดสินใจว่า `ComposerBar` เดิมควรคงไว้... ใส่เหตุผลไว้ใน PR"):** keep `ComposerBar`, don't collapse it into the new action. It's a zero-click-to-focus, text-only quick entry for a trivial floating thought; the new title action opens the full popup (image attach, 🎙 record) for anyone who needs those. Removing `ComposerBar` would regress the fast path to a slower one for the common case. Carry this sentence into the Task 2 commit/PR description, per the issue's own request.

**Files:**
- Create: `src/main/kotlin/ai/roticagas/justawhisper/capture/NewFloatingWhisperAction.kt`
- Create: `src/test/kotlin/ai/roticagas/justawhisper/capture/NewFloatingWhisperActionTest.kt`
- Modify: `src/main/resources/META-INF/plugin.xml` (register the new action)
- Modify: `src/main/kotlin/ai/roticagas/justawhisper/ui/JustAWhisperToolWindowFactory.kt` (add it as a second title action)
- Modify: `src/main/kotlin/ai/roticagas/justawhisper/ui/compose/ComposerBar.kt` (placeholder copy)
- Modify: `src/main/kotlin/ai/roticagas/justawhisper/ui/compose/TimelineScreen.kt` (empty-state copy)

**Interfaces:**
- Consumes: `WhisperPopup.show(project: Project, target: CaptureTarget, editor: Editor?)` — existing, unchanged signature (true whether or not Task 1 has run; Task 1 only changes what happens *inside* the popup, not how it's opened). `CaptureTarget(where, document, line1)` — existing.
- Produces: action id `"JustAWhisper.FloatingWhisper"` / class `NewFloatingWhisperAction` — not consumed elsewhere in this plan.

- [ ] **Step 1: Write the failing registration test**

```kotlin
package ai.roticagas.justawhisper.capture

import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.testFramework.fixtures.BasePlatformTestCase

class NewFloatingWhisperActionTest : BasePlatformTestCase() {
    fun testActionIsRegistered() {
        val action = ActionManager.getInstance().getAction("JustAWhisper.FloatingWhisper")
        assertNotNull(action)
        assertTrue(action is NewFloatingWhisperAction)
    }
}
```

- [ ] **Step 2: Run the test to verify it fails**

Run: `./gradlew test --tests "ai.roticagas.justawhisper.capture.NewFloatingWhisperActionTest"`
Expected: FAIL — `getAction(...)` returns `null` (action not registered yet) or the class doesn't exist.

- [ ] **Step 3: Implement `NewFloatingWhisperAction`**

```kotlin
package ai.roticagas.justawhisper.capture

import ai.roticagas.justawhisper.capture.ui.WhisperPopup
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.project.DumbAwareAction

class NewFloatingWhisperAction : DumbAwareAction() {
    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        WhisperPopup.show(project, CaptureTarget(where = null, document = null, line1 = null), editor = null)
    }

    override fun update(e: AnActionEvent) {
        e.presentation.isEnabledAndVisible = e.project != null
    }

    override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT
}
```

Register it in `plugin.xml`, inside the existing `<actions>` block, next to `JustAWhisper.CopyFormatForAi`:

```xml
<action id="JustAWhisper.FloatingWhisper" class="ai.roticagas.justawhisper.capture.NewFloatingWhisperAction"
        text="New Floating Whisper"/>
```

- [ ] **Step 4: Run the test to verify it passes**

Run: `./gradlew test --tests "ai.roticagas.justawhisper.capture.NewFloatingWhisperActionTest"`
Expected: PASS, 1/1.

- [ ] **Step 5: Commit**

```bash
git add src/main/kotlin/ai/roticagas/justawhisper/capture/NewFloatingWhisperAction.kt src/test/kotlin/ai/roticagas/justawhisper/capture/NewFloatingWhisperActionTest.kt src/main/resources/META-INF/plugin.xml
git commit -m "feat: add New Floating Whisper action that opens the popup in floating mode"
```

- [ ] **Step 6: Wire it as a second tool-window title action**

In `JustAWhisperToolWindowFactory.init`:

```kotlin
override fun init(toolWindow: ToolWindow) {
    val actionManager = ActionManager.getInstance()
    val titleActions = listOfNotNull(
        actionManager.getAction("JustAWhisper.FloatingWhisper"),
        actionManager.getAction("JustAWhisper.CopyFormatForAi"),
    )
    toolWindow.setTitleActions(titleActions)
}
```

- [ ] **Step 7: Update `ComposerBar`'s placeholder copy**

In `ComposerBar.kt`, change `placeholder = { Text("Whisper a thought…") }` to `placeholder = { Text("☁ Floating whisper…") }` — the ☁ matches the glyph `WhisperPopup.headerFor` already uses for a floating target, so the same visual vocabulary now appears in both places.

- [ ] **Step 8: Update `TimelineScreen`'s empty-state hint**

In `TimelineScreen.kt`, change:

```kotlin
Text("No whispers yet — press $shortcut in the editor.")
```

to:

```kotlin
Text("No whispers yet — press $shortcut in the editor, or type below for a floating whisper.")
```

- [ ] **Step 9: Run the full suite**

Run: `./gradlew test`
Expected: PASS, including the new `NewFloatingWhisperActionTest`, no regressions.

- [ ] **Step 10: Manual sandbox verification**

Run: `./gradlew runIde`, open the Just A Whisper tool window, and check:
   - A second title-bar action (next to "Copy Whisper Instructions for AI") opens the Whisper popup with the "☁ Floating" header, with no file/line attached, even when no editor is open.
   - The bottom composer bar now reads "☁ Floating whisper…".
   - With an empty timeline, the hint mentions both the editor shortcut and the composer bar below.

Expected: all three behave as described above.

- [ ] **Step 11: Commit**

```bash
git add src/main/kotlin/ai/roticagas/justawhisper/ui/JustAWhisperToolWindowFactory.kt src/main/kotlin/ai/roticagas/justawhisper/ui/compose/ComposerBar.kt src/main/kotlin/ai/roticagas/justawhisper/ui/compose/TimelineScreen.kt
git commit -m "feat: surface the floating-whisper title action and clarify composer/empty-state copy"
```
