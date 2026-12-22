<div align="center">

# Yinlin Keys

Super light keyboard for Android. Java UI, Rust core, no libraries.

**[Download APK](../../releases/latest)**

Android 5+ - no ads - no internet

</div>

## Features

| | |
|---|---|
| **Typing** | Swipe typing, autocorrect, next-word and Indonesian + English suggestions, learned on the device. |
| **Productivity** | Text shortcuts, clipboard history with pinning, undo, redo, select all, copy, cut and paste. |
| **Emoji** | Twemoji grid by category with recents and offline search. |
| **Looks** | Light, Dark, AMOLED and Yinlin themes, your own background photo, adjustable layout. |
| **Sound** | Click and vibration; short Japanese Yinlin voice lines for app and panel actions. |
| **Accessibility** | TalkBack support on the keyboard, one-handed mode. |

## Install

1. Download the latest APK on the [Releases](../../releases) page.
2. Open the APK file and allow installation from this source.
3. Open Yinlin Keys, follow steps 1 and 2 on the screen.

## Privacy

- No internet permission.
- Learned words, shortcuts and clipboard history are stored only in the app's local data.
- Clipboard history is on by default. Unpinned items expire after one hour. Password fields and content
  marked sensitive are skipped. It can be turned off or cleared in Settings.

## Limitations

- The app's own text is in Indonesian.
- Twemoji applies to the keyboard panel only (Android 8+); other apps draw emoji with their own font.
  Emoji newer than the bundled font are hidden.
- Not tested on every device.

## Documentation

[Architecture](docs/ARCHITECTURE.md) - [Changelog](CHANGELOG.md)

## Credits

Yinlin and Wuthering Waves belong to Kuro Games. This is an unofficial, non-commercial fan project.

- Voice lines: [Wuthering Waves Wiki](https://wutheringwaves.fandom.com/wiki/Yinlin/Voicelines/Japanese).
- Fan art: [Pinterest](https://i.pinimg.com/originals/15/68/e2/1568e2df06dfba4b4095e65c98823176.jpg),
  artist unknown. If you are the artist and want it removed, open an issue.
- Emoji: [Twemoji](https://github.com/jdecked/twemoji) (CC BY 4.0), font build under OFL 1.1.
- Word list: [wordfreq](https://github.com/rspeer/wordfreq) by Robyn Speer (CC BY-SA 4.0). The
  generated `words.tsv` is shared under the same license.

The MIT license covers this project's code, not the third-party artwork, voices, fonts or word data.
