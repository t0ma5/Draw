# Draw

Drawing app for Android 11+ without the fuss: white lines on a black canvas without edges. No internet permission, no Google Play services, no ads, no tracking.

**[Download the newest release](https://github.com/t0ma5/Draw/releases/latest)**, about 2 MB, for phones with arm64. Open the APK on the phone to install it. A newer version installs over the old one and keeps your drawing.

![Three phones: a night scene in white on black, flowers with the color panel open, and a sketch with shapes in the light theme](docs/pictures/phone.png)

<sub>The bars and panels are from the real app. The drawings were made for the picture.</sub>

## What it does

- **Draw**: pen, eraser, lines, arrows, rectangles and circles, from 1 to 40 thick. Keep your finger still at the end of an almost straight pen line, and it becomes straight. An almost even rectangle or circle becomes a square or a round one by itself.
- **Canvas without edges**: one finger draws, two fingers move in any direction and zoom from 0.5% to 2000%. "Show all" brings the whole drawing back into view. Full screen hides all bars, and the button in the corner or Back brings them back.
- **Colors**: ten, and one of your own, for the lines and for the background. The eraser takes lines away and doesn't paint over them, so the background can change at any time.
- **Nothing gets lost**: the drawing is kept after every line, and the app opens where you left it. Undo and redo have no limit. Use the buttons, or tap with two fingers to undo and with three to redo. Lines can be undone even after the app was closed.
- **Save and share**: a PNG cut to what you drew, up to 4096 pixels, with or without the background. It goes to `Pictures/Draw`. Or an SVG, which stays sharp at any size and suits very wide drawings. You choose where it goes.
- **Dark and light**: the light theme changes the bars, not your drawing.

## Good to know

- "Check for updates" in the settings opens the newest release in your browser. The app itself never goes online.
- There is one drawing at a time, and the one before it. "Bring back last drawing" in the menu lets them change places. Older ones are gone, so save them first if you want to keep them.
- Saved pictures and SVG files can't be opened again in the app.
- Share sends a PNG. To share an SVG, save it first.
- In an SVG, erased parts are hidden by a mask. The lines below are still in the file.
- Android's cloud backup is off for this app, so your drawing stays on the phone.

The plan and the choices behind it are in [docs/PLAN.md](docs/PLAN.md).

## Build

Needs JDK 21 or newer and the Android SDK with platform 37.1.

```
./gradlew assembleDebug
```

GitHub runs the tests and builds a signed APK when code is pushed to `main`, and publishes the releases, see [android.yml](.github/workflows/android.yml).

## Licence

[AGPL-3.0](LICENSE). The font is Montserrat, [SIL Open Font License](docs/OFL.txt). The GitHub mark is from Octicons, MIT.
