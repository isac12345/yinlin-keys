# Architecture

Yinlin Keys is a thin Java UI over a Rust core, with no third-party Android libraries and no
internet permission.

## Layout

| Path | Contents |
|---|---|
| `app/src/main/java/com/yinlin/keys` | IME service, settings screen, Canvas keyboard view, controller |
| `app/src/main/assets` | Word list, Twemoji font, voice clips |
| `rust/yinlin-core/src` | Dictionary, next-word, autocorrect, swipe decoding, shortcuts, clipboard history, layouts, motion curves, JNI bridge |
| `rust/yinlin-core/data` | Curated words and emoji data |
| `rust/yinlin-core/tools/gen_words.py` | Regenerates `words.tsv` |
| `rust/yinlin-core/android` | JVM self-test for the controller and view geometry |

## Rules

- Logic belongs in Rust; Java draws and talks to Android.
- Source files are ASCII only.
- No new dependencies.
- APKs are built by GitHub Actions only.

## Checks

- `cargo test --all-targets` and `cargo clippy --all-targets --features android` in `rust/yinlin-core`
- `rust/yinlin-core/android/run-selftest.sh` (needs `ANDROID_JAR`)

## Releasing

Raise `versionCode` and `versionName` in `app/build.gradle`, update `CHANGELOG.md` and
`RELEASE_NOTES.md`, then push a `v*` tag. CI signs the APK and creates a draft release to publish.

Older planning and review notes (Indonesian) are in `docs/archive`.
