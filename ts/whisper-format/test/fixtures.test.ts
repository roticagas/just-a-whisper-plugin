import { describe, expect, it } from "vitest";
import { readFileSync } from "node:fs";
import { fileURLToPath } from "node:url";
import { dirname, join } from "node:path";
import { decode, encode, encodeLine, isValid, nextId } from "../src/index.js";
import type { JsonlEntry } from "../src/index.js";

// The real schema fixtures live at <repo>/intellij-plugin/schema/fixtures/ (shared with the
// Kotlin side's SchemaFixturesTest), three levels up from this test file's own directory.
const FIXTURES_DIR = join(dirname(fileURLToPath(import.meta.url)), "..", "..", "..", "schema", "fixtures");

function readFixture(name: string): string {
  return readFileSync(join(FIXTURES_DIR, name), "utf8");
}

describe("v1-canonical.jsonl", () => {
  it("gives 4 whispers, kinds in order, round-trips byte-identically", () => {
    const text = readFixture("v1-canonical.jsonl");
    const doc = decode(text);
    const parsed = doc.entries.filter((e) => e.kind === "parsed");

    expect(parsed).toHaveLength(4);
    expect(parsed.map((e) => (e as { kind: "parsed"; whisper: { kind: string } }).whisper.kind)).toEqual([
      "human",
      "human",
      "system",
      "machine",
    ]);
    expect(encode(doc)).toBe(text);
  });
});

describe("v1-invalid.jsonl", () => {
  it("gives 0 whispers, every line is raw, round-trips byte-identically", () => {
    const text = readFixture("v1-invalid.jsonl");
    const doc = decode(text);

    expect(doc.entries.filter((e) => e.kind === "parsed")).toHaveLength(0);
    expect(doc.entries.length).toBeGreaterThan(0);
    expect(doc.entries.every((e) => e.kind === "raw")).toBe(true);
    expect(encode(doc)).toBe(text);
  });
});

describe("v1-unknown-keys.jsonl", () => {
  it("round-trips to the expected fixture", () => {
    const text = readFixture("v1-unknown-keys.jsonl");
    const expected = readFixture("v1-unknown-keys.expected.jsonl");

    expect(encode(decode(text))).toBe(expected);
  });
});

describe("v1-defaults.jsonl", () => {
  it("missing/null optional fields are accepted and normalized to the expected fixture", () => {
    const text = readFixture("v1-defaults.jsonl");
    const expected = readFixture("v1-defaults.expected.jsonl");

    const doc = decode(text);
    expect(doc.entries.filter((e) => e.kind === "parsed")).toHaveLength(3);
    expect(encode(doc)).toBe(expected);
  });
});

describe("v1-block.jsonl", () => {
  it("gives 2 whispers, one block with endLine, round-trips byte-identically", () => {
    const text = readFixture("v1-block.jsonl");
    const doc = decode(text);
    const parsed = doc.entries.filter((e) => e.kind === "parsed");

    expect(parsed).toHaveLength(2);
    const block = parsed[1] as JsonlEntry & { kind: "parsed" };
    expect(block.whisper.anchorType).toBe("block");
    expect(block.whisper.where?.endLine).toBeGreaterThan(block.whisper.where!.originalLine);
    expect(encode(doc)).toBe(text);
  });
});

describe("pending tail", () => {
  const point = {
    v: 1 as const,
    id: "w-20261024-183000-a7k",
    kind: "human" as const,
    anchorType: "point" as const,
    what: "note",
    when: "2026-10-24T18:30:15+07:00",
    where: { filePath: "a.kt", originalLine: 1, lineContentSnapshot: "x" },
    who: "roticagas",
    how: "typed" as const,
    attachments: [] as string[],
  };

  it("unterminated invalid tail is pending, not raw, not shown", () => {
    const valid = encodeLine(point);
    const partial = '{"id":"w-1","ki';
    const text = `${valid}\n${partial}`;

    const doc = decode(text);

    expect(doc.entries.filter((e) => e.kind === "parsed")).toHaveLength(1);
    expect(doc.pendingTail).toBe(partial);
    expect(encode(doc)).toBe(text);
  });

  it("unterminated valid last line is parsed normally", () => {
    const valid = encodeLine(point);

    const doc = decode(valid); // no trailing newline

    expect(doc.entries).toHaveLength(1);
    expect(doc.entries[0]).toEqual({ kind: "parsed", whisper: point });
    expect(doc.pendingTail).toBeUndefined();
  });

  it("duplicate id - second occurrence is raw", () => {
    const dup = { ...point, what: "dup" };
    const text = `${encodeLine(point)}\n${encodeLine(dup)}\n`;

    const doc = decode(text);

    expect(doc.entries.filter((e) => e.kind === "parsed")).toHaveLength(1);
    expect(doc.entries[1].kind).toBe("raw");
    expect(encode(doc)).toBe(text);
  });

  it("duplicate id on the unterminated tail is pending, not parsed", () => {
    const dup = { ...point, what: "dup" };
    const tailLine = encodeLine(dup);
    const text = `${encodeLine(point)}\n${tailLine}`;

    const doc = decode(text);

    expect(doc.entries.filter((e) => e.kind === "parsed")).toHaveLength(1);
    expect(doc.pendingTail).toBe(tailLine);
  });
});

