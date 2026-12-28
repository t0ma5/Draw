# Plan

Draw (`draw.app`) is a small drawing app for Android 11 and up, arm64 only. It has the look of Gallery and NoteSync. English only.
It asks for no permissions at all, so it can't go online. No ads, no tracking.

Nothing is built, locally or on GitHub, before the owner says so.

**27 December 2026:** steps 1 to 4 are written, and the third build on GitHub is green: tests, lint and the signed APK, version 0.1.3.
The owner tried it on a phone: it works well. Not checked on their own: TalkBack and the largest font size. A push to `main` starts a build, except when only
`.md` files changed. It is signed with the key of Gallery (owner, 27 December 2026).

**28 December 2026:** six additions are written: bring back the last drawing, taps to undo and redo, hold to straighten, full screen,
save as SVG, and a message when there is nothing to save. How the taps and the hold feel can only be tried on a phone.
The same day, after 0.1.6: save and open a drawing with one "Save" entry that asks, whole lines for the eraser, lines that snap, filled
shapes and a grid.

## Decided by the owner, 26 December 2026

- Black background and white line by default.
- Pen, eraser, thickness, colors, undo and redo, zoom with two fingers, straight lines and shapes.
- One canvas. The app opens on the last drawing. No list of drawings.
- 28 December 2026: bring back the last drawing, taps to undo and redo, hold to straighten, full screen, SVG. No pen for tablets.
- 28 December 2026, second round: one "Save" that asks for picture, SVG or drawing, "Open drawing", erase whole lines, snapping lines,
  filled shapes, grid.
- The canvas has no edges. Zoom from 0.5% to 2000% (27 December 2026, it was 5% before). There must be a limit: positions are
  kept with about seven digits, and too far out lines would be jagged when seen up close.
- About ten colors and one of your own. The background can be changed the same way.
- Not in the first version: bucket fill, drawing on a photo, pen pressure.

## Proposed, change if wrong

- **A new app, not a fork.** Existing drawing apps have another look and libraries of their own, and taking those out is more work
  than writing the small part that is needed.
- **Canvas `#000000`, bars `#111111`.** A real black canvas, and the bars keep the color of the other apps. A thin line between them.
- **Line `#FFFFFF`**, 4 dp thick.
- Name "Draw", package `draw.app`, license AGPL-3.0 as in Gallery and Contacts.
- The same versions and Gradle setup as Contacts: Kotlin, Compose, minSdk 30, targetSdk 37.

## The page

There is one page and a settings page.

| Place | What is there |
|---|---|
| Top row | Undo, redo, at the right full screen, share and menu |
| Canvas | All the rest. One finger draws, two fingers move and zoom |
| Bottom bar | Pen, eraser, shape, thickness, color. A 2 dp line under the chosen tool |
| Above the bottom bar | Opens with a second tap or with thickness and color: a slider, or the row of colors. Closes when you draw |

- **Shape** opens a menu: Line, Arrow, Rectangle, Circle, Filled rectangle, Filled circle. Drag from one corner to the other. Filled ones
  have the line around them too, so both kinds are the same size.
- **Lines snap** to level, upright and 45 degrees when they are less than three degrees off. That goes for a straightened pen line too.
- **Menu**: New drawing, Bring back last drawing, Save, Open drawing, Show all, Background color, Settings. What does nothing
  is left out. Full screen is an icon in the top row, or the menu would be too long.
- **New drawing** clears at once, with "Undo" in the message. It doesn't ask, because the old one is kept as the last drawing.
- **Save** asks in a box: Picture, SVG or Drawing, each with a line about it.
- **Open drawing** works like New drawing: what was on the canvas becomes the last drawing, with "Undo" in the message. Then it shows all
  of the drawing, because it can come from a phone with another screen.
- **Erase whole lines** is a switch above the tools, under the thickness of the eraser. One move is one step for undo. It takes only what can
  be seen: not a part that was rubbed out, and not what is under a filled shape.
- **A tap** with two fingers undoes, with three it redoes. Two must be quick: down together and up within 0.3 seconds, without moving.
  Three get 0.7 seconds and may slide a little, because three fingers are never that even (0.1.6 was too strict). Every finger that came
  down counts, also when another was up again by then. A message says "Undone" with a button to redo, or a tap that wasn't meant could
  take a line away unseen. Some phones use three fingers for a screenshot, and then only the button works.
