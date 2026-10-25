const ALPHABET = "0123456789abcdefghijklmnopqrstuvwxyz";

function pad2(n: number): string {
  return n < 10 ? `0${n}` : `${n}`;
}

/**
 * Mirrors WhisperIds.next: `w-yyyyMMdd-HHmmss-xxx`, `xxx` three random lowercase base36 chars,
 * retried on collision. `tzOffsetMinutes` is minutes to ADD to `now` (UTC) to get local wall-clock
 * time — e.g. `+420` for `+07:00` — since a plain JS `Date` carries no timezone of its own.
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
      suffix += ALPHABET[Math.floor(rand() * ALPHABET.length)];
    }
    const candidate = `${prefix}-${suffix}`;
    if (!taken(candidate)) return candidate;
  }
}
