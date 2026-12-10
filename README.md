# DroidScan

A local-first 3D scanner for Android. Capture objects with your phone's camera, reconstruct
them into a mesh **entirely on the device** (no cloud, no upload), clean the result up,
and export it with or without textures.

## Features

- **ARCore depth capture** — live camera preview, automatic RGB-D keyframe capture while
  you move around the object (raw depth where the device supports it, smoothed depth otherwise)
- **On-device reconstruction** — depth frames are fused into a TSDF voxel volume, then a mesh
  is extracted with marching tetrahedra (all in a background thread with progress UI)
- **Mesh cleanup** — Laplacian smoothing, vertex-clustering simplification, stray-component
  removal, and small-hole filling, all adjustable with sliders
- **Export with or without textures** — OBJ (+MTL/PNG), PLY (vertex colors), and GLB
  (binary glTF with an embedded texture atlas, or geometry-only with vertex colors)
- **Scan library** — saved scans persist on the device in app-private storage and can be
  re-exported or shared at any time

## Requirements

- A device supported by **ARCore with the Depth API** (see Google's
  [supported devices list](https://developers.google.com/ar/devices)). Depth must be
  supported; without it scanning cannot run.
- Android 7.0+ (API 24), OpenGL ES 3.0 class GPU.

## Build

1. Open the project in **Android Studio** (Koala or newer recommended) — it will pull the
   Gradle wrapper and dependencies automatically on first sync.
2. Connect a device and press **Run**.

No third-party native libraries; reconstruction runs in plain Kotlin.

## How to scan

1. On Home, tap **New Scan** and grant camera access.
2. Move the phone slowly until ARCore reports tracking. Pick a volume resolution
   (64³ = fast/coarse … 128³ = slow/detailed).
3. Tap **Scan** and circle the object, keeping 0.3–1 m distance. Keyframes are captured
   automatically every ~3 cm of movement (max 180). Tap again to pause.
4. Tap **Reconstruct** — fusion and meshing run on the phone (typically seconds to a
   few minutes depending on resolution and keyframe count).
5. On the Cleanup screen tune smoothing / simplification / hole filling, **Apply**,
   then **Save to library** or **Export…** (choose format and texture on/off).

Exports land in the app's private `files/exports` directory and can be shared via the
system share sheet (OBJ, PLY, GLB).

## How it works

```
ARCore (RGB + depth + pose)          capture/ArScanner.kt, Keyframe.kt
        │
TSDF volume fusion                   recon/TsdfVolume.kt
        │
Marching tetrahedra → mesh           recon/MarchingTetrahedra.kt
        │
Cleanup (smooth/decimate/holes)      cleanup/MeshCleanup.kt
        │
Texture baking (vertex colors,       texture/TextureBaker.kt
triangle atlas from keyframes)
        │
Exporters: OBJ/MTL/PNG, PLY, GLB    export/
        │
Local scan library (binary format)  storage/ScanRepository.kt
```

- The voxel volume is placed around the camera path with a size estimated from the
  average observed depth; the TSDF truncation is 4 voxels.
- Mesh normals come from the TSDF gradient, which gives smooth shading without
  post-hoc estimation.
- Textured export bakes a triangle atlas: every face gets a small cell in a square
  texture that is rasterized by sampling the best-viewing keyframe, so no external
  UV-unwrapping library is needed.
- All computation happens on-device; nothing ever leaves the phone.

## Limitations

- Reconstruction quality depends on ARCore depth quality; very dark, reflective, or
  featureless surfaces scan poorly.
- The atlas is per-face (no seamless UV charts), so textures are usable but not
  production-grade UV mapping.
- High volume resolutions (128³) with many keyframes take a while on mid-range phones.
