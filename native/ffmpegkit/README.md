# Custom FFmpegKit with DVD-Video demuxer

The Android build compiles pinned VideoLAN sources for the active NDK ABI:

- libdvdread 6.1.3
- libdvdnav 6.1.1
- FFmpegKit-maintained 8.1 LTS / FFmpeg n8.1.4

The FFmpeg configuration must enable GPL and both external libraries. FFmpeg n8.1.4 writes component switches to `src/ffmpeg/config_components.h` (not `config.h`); CI validates `CONFIG_DVDVIDEO_DEMUXER` there. The custom library scripts are consumed by FFmpegKit's custom-library build interface; the resulting AAR is then packaged by the Android app.

The DVD-Video demuxer does not decrypt CSS-protected discs. It can read unencrypted DVD-Video ISO images and directory structures. A build is not considered complete until CI checks the delivered AAR's FFmpeg demuxer list for dvdvideo and the app's own FFmpeg runtime reports it.