- **Hold**: half a second of rest at the end of a pen line makes it straight, but only if it is nearly straight already. Until the
  finger is lifted, the end still follows it. So a rest after a straight part, at the corner of an "L", makes one line of it all: lift the
  finger there, or undo.
- **Full screen** hides the bars of Android too. The button in the corner or Back ends it.
- **Show all** zooms so that the whole drawing fits. On a canvas without edges it is easy to get lost.
- **Settings**: light theme (bars only, never the canvas), grid, keep screen on, save without background, source code.

## How it works

- A drawing is a list of strokes: points, color, thickness, kind. Not a picture. So zooming stays sharp and undo costs nothing.
- Thickness is what you see on the screen when you draw. Zoomed in, a line comes out finer on the canvas.
- On the screen no line gets thinner than 1.5 pixels, or drawings would fade away far out. Saved pictures don't do that.
- The eraser removes what is under it and doesn't paint with the background color. So the background can be changed later.
- Finished strokes are kept as a picture for the current view, and only the stroke under the finger is drawn again. Otherwise the app
  gets slower with every line. After a move or a zoom that picture is made again, away from the main thread.
- Points between two screen updates are used too (`historySize`), or quick curves get corners.
- If a second finger comes down right after the first, the short line already begun is thrown away.
- The drawing is saved in the app's own folder after every stroke, away from the main thread, first to a new file and then
  renamed. A crash can't leave half a file.
- Saved picture: PNG, cropped to the drawing plus a margin, in `Pictures/Draw`. The longest side is at most 4096 pixels, because a
  canvas without edges could ask for more memory than the phone has.
- The last drawing has a file of its own. The file of the drawing points to it, and is written after it: whenever the app is stopped,
  both are there.
- SVG: Android's own window asks where to put it, so no access to files is needed. There is no eraser in SVG, so erased lines get a
  mask.
- A `.draw` file is the same as the file in the app's own folder. Android knows no type for it, so "Open drawing" shows all files, and the
  app looks at the first bytes.
- The grid is 32 dp wide at first and belongs to the canvas. Zoomed out or in, every second line goes or comes.
- Sharing gives the other app the same PNG, through a `FileProvider`.

## Files

| File | What is there |
|---|---|
| `data/Stroke.kt` | Strokes and shapes, their edges, smoothing |
| `data/Drawing.kt` | The list, undo, redo, new |
| `data/Store.kt` | Reading and writing the drawing |
| `data/Export.kt` | PNG to photos and for sharing |
| `data/Svg.kt` | The drawing as SVG |
| `data/LinePicker.kt` | Which whole lines the eraser touches |
| `data/Settings.kt` | Settings |
| `ui/CanvasView.kt` | Fingers, view, drawing |
| `ui/DrawPage.kt` | Top row, bottom bar |
| `ui/Panels.kt` | Thickness and colors |
| `ui/Screens.kt` | Which page is shown, and the settings |
| `ui/Theme.kt`, `Parts.kt`, `Controls.kt`, `Messages.kt` | Copied from the design skill |

## Steps

1. **Start and draw**: project, look, canvas, pen, eraser, thickness, undo and redo, move and zoom, the drawing is kept.
2. **Colors and shapes**: colors, own color, background, line, arrow, rectangle, circle.
3. **Out**: save to photos, share, new drawing with undo, show all, settings.
4. **Check**: tests for undo, saving, cropping and the eraser. TalkBack labels, largest font size, 360 dp wide. Icon.
5. **First APK**, arm64, only after a yes from the owner. Then try it on the phone: how a line feels can't be tested any other way.
6. **More**: the additions of 28 December 2026.

## Releases

Only when the owner asks. The text is in `docs/RELEASE.md` and has only the news of that version. GitHub builds, signs and publishes when
`android.yml` is started by hand with "release". A push never publishes. Older releases stay.

## For the build

This PC has Android platform 34 and 36, but the app needs 37.1. It also needs Gradle 9.9.4. Both have to be downloaded once
before a local build.
