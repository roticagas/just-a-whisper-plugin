import type { Whisper } from "./types.js";

// Mirrors ai.roticagas.justawhisper.storage.WhisperValidator exactly (D25), with duplicate-id
// tracking folded in (the Kotlin side keeps that stateful check in WhisperJsonl.decode instead).
const ID_PATTERN = /^[A-Za-z0-9._-]{1,64}$/;
const ATTACHMENT_PATTERN = /^attachments\/[A-Za-z0-9._-]+\.(png|jpg|jpeg|gif|bmp)$/;
const KINDS = new Set(["human", "system", "machine"]);
const ANCHOR_TYPES = new Set(["point", "floating"]);
const HOWS = new Set(["typed", "voice", "find-usages", "find-text"]);
// Requires an explicit offset or "Z" — matching java.time.OffsetDateTime.parse, which (unlike
// JS's own Date parsing) never accepts a bare local date/time with no offset.
const OFFSET_DATE_TIME_PATTERN = /T.*(Z|[+-]\d{2}:\d{2})$/;

function isPlainObject(x: unknown): x is Record<string, unknown> {
  return typeof x === "object" && x !== null && !Array.isArray(x);
}

function isParsableTimestamp(s: unknown): boolean {
  if (typeof s !== "string" || !OFFSET_DATE_TIME_PATTERN.test(s)) return false;
  return !Number.isNaN(new Date(s).getTime());
}

function isValidRelativeFilePath(path: unknown): boolean {
  if (typeof path !== "string" || path.length === 0) return false;
  if (path.startsWith("/")) return false;
  if (path.includes("\\")) return false; // \Windows\..., ..\..\x, \\host\share (UNC)
  if (path.includes(":")) return false; // drive letters anywhere (C:/x)
  const segments = path.split("/");
  return !segments.some((segment) => segment === ".." || segment.length === 0);
}

function isValidAnchor(w: Record<string, unknown>): boolean {
  if (w.anchorType === "point") {
    const where = w.where;
    if (!isPlainObject(where)) return false;
    if (!isValidRelativeFilePath(where.filePath)) return false;
    if (typeof where.originalLine !== "number" || where.originalLine < 1) return false;
    if (where.baseLine !== undefined && (typeof where.baseLine !== "number" || where.baseLine < 1)) return false;
    if (typeof where.lineContentSnapshot !== "string") return false;
    if (where.baseCommit !== undefined && typeof where.baseCommit !== "string") return false;
    return true;
  }
  // floating
  return w.where === undefined;
}

/**
 * A decoded value becomes a `Whisper` only if it passes every D25 check, including that its `id`
 * hasn't already been seen in this document (mutates `seenIds` on success, matching the Kotlin
 * decode loop's duplicate-id tracking).
 */
export function isValid(w: unknown, seenIds: Set<string>): w is Whisper {
  if (!isPlainObject(w)) return false;
  if (w.v !== 1) return false;
  if (typeof w.id !== "string" || !ID_PATTERN.test(w.id)) return false;
  if (typeof w.kind !== "string" || !KINDS.has(w.kind)) return false;
  if (typeof w.anchorType !== "string" || !ANCHOR_TYPES.has(w.anchorType)) return false;
  if (typeof w.what !== "string" || w.what.trim().length === 0) return false;
  if (!isParsableTimestamp(w.when)) return false;
  if (typeof w.who !== "string" || w.who.trim().length === 0) return false;

  if (w.kind !== "machine" && (typeof w.how !== "string" || !HOWS.has(w.how))) return false;
  if (w.how !== undefined && (typeof w.how !== "string" || !HOWS.has(w.how))) return false;

  if (!isValidAnchor(w)) return false;

  if (!Array.isArray(w.attachments)) return false;
  if (!w.attachments.every((a) => typeof a === "string" && ATTACHMENT_PATTERN.test(a))) return false;

  if (w.why !== undefined && typeof w.why !== "string") return false;

  if (seenIds.has(w.id)) return false;
  seenIds.add(w.id);
  return true;
}
