import type { Whisper, Where } from "./types.js";

// Mirrors ai.roticagas.justawhisper.storage.WhisperValidator (D25), with duplicate-id tracking
// folded in (the Kotlin side keeps that stateful check in WhisperJsonl.decode instead).
const ID_PATTERN = /^[A-Za-z0-9._-]{1,64}$/;
const ATTACHMENT_PATTERN = /^attachments\/[A-Za-z0-9._-]+\.(png|jpg|jpeg|gif|bmp)$/;
const KINDS = new Set(["human", "system", "machine"]);
const ANCHOR_TYPES = new Set(["point", "floating", "block"]);
const HOWS = new Set(["typed", "voice", "find-usages", "find-text"]);
const MAX_INT32 = 2147483647;

// java.time.OffsetDateTime.parse's offset-id component accepts a bare hour, hour+minute, or
// hour+minute+second, each with or without colons, plus "Z"/"z" for zero offset.
const TIMESTAMP_PATTERN =
  /^([+-]?\d{4,9})-(\d{2})-(\d{2})[Tt](\d{2}):(\d{2})(?::(\d{2})(?:\.(\d{1,9}))?)?([Zz]|[+-]\d{2}(?::?\d{2}(?::?\d{2})?)?)$/;

function isPlainObject(x: unknown): x is Record<string, unknown> {
  return typeof x === "object" && x !== null && !Array.isArray(x);
}

// Kotlin's CharSequence.isBlank() treats a character as blank if Character.isWhitespace(it) OR
// Character.isSpaceChar(it) — the union of the two JVM classifications, which (unlike JS's own
// trim()) includes the C0 separators U+001C-U+001F and excludes a BOM/ZWNBSP (U+FEFF).
const KOTLIN_BLANK_PATTERN =
  /^[\t\n\v\f\r\u001c-\u001f \u00a0\u1680\u2000-\u200a\u2028\u2029\u202f\u205f\u3000]*$/;

/** Kotlin `CharSequence.isBlank()` semantics — exported for `decode`'s blank-line skip too. */
export function isBlank(s: string): boolean {
  return KOTLIN_BLANK_PATTERN.test(s);
}

function isLeapYear(year: number): boolean {
  return (year % 4 === 0 && year % 100 !== 0) || year % 400 === 0;
}

function daysInMonth(year: number, month: number): number {
  const lengths = [31, 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31];
  return month === 2 && isLeapYear(year) ? 29 : lengths[month - 1];
}

function isParsableTimestamp(s: unknown): boolean {
  if (typeof s !== "string") return false;
  const m = TIMESTAMP_PATTERN.exec(s);
  if (!m) return false;
  const month = Number(m[2]);
  const day = Number(m[3]);
  const hour = Number(m[4]);
  const minute = Number(m[5]);
  const second = m[6] === undefined ? 0 : Number(m[6]);
  const offset = m[8];
  if (month < 1 || month > 12) return false;
  if (day < 1 || day > daysInMonth(Number(m[1]), month)) return false;
  if (hour > 23 || minute > 59 || second > 59) return false;
  if (offset !== "Z" && offset !== "z") {
    const om = /^([+-])(\d{2}):?(\d{2})?:?(\d{2})?$/.exec(offset);
    if (!om) return false;
    const offHour = Number(om[2]);
    const offMinute = om[3] === undefined ? 0 : Number(om[3]);
    const offSecond = om[4] === undefined ? 0 : Number(om[4]);
    if (offHour > 18 || offMinute > 59 || offSecond > 59) return false;
    if (offHour === 18 && (offMinute > 0 || offSecond > 0)) return false; // OffsetDateTime's ±18:00 limit
  }
  return true;
}

function isValidRelativeFilePath(path: unknown): boolean {
  if (typeof path !== "string" || isBlank(path)) return false;
  if (path.startsWith("/")) return false;
  if (path.includes("\\")) return false; // \Windows\..., ..\..\x, \\host\share (UNC)
  if (path.includes(":")) return false; // drive letters anywhere (C:/x)
  const segments = path.split("/");
  return !segments.some((segment) => segment === ".." || segment.length === 0);
}

/** `undefined`, `null`, and (for Kotlin parity) a blank string are all "absent" for an optional field. */
function isAbsent(v: unknown): boolean {
  return v === undefined || v === null;
}

function isValidInt32(v: unknown, min: number): boolean {
  return typeof v === "number" && Number.isInteger(v) && v >= min && v <= MAX_INT32;
}

