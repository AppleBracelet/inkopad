<p align="center">
  <img src="icon.jpg" alt="App Icon" width="128" height="128"> </p>

# Inkopad

**Inkopad** is a lightweight, local-first Android companion app for creating and editing handwritten diagrams, sketches, and visual notes on **E-Ink tablets (Bigme B7 Pro Color)** and **conventional Android devices (Samsung / OLED)**.

Unlike flat screenshot or canvas apps, every drawing created in Inkopad remains **permanently editable** — even after embedding it into **Obsidian**, **Joplin**, or **UpNote**, closing the app, or syncing across devices with **Syncthing**.

## Key Features

- **Low-Latency E-Ink & OLED Handwriting Engine**
  - Clean, flicker-free `IncrementalCanvasBackend` default tuned for **Bigme B7 Pro Color** with targeted dirty-rect active-layer clearing, speed-adaptive 1-Euro stabilization, arc-length EMA smoothing, end-pressure hold, capacitive spike filtering, and liftoff-hook rejection (defaults to 0% raw coordinates for natural, undistorted handwriting).
  - Android Jetpack Front-Buffered low-latency rendering + Motion Prediction for OLED/LCD screens, plus selectable `Direct Surface` and experimental `Bigme Native` backends in Settings.
  - Incremental off-screen dry layer cache (`DryLayerCache`) so active strokes never redraw the full canvas.
  - **Smart Palm Rejection & Edge-Back Guard**: Write naturally with a resting palm on screen, pan smoothly with 1 finger or pinch-zoom with 2 fingers, keep tool menus safe from accidental palm touches, and prevent accidental edge-back gestures while writing.
- **Drawing & 11-Brush Artistic Studio**
  - **Pen / Pencil / Calligraphy** with 3 customizable width profiles, independent per-tool **Smoothing (0–100%)**, **Stabilization (0–100%)**, and **Pressure** controls, an inline **Test Pad** inside tool menus, and a compact 2D spectrum color picker designed for color E-Ink displays.
  - **Highlighter** with Round & Rectangular tips and full spectrum palette.
  - **11-Brush Modular Artistic Engine**: Ballpoint Pen, Fountain Pen, Calligraphy Pen, Ink Brush, Graphite Pencil, Colored Pencil, Charcoal, Crayon, Highlighter, Watercolor, and Soft Pastel — featuring world-anchored deterministic paper grain textures, pressure/velocity/tilt dynamics, customizable presets (duplicate, delete custom, restore defaults), and versioned brush snapshots so drawings reopen with identical opacity and texture.
  - **Eraser & Clear Canvas**: Whole-stroke, Partial segment trimming, and exact Lasso Area eraser, plus quick Clear Canvas action.
  - **Vector Selector**: Freeform Lasso & Rectangle selection to move, scale, rotate, recolor, resize, copy, duplicate, or delete original strokes.
- **Canvas Layers, Pages & Images**
  - Per-page **Layers** with reorder (up/down), show/hide, lock/unlock, add, and delete — fully preserved in `.inkopad.svg` and Undo/Redo.
  - Multi-page documents, expandable canvas, customizable backgrounds (Blank, Lined, Grid, Dotted), and imported gallery images.
- **Permanent Open Format & Local-First Sync**
  - Open `.inkopad.svg` vector source format (viewable SVG + lossless embedded `<metadata>` with full brush definitions and stylus tilt/pressure data) and editable PNG (`zTXt` chunk).
  - Non-blocking crash-recovery drafts, recoverable Trash, local Version History snapshots, standalone **Local Folder Save** (SAF), and safe **Syncthing** conflict detection & resolution.
- **Note App Integration**
  - **Obsidian**: 1-tap SAF Vault linking with in-place updates (no duplicates), `inkopad://edit` deep links, and quick new-note creation.
  - **Joplin & UpNote**: Share/clipboard export + `inkopad://edit` deep-link copy.
- **E-Ink-First & Bilingual UI**
  - Zero-ripple, zero-overscroll, instant 1-frame E-Ink tool menus and compact popovers.
  - Light, Dark, E-Ink High Contrast, and Monochrome modes; Compact/Normal/Large top toolbar; full **English / Español** switcher.

## Roadmap

- [ ] **Double-tap 2-finger gesture to Undo**
- [ ] **Double-tap 3-finger gesture to Redo**
- [ ] **File explorer inside the app to navigate your notes**
- [ ] **Tags to organize your local notes**
- [ ] **support to click buttons with stylus**
- [ ] **UI improvements, including having a minimalist tool bar when page is in full**
- [ ] **Infinite canvas**
- [ ] **Paper sizes**
- [ ] Better support for more Bigme Devices.

## Building from Source

Requires Android Studio (JDK 17+ / JBR) and Android SDK (API 36, `minSdk 26`):

```bash
./gradlew assembleDebug testDebugUnitTest
```

The debug APK is generated at `app/build/outputs/apk/debug/app-debug.apk`.
