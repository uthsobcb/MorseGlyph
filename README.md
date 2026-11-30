<p align="center"><img src="docs/icon.png" width="128" alt="Morse Glyph icon"></p>

# Morse Glyph (Nothing Phone (4b))

Type a message, press **Play on Glyph**, and the Glyph strip blinks it in Morse code.
By default a dot lights one segment (the bottom one) and a dash lights the whole strip, so you can tell them apart by shape as well as length. A button switches to the old style where every signal flashes all 4 segments.

- Live Morse preview under the text box; the signal being sent is highlighted.
- A copy of the strip on screen flashes too, so you can test on any phone.
- Speed slider (3 to 20 WPM) and a "Repeat" switch.
- Letters, numbers and common punctuation are supported. Other characters (for example Bengali letters)
  have no international Morse code, so the app leaves them out and tells you which ones.

## Timing (international Morse)

| Part | Length |
| --- | --- |
| dot | 1 unit on |
| dash | 3 units on |
| gap inside a letter | 1 unit off |
| gap between letters | 3 units off |
| gap between words | 7 units off |

One unit = 1200 / WPM milliseconds (so 8 WPM = 150 ms).

## Run it

1. Grab the APK from the latest [Release](../../releases) or Actions run, or build it: `./gradlew assembleRelease` (output in `app/build/outputs/apk/release/`). Android Studio works too.
2. Turn on Glyph debug mode (it switches itself off after 48 hours):

   ```bash
   adb shell settings put global nt_glyph_interface_debug_enable 1
   ```

3. Open the app, type a message and press Play.

> The Glyph SDK only works for apps on screen. The app keeps the screen on and stops
> (lights off) if you leave it.

## Files

| File | What it is |
| --- | --- |
| `app/src/main/java/.../Morse.kt` | Text to Morse timing (pure Kotlin, unit-tested) |
| `app/src/main/java/.../MainActivity.kt` | Screen, playback loop and Glyph control |
| `app/src/test/java/.../MorseTest.kt` | 10 tests for the Morse logic |

Built and unit-tested without a Nothing phone, so it has not been tried on a real 4b yet.
If something looks off, `adb logcat -s MorseGlyph` shows why.

## License

MIT, see `LICENSE`. The bundled Nothing Glyph SDK `.aar` belongs to Nothing.
