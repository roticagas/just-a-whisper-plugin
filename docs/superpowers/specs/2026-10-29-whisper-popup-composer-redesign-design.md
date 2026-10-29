# Whisper popup composer redesign — design

## Status: design, not yet planned or built

## Intent / why

`WhisperPopup` (the window opened by "Whisper…" and "New Floating Whisper")
currently puts its 🎙 record and 📎 attach buttons in the header row, next
to the file/line label — a single row doing two unrelated jobs (identify
the note's location, and host every action button).

This redesign gives each job its own row, in a layout closer to familiar
chat composers (Claude's input box, Antigravity's, etc.): a header that
only shows location, a single-line input with an attach button as its
left-edge prefix and a record button as its right-edge suffix, and a
second row underneath for picking which speech-to-text engine will be
used to transcribe.

That second row exists because of a near-term need, not a cosmetic
preference: a separate, planned project adds Apple's on-device Speech
framework as a second transcription engine (macOS-only, alongside the
existing cross-platform whisper.cpp). Users need a visible, one-click way
to choose between engines without opening a Settings page — this design
builds that picker's *shell* now, wired to a single engine
(`whisper.cpp`), so the follow-up project only has to add a second engine
and a second entry, not touch this layout again.

## Goals

- Redesign `WhisperPopup`'s layout into one bordered composer box with
  three zones, below the unchanged header:
  1. **Header**: unchanged — `📍 fileName:line` / `📍 fileName:start-end` /
     `☁ Floating`, exactly as it is today.
  2. **Text area**: today's multi-line note-editing widget, unchanged in
     kind and behavior — still multi-line (Shift+Enter inserts a newline,
     Enter saves, Ctrl/Cmd+V still intercepts an image from the
     clipboard), still the same `JBTextArea`-style widget. This is NOT
     collapsed to a single-line field; only the buttons move, as follows.
  3. **Bottom toolbar row**: a single-line-height row docked to the
     bottom of the *same* bordered box, below the text area — left to
     right: a `+` attach button (today's 📎, same file-chooser behavior,
     just relocated) and, to its right on the same row, the engine name
     with a dropdown affordance (e.g. `whisper.cpp ⌄`); then, at the
     right edge of that row, the record button. Clicking the engine name
     opens a selector; for this project, that selector lists exactly one
     engine (`whisper.cpp`) and selecting it is a no-op. The row and its
     click target exist and work end-to-end now, so the follow-up
     project only adds a second list entry and a real switch.
  4. **Attachment chips**: today's row of 🖼/× image chips
     (`imagesPanel`) keeps its current behavior (add via `+`, remove via
     ×) and moves to sit between the text area and the bottom toolbar
     row, inside the same bordered box — visible only when at least one
     image is attached, exactly as today. (Settled here as the obvious
     placement given the rest of the layout; not asked back to the
     document's author — see note at the end of this document.)
- Replace the record button's current text-changing states (`🎙`/`⏹`/`⏳`)
  with icon-based ones that read as *minimal*, not emoji, matching the
  rest of the redesigned composer:
  - **Idle**: a thin outline mic glyph, no background.
  - **Recording**: the glyph becomes a filled stop square, on a rounded
    background painted in the current IntelliJ theme's accent color (not
    a hardcoded color) — click again to stop, same as today's toggle.
  - **Transcribing**: a spinner, button disabled (matches today's
    "ignore clicks while transcribing" behavior).
- The attach (`+`) button keeps its exact current behavior (opens the
  same image file-chooser); only its position and icon glyph change.
- This layout change applies everywhere `WhisperPopup.show(...)` is
  called — today that's `WhisperAction` and `NewFloatingWhisperAction` —
  with no special-casing between them.

## Non-goals

- **Apple Speech itself.** This project adds no second engine, no native
  helper process, no new permission prompts. It only builds the picker
  *shell* a second engine will plug into later.
- **A Settings/Preferences page.** The explicit point of this picker is
  that it's reachable without one.
- **Changing what "engine" means for the hold-to-record flow** — there is
  no separate hold-to-record flow left in this plugin (removed in an
  earlier branch); `WhisperPopup`'s composer is the only recording
  surface, so there's nothing else to update.

## Anti-goals

- Don't regress the attach button's behavior (file type filter, image
  validation, chip removal) — only its position and glyph change.
- Don't regress multi-line note editing: Shift+Enter still inserts a
  newline, Enter still saves, Ctrl/Cmd+V still intercepts a clipboard
  image before falling through to normal paste. The text area's widget
  kind and key handling are unchanged; only what sits below it changes.
- Don't regress the record button's existing state machine
  (`PttState.IDLE`/`RECORDING`/`TRANSCRIBING`, the model-install prompt
  when no model is downloaded, disabled-while-transcribing) — only its
  visual representation changes.
- Don't hardcode a color for the recording state; it must come from the
  IDE's current color scheme/theme so it adapts across Light/Dark/Darcula
  and any custom theme, the same way `NoteCard.kt`'s existing accent bar
  already pulls `JewelTheme.globalColors.outlines.focused` rather than a
  literal color.

## Constraints

- `WhisperPopup` is built with plain Swing/AWT (`JButton`, `JBTextArea`,
  `JBPopup`), not Compose/Jewel — this redesign stays in that same
  toolkit; it is not a rewrite onto Compose.
- The engine-picker's data model (what engines exist, which one is
  selected) must be designed so that adding a second engine later is
  additive — a new list entry and a new case in whatever reads "the
  selected engine," not a restructure of this project's code.

