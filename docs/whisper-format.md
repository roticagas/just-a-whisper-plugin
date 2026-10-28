<!-- whisper-format v2 -->
# Just A Whisper — note format (v1)

## 1. Location

Notes live in **`.whisper/whispers.jsonl`**, relative to the project root. The file holds one
JSON object per line (JSON Lines / `.jsonl`): no surrounding array, no trailing comma, one record
per line.

## 2. Writing rules for AI tools

- **Append exactly one line, terminated by `\n`, in a single write.** For example:
  ```bash
  printf '%s\n' '<json>' >> .whisper/whispers.jsonl
  ```
- **Never rewrite, reorder, or delete existing lines.** Other tools (and humans) may be reading or
  appending to this file too; only ever append.
- If `.whisper/` doesn't exist yet, create it, then add `/.whisper/` to `.git/info/exclude` (not
  `.gitignore` — these notes are local to your checkout, not something to commit).

## 3. Fields

| Field | Required | Notes |
|---|---|---|
| `v` | yes | Schema version. Always `1`. |
| `id` | yes | See §4. |
| `kind` | yes | `"human"`, `"system"`, or `"machine"` (use `"machine"`). |
| `anchorType` | yes | `"point"`, `"block"`, or `"floating"`. See §6. |
| `what` | yes | The note text (Markdown subset, §7). |
| `when` | yes | ISO-8601 timestamp with offset. See §5. |
| `where` | point and block | Omit entirely for a floating note. See §6. |
| `who` | yes | Your agent name, e.g. `claude-code`. Must be non-blank. |
| `how` | no | Omit it for machine notes — there's no keyboard/voice/search action behind one. |
| `why` | no | A short reason, if you have one. |
| `attachments` | no | See §8. Omit, or `[]`, if there are none. |

## 4. ID

Format: `w-yyyyMMdd-HHmmss-xxx`, where `xxx` is 3 random lowercase base36 characters (`[a-z0-9]`).
Use the current local time. If you can't guarantee uniqueness, add a few more random characters —
just keep the `w-` prefix and stay within `[A-Za-z0-9._-]{1,64}`.

## 5. Timestamp

`when` is ISO-8601 with a UTC offset, e.g. `2026-10-25T09:15:00+07:00`. Use the time you're writing
the note, not the time of the code you're describing.

## 6. Anchoring

A **point** note needs a `where` object:
- `filePath` — project-relative, `/`-separated (never absolute, never containing `..`).
- `originalLine` — the 1-based line number in the *current working-tree file* that the note is
  about.
- `lineContentSnapshot` — that line's exact text, as it reads right now.
- `baseCommit` — optional; `git rev-parse HEAD` if you want to pin this to a specific commit.

A **block** note is about a range of lines (e.g. a whole `if`/`try` block or a few statements
together). Its `where` has every point field above — describing the range's *first* line — plus:
- `endLine` — required; the 1-based line number of the range's *last* line, in the same
  working-tree file. Must be `>= originalLine`.
- `endLineContentSnapshot` — required; that last line's exact text, as it reads right now.
- `baseEndLine` — optional; the last line's number in `baseCommit`. The plugin fills this in itself
  (alongside the start line's equivalent) — you can omit it.

A **floating** note omits `where` entirely — use this for anything not tied to a line or range (a
review summary, a cross-cutting observation).

## 7. Text (`what`)

`what` uses a small Markdown subset: bold/italic, inline code, fenced or indented code blocks,
bullet/ordered lists, and links. Anything else renders as plain text. Wrap identifiers and other
code-like tokens in backticks.

## 8. Attachments

Omit `attachments`, or set it to `[]`, if you have none. If you do write files, they must live
under `.whisper/attachments/` and be referenced as `attachments/<name>.<ext>` with
`<ext>` one of `png`, `jpg`, `jpeg`, `gif`, `bmp`. Never reference a path outside
`.whisper/attachments/`.

## 9. Invalid lines are silently ignored — validate before writing

A line that doesn't parse, or parses but fails validation (blank `what`/`who`, a bad `when`, a
`where` that breaks the rules above, a duplicate `id`, an attachment path outside
`.whisper/attachments/`, …), is kept on disk but never shown and never reported back to you. There
is no error you'll see — so get the shape right the first time.

## 10. Examples

```jsonl
{"v":1,"id":"w-20261025-091500-f3n","kind":"machine","anchorType":"point","what":"`TokenService.refresh` retries without backoff; could hammer the auth endpoint on an outage","when":"2026-10-25T09:15:00+07:00","where":{"filePath":"src/main/kotlin/auth/TokenService.kt","originalLine":82,"lineContentSnapshot":"    while (true) { refresh() }"},"who":"claude-code","attachments":[]}
{"v":1,"id":"w-20261025-091515-k2d","kind":"machine","anchorType":"block","what":"This retry loop has no upper bound on attempts","when":"2026-10-25T09:15:15+07:00","where":{"filePath":"src/main/kotlin/auth/TokenService.kt","originalLine":80,"lineContentSnapshot":"    try {","endLine":84,"endLineContentSnapshot":"    }"},"who":"claude-code","attachments":[]}
{"v":1,"id":"w-20261025-091530-g8p","kind":"machine","anchorType":"floating","what":"Reviewed the whole auth module; no other TODOs found","when":"2026-10-25T09:15:30+07:00","who":"claude-code","attachments":[]}
```
