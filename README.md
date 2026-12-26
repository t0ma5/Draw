# Draw

Drawing app for Android 11+ without the fuss: white lines on a black canvas that never ends. No internet permission, no Google Play services, no ads, no tracking.

**[Download the newest release](https://github.com/t0ma5/Draw/releases/latest)**, about 2 MB, for phones with arm64. Open the APK on the phone to install it. A newer version installs over the old one and keeps your drawing.

![Three phones: a night scene in white on black, flowers with the color panel open, and a sketch with shapes in the light theme](docs/pictures/phone.png)

<sub>The bars and panels are from the real app. The drawings were made for the picture.</sub>

## What it does

- **Draw**: pen, eraser, lines, arrows, rectangles and circles, from 1 to 40 thick. An almost even rectangle or circle becomes a square or a round one by itself.
- **Endless canvas**: one finger draws, two fingers move and zoom. "Show all" brings the whole drawing back into view.
- **Colors**: ten, and one of your own, for the lines and for the background. The eraser takes lines away and doesn't paint over them, so the background can change at any time.
- **Nothing gets lost**: the drawing is kept after every line, and the app opens where you left it. Undo and redo have no limit. Lines can be undone even after the app was closed.
- **Save and share**: a PNG cut to what you drew, up to 4096 pixels, with or without the background. It goes to `Pictures/Draw`.
- **Dark and light**: the light theme changes the bars, not your drawing.

## Good to know

- There is one drawing at a time. "New drawing" clears the canvas, and Undo brings it back until the app is closed. Save the old one first if you want to keep it.
- Saved pictures can't be opened again in the app.
- Android's cloud backup is off for this app, so your drawing stays on the phone.

The plan and the choices behind it are in [docs/PLAN.md](docs/PLAN.md).

## Build

Needs JDK 21 or newer and the Android SDK with platform 37.1.

```
./gradlew assembleDebug
```

GitHub runs the tests and builds a signed APK when code is pushed to `main`, see [android.yml](.github/workflows/android.yml).

## Licence

[AGPL-3.0](LICENSE). The font is Montserrat, [SIL Open Font License](docs/OFL.txt).

[Fossify Paint](https://github.com/FossifyOrg/Paint) was the guide for what a drawing app needs. No code was taken from it.
