# STT engine decision (Task 21)

## Status: provisional — the prescribed evaluation was not run

Task 21's process calls for recording a 40-clip corpus of the author speaking
realistic Thai whispers containing code identifiers (`TokenService`, `docNo`,
`currentTimeMillis`, …), running `SttEval` across three candidate models and
two language settings, with and without the identifier-biasing prompt, and
picking a model by the recall/CER/latency thresholds below.

**That corpus does not exist and could not be produced for this decision.**
It requires an actual human voice recorded on the target hardware; an AI
agent implementing this plan has no microphone, no voice, and no access to
the author to record one. `SttEval.kt` (the evaluation tool itself) was
still written and is real, compilable code using the real
`io.github.givimad:whisper-jni` API — running `./gradlew sttEval` against a
real corpus and model files will produce the table this document is missing.
Until someone runs it, the choice below is a **reasoned placeholder**, not
a measured one, and should be re-derived once a corpus exists.

## The three candidates

| Model | Params | Approx. size (q5_0 / fp16 as applicable) | SHA-256 (from the `main` branch of `ggerganov/whisper.cpp` on Hugging Face, fetched for this decision) |
|---|---|---|---|
| `ggml-base.bin` | 74M | 147,951,465 bytes (~141 MiB) | `60ed5bc3dd14eea856493d334349b405782ddcaf0028d4b5df4088345fba2efe` |
| `ggml-small.bin` | 244M | 487,601,967 bytes (~465 MiB) | `1be3a9b2063867b937e64e2ec7483364a79917e157fa98c5d94b5c1fffea987b` |
| `ggml-large-v3-turbo-q5_0.bin` | large-v3-turbo, q5_0 quantized | 574,041,195 bytes (~547 MiB) | `394221709cd5ad1f40c46e6031ca61bce88931e6e088c188294c6d5a55ffa7e2` |

These are the actual file sizes and SHA-256 digests read from the Hugging
Face Git LFS pointer for each file at the time of writing — not guessed —
since Task 23's `ModelManager` verifies a hash on every install and a wrong
one would make every install fail. If the upstream repo ever replaces one of
these files, these values (and `ModelCatalog`) need to be re-checked.

## Reasoning (in place of measurement)

The decision rule is: pick the smallest model clearing identifier recall
≥ 85%, Thai CER ≤ 15%, and p90 latency ≤ 2.5 s (10 s clip, M1/16GB);
otherwise the most accurate config with p90 ≤ 4 s.

This plugin's actual use case is unusually hard for a small model: **Thai**
is a lower-resource language for Whisper relative to English, and the
speech is **code-switched** with English technical identifiers in the
middle of Thai sentences — exactly the combination smaller/distilled models
tend to do worst on. `base` and `small` are unlikely to clear an 85%
identifier-recall bar on this input even though they're fast; without a
measured number, defaulting to either would risk shipping a noticeably
worse transcription experience.

`large-v3` is OpenAI's most accurate checkpoint and specifically improved
on non-English languages relative to earlier Whisper versions. The `turbo`
variant is a distilled version of it built for several-times-faster
inference with only a small accuracy cost, and `q5_0` quantization trades a
little more accuracy for a smaller, faster model still. That combination —
`ggml-large-v3-turbo-q5_0` — is the one most likely to actually clear the
recall/CER bars at all for this input, and plausibly fast enough for the
p90 ≤ 2.5s target; even under the rule's fallback branch ("most accurate
config with p90 ≤ 4s"), it's still the unambiguous choice among these
three, since it's the only large-v3-based candidate.

## Decision

- `ModelCatalog.DEFAULT` = `ggml-large-v3-turbo-q5_0.bin` (spec above).
- `ModelCatalog.LANGUAGE` = `"th"` — D22 says to use `"th"` unless Task 21's
  evaluation shows `auto` is better; there is no such evaluation here, so
  the default stands.

## Redoing this properly

1. Record `~/just-a-whisper-stt-corpus/` (40 clips, 3–10s, WAV + an
   `expected.tsv` of `filename<TAB>expectedText` lines) — never commit it.
2. Download the three `.bin` files above into a models directory (or the
   same corpus directory).
3. `./gradlew sttEval --args="<corpusDir> <modelsDir>"` (both args default
   to `~/just-a-whisper-stt-corpus/`).
4. Apply the decision rule to the printed table and update this document
   and `ModelCatalog` if the result differs from the placeholder above.
