# DVD Anti-Aliasing

The `fix/dvd-antialias-filter` branch adds an optional FFmpeg spatial anti-aliasing pass for DVD/VOB conversions.

Levels:
- Off: preserve source pixels.
- Light: conservative edge smoothing.
- Advanced: moderate smoothing with unsharp compensation.
- Cinema: stronger smoothing with detail compensation.

The filter is independent from temporal denoising and cadence processing. It is validated against the selected source before conversion. The ripper exposes the same levels in advanced settings.

The build workflow validates unit tests and packages a debug APK for installation testing.
