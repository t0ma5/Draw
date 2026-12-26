# Draw

A simple drawing app for Android 11 and up, arm64. White lines on a black canvas that never ends.

- One finger draws, two fingers move and zoom.
- Pen, eraser, lines, arrows, rectangles and circles.
- Ten colors and one of your own, for the lines and for the background.
- Your drawing is kept after every line. Undo works for everything, and for lines also after the app was closed.
- Saves a PNG to your photos, with or without the background.
- Offline: the app asks for no permissions, not even for the internet. No ads, no tracking.

## Build

Needs JDK 21 or newer and the Android SDK.

```
./gradlew assembleDebug
```

Every push to `main` runs the tests and builds a signed APK, see [android.yml](.github/workflows/android.yml).

## Licenses

Draw is under the [AGPL-3.0](LICENSE). The font is Montserrat, under the [SIL Open Font License](docs/OFL.txt).
[Fossify Paint](https://github.com/FossifyOrg/Paint) was the guide for what a drawing app needs. No code was taken from it.
