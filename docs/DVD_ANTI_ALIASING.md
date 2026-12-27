# DVD Edge and MPEG Cleanup

The optional DVD cleanup chain is designed to address two different defects without applying a frame-wide Gaussian blur:

1. **MPEG blocking:** FFmpeg `deblock` targets block-boundary artifacts.
2. **Small edge irregularities:** FFmpeg `bilateral` applies low-strength, edge-aware smoothing to the luma plane only.
3. **Detail recovery:** FFmpeg `cas` applies restrained contrast-adaptive sharpening to luma.

Profiles:
- Off: preserve source pixels.
- Light: weak deblocking, subtle bilateral luma smoothing, low CAS.
- Advanced: stronger deblocking and moderate edge-aware luma smoothing.
- Cinema: strongest available profile; inspect fine grain and textures.

The filter chain is applied before output scaling and is available in both the main converter and DVD ripper. It remains independent from IVTC, deinterlacing, frame-rate conversion, and color processing.

This is conventional FFmpeg processing, not AI reconstruction. The bilateral stage is edge-preserving, not a guarantee of eliminating every aliasing artifact; its effect must be judged on real DVD material. Stronger settings may still alter fine texture, so compare a short preview before converting a full title.

The app probes the selected source with the exact filter chain before starting conversion. It refuses the effect if any required filter is unavailable or if the source probe fails.
