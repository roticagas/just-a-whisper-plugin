const ALPHABET = "0123456789abcdefghijklmnopqrstuvwxyz";

function pad2(n: number): string {
  return n < 10 ? `0${n}` : `${n}`;
}

/**
 * Mirrors WhisperIds.next: `w-yyyyMMdd-HHmmss-xxx`, `xxx` three random lowercase base36 chars,
 * retried on collision. `tzOffsetMinutes` is minutes to ADD to `now` (UTC) to get local wall-clock
 * time — e.g. `+420` for `+07:00`, i.e. `-now.getTimezoneOffset()` for the host's own current
 * local offset (JS's `getTimezoneOffset()` returns the opposite sign, and only the offset in
 * effect at `now`, which can differ from the current moment's across a DST transition) — since a
 * plain JS `Date` carries no timezone of its own. `rand` must return a value in `[0, 1)`, the same
 * contract as `Math.random`.
 */
export function nextId(
  now: Date,
  tzOffsetMinutes: number,
  rand: () => number = Math.random,
  taken: (id: string) => boolean = () => false,
): string {
  const local = new Date(now.getTime() + tzOffsetMinutes * 60_000);
  const prefix =
    `w-${local.getUTCFullYear()}${pad2(local.getUTCMonth() + 1)}${pad2(local.getUTCDate())}` +
    `-${pad2(local.getUTCHours())}${pad2(local.getUTCMinutes())}${pad2(local.getUTCSeconds())}`;

  while (true) {
    let suffix = "";
    for (let i = 0; i < 3; i++) {
      const index = Math.min(ALPHABET.length - 1, Math.floor(rand() * ALPHABET.length));
      suffix += ALPHABET[index];
    }
    const candidate = `${prefix}-${suffix}`;
    if (!taken(candidate)) return candidate;
  }
}