function isValidAnchor(w: Record<string, unknown>): boolean {
  if (w.anchorType === "point") {
    const where = w.where;
    if (!isPlainObject(where)) return false;
    if (!isValidRelativeFilePath(where.filePath)) return false;
    if (!isValidInt32(where.originalLine, 1)) return false;
    if (!isAbsent(where.baseLine) && !isValidInt32(where.baseLine, 1)) return false;
    if (typeof where.lineContentSnapshot !== "string") return false;
    if (!isAbsent(where.baseCommit) && typeof where.baseCommit !== "string") return false;
    return true;
  }
  if (w.anchorType === "block") {
    const where = w.where;
    if (!isPlainObject(where)) return false;
    if (!isValidRelativeFilePath(where.filePath)) return false;
    if (!isValidInt32(where.originalLine, 1)) return false;
    if (!isValidInt32(where.endLine, 1)) return false;
    if ((where.endLine as number) < (where.originalLine as number)) return false;
    if (!isAbsent(where.baseLine) && !isValidInt32(where.baseLine, 1)) return false;
    if (!isAbsent(where.baseEndLine) && !isValidInt32(where.baseEndLine, 1)) return false;
    if (typeof where.lineContentSnapshot !== "string") return false;
    if (typeof where.endLineContentSnapshot !== "string") return false;
    if (!isAbsent(where.baseCommit) && typeof where.baseCommit !== "string") return false;
    return true;
  }
  // floating
  return isAbsent(w.where);
}

/**
 * A decoded value becomes a `Whisper` only if it passes every D25 check, including that its `id`
 * hasn't already been seen in this document (mutates `seenIds` on success, matching the Kotlin
 * decode loop's duplicate-id tracking). Missing/null optional fields are accepted here (D1: "missing
 * fields are read as null") — `normalizeWhisper` is what turns an accepted value into a concrete
 * `Whisper` with Kotlin's defaults (`v: 1`, `attachments: []`) actually filled in.
 */
export function isValid(w: unknown, seenIds: Set<string>): boolean {
  if (!isPlainObject(w)) return false;
  // `v` and `attachments` are non-nullable in the Kotlin model, each with a default (1, []): a
  // MISSING key reads as that default, but an explicit JSON `null` is a type mismatch and must be
  // rejected — unlike how/why/where/baseLine/baseCommit, which are genuinely nullable there.
  if (w.v !== undefined && !(typeof w.v === "number" && Number.isInteger(w.v))) return false;
  if (typeof w.id !== "string" || !ID_PATTERN.test(w.id)) return false;
  if (typeof w.kind !== "string" || !KINDS.has(w.kind)) return false;
  if (typeof w.anchorType !== "string" || !ANCHOR_TYPES.has(w.anchorType)) return false;
  if (typeof w.what !== "string" || isBlank(w.what)) return false;
  if (!isParsableTimestamp(w.when)) return false;
  if (typeof w.who !== "string" || isBlank(w.who)) return false;

  const howOk = isAbsent(w.how) || (typeof w.how === "string" && HOWS.has(w.how));
  if (!howOk) return false;
  if (w.kind !== "machine" && isAbsent(w.how)) return false; // required for human/system

  if (!isValidAnchor(w)) return false;

  if (w.attachments !== undefined) {
    if (!Array.isArray(w.attachments)) return false;
    if (!w.attachments.every((a) => typeof a === "string" && ATTACHMENT_PATTERN.test(a))) return false;
  }

  if (!isAbsent(w.why) && typeof w.why !== "string") return false;

  if (seenIds.has(w.id)) return false;
  seenIds.add(w.id);
  return true;
}

/** Builds the concrete, defaulted `Whisper` for a value `isValid` has already accepted. */
export function normalizeWhisper(w: Record<string, unknown>): Whisper {
  const where = isPlainObject(w.where) ? normalizeWhere(w.where) : undefined;
  return {
    v: 1,
    id: w.id as string,
    kind: w.kind as Whisper["kind"],
    anchorType: w.anchorType as Whisper["anchorType"],
    what: w.what as string,
    when: w.when as string,
    ...(where !== undefined ? { where } : {}),
    who: w.who as string,
    ...(isAbsent(w.how) ? {} : { how: w.how as Whisper["how"] }),
    ...(isAbsent(w.why) ? {} : { why: w.why as string }),
    attachments: Array.isArray(w.attachments) ? (w.attachments as string[]) : [],
  };
}

function normalizeWhere(where: Record<string, unknown>): Where {
  return {
    filePath: where.filePath as string,
    ...(isAbsent(where.baseCommit) ? {} : { baseCommit: where.baseCommit as string }),
    originalLine: where.originalLine as number,
    ...(isAbsent(where.baseLine) ? {} : { baseLine: where.baseLine as number }),
    lineContentSnapshot: where.lineContentSnapshot as string,
    ...(isAbsent(where.endLine) ? {} : { endLine: where.endLine as number }),
    ...(isAbsent(where.baseEndLine) ? {} : { baseEndLine: where.baseEndLine as number }),
    ...(isAbsent(where.endLineContentSnapshot) ? {} : { endLineContentSnapshot: where.endLineContentSnapshot as string }),
  };
}
