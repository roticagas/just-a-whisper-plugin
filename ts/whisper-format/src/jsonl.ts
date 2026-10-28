import type { JsonlDocument, JsonlEntry, Whisper } from "./types.js";
import { isBlank, isValid, normalizeWhisper } from "./validate.js";

function tryParse(line: string): unknown {
  try {
    return JSON.parse(line) as unknown;
  } catch {
    return PARSE_FAILED;
  }
}
const PARSE_FAILED = Symbol("parse-failed");

function classify(line: string, seenIds: Set<string>): JsonlEntry {
  const parsed = tryParse(line);
  if (parsed !== PARSE_FAILED && isValid(parsed, seenIds)) {
    return { kind: "parsed", whisper: normalizeWhisper(parsed as Record<string, unknown>) };
  }
  return { kind: "raw", line };
}

/**
 * D25/D26: the same Raw and pending-tail rules as the Kotlin `WhisperJsonl.decode`. When the text
 * doesn't end with `\n`, its last "line" is a candidate pending tail: if it decodes to a valid,
 * not-yet-seen whisper it's parsed normally; otherwise it's held out as `pendingTail` — not an
 * entry, never shown, never Raw (a write still in progress, most likely).
 */
export function decode(text: string): JsonlDocument {
  const seenIds = new Set<string>();
  const unterminated = text.length > 0 && !text.endsWith("\n");
  const allLines = text.split("\n");
  const completeLines = unterminated ? allLines.slice(0, -1) : allLines;
  const tailCandidate = unterminated ? allLines[allLines.length - 1] : undefined;

  const entries: JsonlEntry[] = [];
  for (const line of completeLines) {
    if (isBlank(line)) continue;
    entries.push(classify(line, seenIds));
  }

  let pendingTail: string | undefined;
  if (tailCandidate !== undefined) {
    const parsed = tryParse(tailCandidate);
    if (parsed !== PARSE_FAILED && isValid(parsed, seenIds)) {
      entries.push({ kind: "parsed", whisper: normalizeWhisper(parsed as Record<string, unknown>) });
    } else {
      pendingTail = tailCandidate;
    }
  }

  return pendingTail !== undefined ? { entries, pendingTail } : { entries };
}

const KEY_ORDER = [
  "v",
  "id",
  "kind",
  "anchorType",
  "what",
  "when",
  "where",
  "who",
  "how",
  "why",
  "attachments",
] as const satisfies readonly (keyof Whisper)[];

const WHERE_KEY_ORDER = [
  "filePath",
  "baseCommit",
  "originalLine",
  "baseLine",
  "lineContentSnapshot",
  "endLine",
  "baseEndLine",
  "endLineContentSnapshot",
] as const;

/** Writes keys in exactly the Kotlin data class declaration order, omitting undefined/null. */
export function encodeLine(w: Whisper): string {
  const obj: Record<string, unknown> = {};
  for (const key of KEY_ORDER) {
    const value = w[key];
    if (value === undefined || value === null) continue;
    if (key === "where") {
      const where: Record<string, unknown> = {};
      const whereValue = value as NonNullable<Whisper["where"]>;
      for (const whereKey of WHERE_KEY_ORDER) {
        const whereFieldValue = whereValue[whereKey];
        if (whereFieldValue === undefined || whereFieldValue === null) continue;
        where[whereKey] = whereFieldValue;
      }
      obj[key] = where;
    } else {
      obj[key] = value;
    }
  }
  return JSON.stringify(obj);
}

export function encode(doc: JsonlDocument): string {
  const body = doc.entries.map((entry) => (entry.kind === "parsed" ? encodeLine(entry.whisper) : entry.line)).join("\n");
  const terminated = doc.entries.length > 0 ? `${body}\n` : "";
  return terminated + (doc.pendingTail ?? "");
}
