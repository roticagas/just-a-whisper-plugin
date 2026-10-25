import { describe, expect, it } from "vitest";
import { readFileSync } from "node:fs";
import { fileURLToPath } from "node:url";
import { dirname, join } from "node:path";
import { decode, encode, encodeLine, nextId } from "../src/index.js";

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
