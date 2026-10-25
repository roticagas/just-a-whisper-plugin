import { describe, expect, it } from "vitest";
import { mkdtempSync, mkdirSync, writeFileSync, readFileSync, realpathSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { ensureExcluded } from "../src/index.js";

function tempDir(prefix: string): string {
  return realpathSync(mkdtempSync(join(tmpdir(), prefix)));
}

describe("ensureExcluded", () => {
  it("plain repo gets entry, second call is idempotent", () => {
    const repo = tempDir("gitexclude-plain-");
    mkdirSync(join(repo, ".git"));

    expect(ensureExcluded(repo)).toBe("added");
    expect(ensureExcluded(repo)).toBe("already-present");
    expect(readFileSync(join(repo, ".git", "info", "exclude"), "utf8")).toBe("/.whisper/\n");
  });

  it("appends after existing content lacking a trailing newline", () => {
    const repo = tempDir("gitexclude-append-");
    mkdirSync(join(repo, ".git", "info"), { recursive: true });
    writeFileSync(join(repo, ".git", "info", "exclude"), "*.log");

    ensureExcluded(repo);

    expect(readFileSync(join(repo, ".git", "info", "exclude"), "utf8")).toBe("*.log\n/.whisper/\n");
  });

  it("linked worktree writes to the common dir", () => {
    const base = tempDir("gitexclude-worktree-");
    const main = join(base, "main");
    const wt = join(base, "wt");
    mkdirSync(join(main, ".git", "worktrees", "wt"), { recursive: true });
    writeFileSync(join(main, ".git", "worktrees", "wt", "commondir"), "../..\n");
    mkdirSync(wt, { recursive: true });
    writeFileSync(join(wt, ".git"), `gitdir: ${join(main, ".git", "worktrees", "wt")}\n`);

    expect(ensureExcluded(wt)).toBe("added");
    expect(readFileSync(join(main, ".git", "info", "exclude"), "utf8")).toBe("/.whisper/\n");
  });

  it("submodule with a relative gitdir", () => {
    const sup = tempDir("gitexclude-submodule-");
    mkdirSync(join(sup, ".git", "modules", "lib"), { recursive: true });
    const lib = join(sup, "lib");
    mkdirSync(lib, { recursive: true });
    writeFileSync(join(lib, ".git"), "gitdir: ../.git/modules/lib\n");

    ensureExcluded(lib);

    expect(readFileSync(join(sup, ".git", "modules", "lib", "info", "exclude"), "utf8")).toBe("/.whisper/\n");
  });

  it("project nested in the repo uses a relative entry", () => {
    const repo = tempDir("gitexclude-nested-");
    mkdirSync(join(repo, ".git"));
    const app = join(repo, "services", "app");
    mkdirSync(app, { recursive: true });

    ensureExcluded(app);

    expect(readFileSync(join(repo, ".git", "info", "exclude"), "utf8")).toBe("/services/app/.whisper/\n");
  });

  it("no repo is a silent no-op", () => {
    const dir = tempDir("gitexclude-norepo-");

    expect(ensureExcluded(dir)).toBe("no-repo");
  });

  it("a .git file without a gitdir prefix is treated as no repo", () => {
    const dir = tempDir("gitexclude-weird-");
    writeFileSync(join(dir, ".git"), "not-a-gitdir-line\n");

    expect(ensureExcluded(dir)).toBe("no-repo");
  });

  it("a .git file pointing at a missing gitdir is treated as no repo", () => {
    const dir = tempDir("gitexclude-weird2-");
    writeFileSync(join(dir, ".git"), "gitdir: /no/such/path\n");

    expect(ensureExcluded(dir)).toBe("no-repo");
  });
});