function minimalFloating(overrides: Record<string, unknown> = {}): Record<string, unknown> {
  return {
    v: 1,
    id: "w-20261026-020000-xyz",
    kind: "human",
    anchorType: "floating",
    what: "note",
    when: "2026-10-26T02:00:00+07:00",
    who: "roticagas",
    how: "typed",
    attachments: [],
    ...overrides,
  };
}

describe("v field (Phase 7 ruling: not itself validated)", () => {
  it("accepts a v other than 1, matching the Kotlin side", () => {
    expect(isValid(minimalFloating({ v: 2 }), new Set())).toBe(true);
  });

  it("rejects a non-integer v", () => {
    expect(isValid(minimalFloating({ v: 1.5 }), new Set())).toBe(false);
    expect(isValid(minimalFloating({ v: null }), new Set())).toBe(false);
    expect(isValid(minimalFloating({ v: "1" }), new Set())).toBe(false);
  });
});

describe("timestamp grammar (matching java.time.OffsetDateTime.parse)", () => {
  const accepted = [
    "2026-10-26T02:00:00+07:00",
    "2026-10-26t02:00:00z", // lowercase t/z
    "2026-10-26T02:00:00+07", // hour-only offset
    "2026-10-26T02:00:00+07:00:30", // offset with seconds
    "2024-02-29T00:00:00Z", // 2024 is a leap year
  ];
  for (const when of accepted) {
    it(`accepts ${when}`, () => {
      expect(isValid(minimalFloating({ when }), new Set())).toBe(true);
    });
  }

  const rejected = [
    "2026-02-30T10:00:00Z", // no such date
    "2026-02-29T00:00:00Z", // 2026 is not a leap year
    "2026-10-26T24:00:00Z", // hour out of range
    "2026-10-26T02:00:00+19:00", // offset beyond ±18:00
    "Thu Oct 26 2026 02:00:00 GMT+07:00", // not ISO-8601 at all
    "2026-10-26", // no time/offset component
  ];
  for (const when of rejected) {
    it(`rejects ${when}`, () => {
      expect(isValid(minimalFloating({ when }), new Set())).toBe(false);
    });
  }
});

describe("originalLine bounds", () => {
  const point = (originalLine: unknown) =>
    minimalFloating({
      anchorType: "point",
      where: { filePath: "a.kt", originalLine, lineContentSnapshot: "x" },
    });

  it("accepts a plain positive integer", () => {
    expect(isValid(point(5), new Set())).toBe(true);
  });

  it("rejects a non-integer, an out-of-range value, and a quoted number", () => {
    expect(isValid(point(1.5), new Set())).toBe(false);
    expect(isValid(point(3_000_000_000), new Set())).toBe(false);
    expect(isValid(point("5"), new Set())).toBe(false);
  });
});

describe("block baseCommit type (matching the Kotlin validator)", () => {
  const block = (baseCommit: unknown) =>
    minimalFloating({
      anchorType: "block",
      where: {
        filePath: "a.kt",
        baseCommit,
        originalLine: 2,
        lineContentSnapshot: "x",
        endLine: 4,
        endLineContentSnapshot: "y",
      },
    });

  it("accepts a string or absent baseCommit", () => {
    expect(isValid(block("abc123"), new Set())).toBe(true);
    expect(isValid(block(null), new Set())).toBe(true);
    expect(isValid(block(undefined), new Set())).toBe(true);
  });

  it("rejects a non-string baseCommit", () => {
    expect(isValid(block(42), new Set())).toBe(false);
    expect(isValid(block({ sha: "abc" }), new Set())).toBe(false);
  });
});

describe("nextId", () => {
  it("formats as w-yyyyMMdd-HHmmss-xxx", () => {
    // 2026-10-24T18:30:00+07:00 == 2026-10-24T11:30:00Z
    const now = new Date("2026-10-24T11:30:00Z");

    const id = nextId(now, 7 * 60, () => 0);

    expect(id).toMatch(/^w-20261024-183000-[a-z0-9]{3}$/);
  });

  it("retries on collision until an untaken id is produced", () => {
    const now = new Date("2026-10-24T11:30:00Z");
    let calls = 0;
    const taken = (id: string) => {
      calls += 1;
      return calls <= 2; // first two candidates are "taken"
    };

    const id = nextId(now, 7 * 60, () => 0, taken);

    expect(calls).toBe(3);
    expect(id).toMatch(/^w-20261024-183000-[a-z0-9]{3}$/);
  });
});
