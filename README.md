<p align="center">
  <img src="icon.jpg" alt="App Icon" width="128" height="128"> </p>

# Inkopad

**Inkopad** is a lightweight, local-first Android companion app for creating and editing handwritten diagrams, sketches, and visual notes on **E-Ink tablets (Bigme B7 Pro Color)** and **conventional Android devices (Samsung / OLED)**.

Unlike flat screenshot or canvas apps, every drawing created in Inkopad remains **permanently editable** — even after embedding it into **Obsidian**, **Joplin**, or **UpNote**, closing the app, or syncing across devices with **Syncthing**.

## Key Features

- **Low-Latency E-Ink & OLED Handwriting Engine**
  - Direct Surface E-Ink backend (`SurfaceHolder.lockCanvas(dirtyRect)`) tuned for Bigme B7 Pro Color.
  - Android Jetpack Front-Buffered low-latency rendering + Motion Prediction for OLED/LCD screens.
  - Incremental off-screen dry layer cache (`DryLayerCache`) so active strokes never redraw the full canvas.
- **Drawing & Sketchbook Tools**
  - **Pen / Pencil / Calligraphy** with 3 customizable width profiles, stylus pressure support, and tap-friendly 2D spectrum color picker (designed for E-Ink color displays).
  - **Highlighter** with Round & Rectangular tips and full spectrum palette.
  - **Artistic Brushes**: Charcoal, Watercolor, Ink Brush, and Soft Pastel.
  - **Eraser**: Whole-stroke, Partial segment trimming, and exact Lasso Area eraser.
  - **Vector Selector**: Freeform Lasso & Rectangle selection to move, scale, rotate, recolor, resize, copy, duplicate, or delete original strokes.
- **Canvas Layers, Pages & Images**
  - Per-page **Layers** with reorder (up/down), show/hide, lock/unlock, add, and delete — fully preserved in `.inkopad.svg` and Undo/Redo.
  - Multi-page documents, expandable canvas, customizable backgrounds (Blank, Lined, Grid, Dotted), and imported gallery images.
- **Permanent Open Format & Local-First Sync**
  - Open `.inkopad.svg` vector source format (viewable SVG + lossless embedded `<metadata>`) and editable PNG (`zTXt` chunk).
  - Non-blocking crash-recovery drafts, recoverable Trash, local Version History snapshots, and safe **Syncthing** conflict detection & resolution.
- **Note App Integration**
  - **Obsidian**: 1-tap SAF Vault linking with in-place updates (no duplicates), `inkopad://edit` deep links, and quick new-note creation.
  - **Joplin & UpNote**: Share/clipboard export + `inkopad://edit` deep-link copy.
- **E-Ink-First & Bilingual UI**
  - Light, Dark, E-Ink High Contrast, and Monochrome modes; Compact/Normal/Large top toolbar; instant **Español / English** switcher.

## Building from Source

Requires Android Studio (JDK 17+ / JBR) and Android SDK (API 36, `minSdk 26`):

```bash
./gradlew assembleDebug testDebugUnitTest
```

The debug APK is generated at `app/build/outputs/apk/debug/app-debug.apk`.
