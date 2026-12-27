# DVD MPEG Artifact Cleanup

The optional DVD cleanup pass no longer uses a global Gaussian blur. It targets MPEG block boundaries and then applies restrained contrast-adaptive sharpening.

Profiles:
- Off: preserve source pixels.
- Light: weak 8x8 deblocking with subtle CAS recovery.
- Advanced: standard-strength deblocking with moderate CAS.
- Cinema: stronger deblocking and adaptive detail recovery; inspect grain-heavy scenes.

The pass is applied before scaling and remains independent from IVTC, deinterlacing, temporal cadence conversion, and color conversion. The selected chain is tested against the actual source before conversion. Both the main converter and DVD ripper use the same profiles.

This is a conventional FFmpeg restoration pass, not AI reconstruction. It can reduce visible block boundaries, but cannot recreate detail already discarded by the MPEG encoder. Stronger settings may alter fine grain or texture, so compare a short sample before processing a full title.

The build workflow validates unit tests and packages a debug APK for installation testing.
