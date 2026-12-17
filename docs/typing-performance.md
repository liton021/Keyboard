# Typing performance investigation

The first native migration verified correctness, layout and voice behavior, but
did not measure typing latency. A follow-up benchmark identified synchronous
surrounding-text queries in the main-thread key handler as a source of delay.

`TypingPerformanceTest` injects touchscreen down/up events at cached IME key
coordinates. Each scenario types 39 letters through the actual keyboard into
an `EditText` in a separate Android process. The editor either answers text
queries normally or delays each answer by 20 ms, simulating a busy host app.
English and Bengali run separately. Every scenario checks the exact resulting
synthetic text, so a faster result cannot be explained by losing taps.

These are debug APK emulator measurements of **time inside the letter key
handler**, not tap-to-display latency, frame smoothness on a phone, or a Gboard
comparison. Injection, scheduling and remote editor rendering also contribute
to the total elapsed time. Samples include startup/JIT effects and shared CI
runner noise. The artificial 20 ms delay is a diagnostic condition, not a
claim about ordinary editors.

## Baseline

Commit `883b3d5` retains the original typing path and adds measurement only.
[CI run 49960976136](https://github.com/liton021/Keyboard/actions/runs/49960976136)
produced the following API 36 results in `device-api-36.tar.gz`, file
`api-36-typing-performance.json`. The run's API 24 benchmark failed before
typing because its fixture did not open the IME; existing functional tests
passed. API 24 baseline timings are therefore unavailable.

| Language | Added delay per query | Queries / 39 keys | Handler median | Handler p95 |
|---|---:|---:|---:|---:|
| English | 0 ms | 77 | 26.61 ms | 100.62 ms |
| Bengali | 0 ms | 77 | 22.77 ms | 77.50 ms |
| English | 20 ms | 79 | 65.14 ms | 102.28 ms |
| Bengali | 20 ms | 77 | 71.47 ms | 112.29 ms |

## First comparison

[CI run 49963402984](https://github.com/liton021/Keyboard/actions/runs/49963402984)
on commit `c1ce7fc` completed the API 36 benchmark with no lost letters:

| Language | Added delay per query | Queries / 39 keys | Handler median | Handler p95 |
|---|---:|---:|---:|---:|
| English | 0 ms | 9 | 0.52 ms | 65.16 ms |
| Bengali | 0 ms | 0 | 0.94 ms | 7.52 ms |
| English | 20 ms | 0 | 0.58 ms | 20.44 ms |
| Bengali | 20 ms | 0 | 2.01 ms | 10.59 ms |

The first English sample still has outliers and extra reads while the IME/editor
settles. The reduction in the delayed-editor median directly shows that the
usual key handler no longer waits for two text queries. It does not establish a
phone frame-rate or overall latency guarantee. The same run passed build,
JVM/lint and functional UI/Live tests on both APIs, but its API 24 benchmark
again failed during IME startup between instrumentation processes. The tests
now share one instrumentation process and reuse a focused editor Activity with
a unique accessibility description for each scenario, avoiding stale editor
objects while the IME resizes the window.

## Compact layout verification

[CI run 49969414325](https://github.com/liton021/Keyboard/actions/runs/49969414325)
on commit `5782024` passed build, lint, JVM regressions, upgrade/fresh-install,
UI, Live and timing checks on both APIs. All eight 39-letter scenarios produced
the exact expected text; cursor-move, backspace and key-margin checks also passed.

| Android API | Language | Query delay | Queries / 39 keys | Handler median | Handler p95 |
|---|---|---:|---:|---:|---:|
| 36 | English | 0 ms | 0 | 0.34 ms | 15.20 ms |
| 36 | English | 20 ms | 0 | 0.46 ms | 8.08 ms |
| 36 | Bengali | 0 ms | 0 | 1.13 ms | 8.16 ms |
| 36 | Bengali | 20 ms | 0 | 0.83 ms | 5.33 ms |
| 24 | English | 0 ms | 0 | 1.83 ms | 7.15 ms |
| 24 | English | 20 ms | 3 | 1.29 ms | 8.26 ms |
| 24 | Bengali | 0 ms | 5 | 1.27 ms | 5.61 ms |
| 24 | Bengali | 20 ms | 2 | 1.52 ms | 5.90 ms |

On API 36 the delayed-editor median fell from 65.14 to 0.46 ms in English and
71.47 to 0.83 ms in Bengali. API 24 has no valid original baseline. Its delayed
samples still contain individual 48–49 ms outliers when conservative text
queries are needed. These measurements establish reduced blocking in the
handler, not equivalence with Gboard's full tap-to-display latency.

Screenshot review of this run found the API 36 system navigation bar overlapping
bottom keys despite passing functional tests. The follow-up uses the actual
navigation-bar inset and adds a check that the entire bottom row stays clear.

## Implementation

- Use Android's confirmed composing/selection range to avoid the two blocking
  text queries on the usual typing path. Unconfirmed or displaced composition
  still uses conservative surrounding-text checks. Cursor moves and candidate
  replacement remain guarded.
- Coalesce selection/suggestion updates to the next frame; assign text and
  other view properties only when changed, and retain still-valid suggestions
  until fresh results arrive.
- Replace the 90 ms press/release scaling animations with immediate pressed
  state feedback. Sound/haptics start on press rather than waiting for release.
- Route small horizontal/vertical key margins to the nearest key while using
  Android's normal button handling for key surfaces and long presses.

Each subsequent CI release includes per-device `typing-performance.json` files
and the complete device report. Diagnostics are opt-in in debug builds and
record only durations and query counts, never keys, words or field contents.
The separate-process benchmark Activity is absent from release builds.