## Decided (as decided in conversation, not left to the builder)

- Three-row layout: header (unchanged) / single-line composer (attach
  prefix, text, record suffix) / engine-picker row beneath the composer,
  all within the same popup.
- The engine-picker is clickable and shows a real (if single-entry) list
  now, not a static label — so no further layout change is needed when a
  second engine is added.
- The attach button keeps its current behavior; only position/glyph
  change.
- Record button becomes icon-based and minimal: outline mic (idle) →
  filled stop square (recording) → spinner (transcribing).
- Recording state's background color comes from the IDE's accent color at
  runtime, not a fixed value (explicitly rejected: red).
- This layout applies uniformly to both of `WhisperPopup`'s current
  callers; no caller-specific variation.

## Left to the builder

- **Exact Swing composition** for the single-line composer row (e.g.
  whether the attach/record buttons are small borderless `JButton`s with
  custom icons inside a `JPanel` using `BorderLayout`/`FlowLayout`, or a
  different combination) — whatever reproduces the agreed visual
  structure cleanly in Swing/AWT and matches existing code style in this
  file.
- **Icon assets** for the outline-mic, filled-stop-square, and spinner
  states — hand-drawn `Icon`/`Graphics2D` painting (consistent with how
  this file already paints things like the accent bar), existing
  `AllIcons.*` constants if a good enough match exists, or small bundled
  SVGs — builder's call, as long as they read as "minimal line icons," not
  emoji.
- **Where the accent color is read from** — `JBColor`/`UIUtil` methods
  that expose the platform's current accent (several exist across
  IntelliJ Platform versions); pick whichever this project's platform
  dependency version actually exposes cleanly, following the same
  "don't hardcode" principle `NoteCard.kt` already demonstrates elsewhere
  in this codebase for a different accent use.
- **Engine data model and storage.** A minimal `enum`/`sealed` type for
  "known engines" (today: just `WhisperCpp`), a place to persist "the
  currently selected engine" (e.g. `PropertiesComponent`, applied at
  `ApplicationManager` scope matching how model installs are tracked
  elsewhere in this plugin) and a function that returns the list of
  engines to show in the picker. Must be designed so the follow-up
  Apple-Speech project adds one case and one list entry, not a rewrite.
  Since `WhisperPopup`'s `transcribe` lambda already comes from
  `ApplicationManager.getApplication().service<SttClient>()`, the
  simplest shape may be: the picker's selection doesn't change
  `transcribe` at all yet (there's only one engine to transcribe with),
  it just needs to *exist*, read correctly, and persist — the actual
  "switch which engine `transcribe` calls" plumbing is this project's
  only functionally inert piece, explicitly deferred to the Apple-Speech
  project, and should be structured so that project's job is "make the
  picker's selection matter," not "add the picker."
- **Engine-picker's click target UI** — a small popup menu (e.g.
  `JBPopupFactory`'s list popup, matching patterns already used elsewhere
  for popups in this codebase) listing engine names, current one
  indicated; exact look is the builder's call as long as it reads like a
  simple one-item-today, extensible-later list, not a full dialog.
- **Spinner animation** for the transcribing state — whether it's a real
  animated icon (e.g. `AnimatedIcon.Default`) or a static spinner glyph;
  either satisfies "reads as a spinner, button disabled."

## Calls made after the builder check

A fresh reviewer read this document as a builder would, before it was
shown to the document's author, and found two gaps. Neither needed the
author's input to resolve:

- **Multi-line text editing was ambiguously worded** in an earlier draft
  (it read as if the whole composer, including the text area, collapsed
  to one line). That was a drafting error, not an open design question —
  the approved mockups only ever moved the *buttons* into a bottom row;
  the text area itself stays the multi-line widget it is today. Fixed
  directly in the Goals/Anti-goals sections above.
- **Where the attachment-image chips (`imagesPanel`) go** was never
  addressed by the original draft. Settled as: between the text area and
  the bottom toolbar row, inside the same bordered box, visible only when
  an image is attached — the natural placement given everything else
  decided here, not something that changes what gets built either way.
