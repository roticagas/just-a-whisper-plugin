export interface Where {
  filePath: string;
  baseCommit?: string;
  originalLine: number;
  baseLine?: number;
  lineContentSnapshot: string;
}

export interface Whisper {
  v: 1;
  id: string;
  kind: "human" | "system" | "machine";
  anchorType: "point" | "floating";
  what: string;
  when: string;
  where?: Where;
  who: string;
  how?: "typed" | "voice" | "find-usages" | "find-text";
  why?: string;
  attachments: string[];
}

export type JsonlEntry = { kind: "parsed"; whisper: Whisper } | { kind: "raw"; line: string };

export interface JsonlDocument {
  entries: JsonlEntry[];
  pendingTail?: string;
}
