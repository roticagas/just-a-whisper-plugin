import { existsSync, mkdirSync, readFileSync, statSync, writeFileSync } from "node:fs";
import { dirname, join, relative, resolve, sep } from "node:path";

export type ExcludeResult = "added" | "already-present" | "no-repo";

interface GitLayout {
  worktreeRoot: string;
  commonDir: string;
}

function isDir(path: string): boolean {
  return existsSync(path) && statSync(path).isDirectory();
}

function isFile(path: string): boolean {
  return existsSync(path) && statSync(path).isFile();
}

// Mirrors ai.roticagas.justawhisper.git.GitDirLocator exactly.
function locate(start: string): GitLayout | null {
  let dir: string | null = resolve(start);
  while (dir !== null) {
    const gitPath = join(dir, ".git");
    if (isDir(gitPath)) {
      return { worktreeRoot: dir, commonDir: gitPath };
    }
    if (isFile(gitPath)) {
      const commonDir = resolveCommonDir(dir, gitPath);
      return commonDir === null ? null : { worktreeRoot: dir, commonDir };
    }
    const parent = dirname(dir);
    dir = parent === dir ? null : parent;
  }
  return null;
}

function resolveCommonDir(worktreeRoot: string, gitFile: string): string | null {
  const content = readFileSync(gitFile, "utf8").trim();
  if (!content.startsWith("gitdir:")) return null;
  const rawPath = content.slice("gitdir:".length).trim();
  if (rawPath.length === 0) return null;
  const gitDirPath = resolve(worktreeRoot, rawPath);
  if (!isDir(gitDirPath)) return null;
  const commondirFile = join(gitDirPath, "commondir");
  if (!isFile(commondirFile)) return gitDirPath;
  const resolved = resolve(gitDirPath, readFileSync(commondirFile, "utf8").trim());
  return isDir(resolved) ? resolved : gitDirPath;
}

// Mirrors ai.roticagas.justawhisper.git.GitExclude exactly.
export function ensureExcluded(projectRoot: string): ExcludeResult {
  const layout = locate(projectRoot);
  if (layout === null) return "no-repo";

  const root = resolve(projectRoot);
  const relativePath = relative(layout.worktreeRoot, root).split(sep).join("/");
  const entry = relativePath.length === 0 ? "/.whisper/" : `/${relativePath}/.whisper/`;

  const excludeFile = join(layout.commonDir, "info", "exclude");
  mkdirSync(dirname(excludeFile), { recursive: true });

  if (!existsSync(excludeFile)) {
    writeFileSync(excludeFile, `${entry}\n`);
    return "added";
  }

  const existing = readFileSync(excludeFile, "utf8");
  const trimmedEntry = entry.trim();
  const alreadyPresent = existing.split("\n").some((line) => {
    const trimmed = line.trim();
    return trimmed === trimmedEntry || trimmed === ".whisper" || trimmed === ".whisper/" || trimmed === "/.whisper";
  });
  if (alreadyPresent) return "already-present";

  const needsNewline = existing.length > 0 && !existing.endsWith("\n");
  writeFileSync(excludeFile, existing + (needsNewline ? "\n" : "") + entry + "\n");
  return "added";
}
