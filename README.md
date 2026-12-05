# PrivateView (Fabric, Minecraft 1.21.11, client-side only)

Personal video screens only you can see. Wall screens, floating screens, resizable from 0.1 to 128 blocks.

## STATUS
Compiles, builds on GitHub, and a test client starts with the mod loaded. Not yet tested inside a world (screens,
video playback, sound). Fixes made for the first build against Minecraft 1.21.11 / Fabric API 0.141.1:
- Fabric's world-render events moved to `net.fabricmc.fabric.api.client.rendering.v1.world` ([D])
- `RenderLayer.getEntityCutoutNoCull` -> `RenderLayers.entityCutoutNoCull` ([D])
- `CommandEncoder.writeToTexture` takes the frame as a `ByteBuffer` ([B])
- JavaCV 1.5.12 has no `SampleMode.INTERLEAVED`; `SampleMode.SHORT` gives the same interleaved 16-bit audio
- yarn `1.21.11+build.4`, loader `0.18.4`, Fabric API `0.141.1+1.21.11`

## Build
Requirements: JDK 21, Gradle 9+ (or open the folder in IntelliJ IDEA and let it import).

    gradle wrapper --gradle-version 9.2.1      # once, creates ./gradlew
    ./gradlew build                            # Windows: gradlew.bat build

The JAR is `build/libs/privateview-1.0.0.jar` (not the `-dev`, `-dev-shadow` or `-sources` ones).
It bundles FFmpeg for Windows x64, macOS Apple Silicon and macOS Intel (about 70 MB). For a smaller jar for
one machine: `./gradlew build -PpvPlatforms=windows-x86_64` (or `macosx-arm64`, `macosx-x86_64`).
Test in a dev client: `./gradlew runClient -PpvPlatforms=windows-x86_64`.

Install: put the JAR in `.minecraft/mods` with Fabric Loader 0.18.1+ and Fabric API for 1.21.11.
Server needs nothing.

## Use
Right Shift opens the menu (rebind in Controls > PrivateView). Tip: GUI scale 2 or 3 gives the menu room.
- Create: Wall Screen (aim at the side of a wall block) or Floating Screen (in front of you), pick a start size.
- My Screens > Size: width/height sliders (logarithmic - fine at small sizes, long reach for cinema walls),
  typed values, -1 / -1/16 / +1/16 / +1 buttons, ratio lock, snap to 1/16 block, anchor (which edge stays put),
  quick sizes Tiny/Small/Medium/Large/XL, shapes Video/16:9/21:9/4:3. The world stays visible: live preview.
- My Screens > Position: X/Y/Z, rotation, tilt, Face me, Move to crosshair, step size.
- My Screens > Video: file or link, Load, Browse, Play/Pause, Restart, Loop, timeline, volume.
- Library: saved files and links; drag & drop video files onto the window to add them.
- Settings: master volume, render distance, quality cap (360-1080p), hide all, pause when not visible.

Video: local MP4/MOV/WebM/MKV/AVI and direct links (.mp4, .webm, .m3u8). Page links like YouTube work
only if `yt-dlp` is installed (set its full path in Settings on macOS). Broken files/links show a red-bordered
placeholder with the reason, never a crash.

## Privacy
Client-only: no packets, entities, blocks or server code. Rendering is local. Videos are decoded locally and
never uploaded. Everything is stored in `config/privateview/screens.json`, per world/server and dimension.
Online videos are fetched by your own game directly from the link's host, like a browser would.

## Performance design
One decoder thread per *visible* screen. Screens out of range, outside the view cone, or seen from behind a
wall are not drawn and their decoders pause after 0.75 s (audio too). Unseen for 30 s: decoder and audio are freed
and the position is remembered. Decoding is capped (default 720p) using FFmpeg's scaler; frames upload to the GPU
without per-pixel Java work. Known limit: there is no occlusion test, so a screen behind a wall of blocks that is
inside your view cone still counts as visible.

## If the build fails (1.21.11 API spots)
Each is marked in the code with a letter tag:
- [A] `TextureHolder`: `new NativeImageBackedTexture(String, int, int, boolean)` - constructor shape may differ.
- [B] `TextureHolder`: `CommandEncoder.writeToTexture(GpuTexture, IntBuffer, NativeImage.Format, mip, depth, x, y, w, h)` -
      may take a ByteBuffer, or only a NativeImage (fill one and use `writeToTexture(tex, image)`).
- [C] `ScreenRenderer`: `Camera#getCameraPos()` (older name `getPos()`).
- [D] `ScreenRenderer`: `RenderLayer.getEntityCutoutNoCull(Identifier)` and drawing through `ctx.consumers()` in
      `WorldRenderEvents.AFTER_ENTITIES`. If quads don't appear, try `BEFORE_TRANSLUCENT` or submit through
      `ctx.commandQueue()` (`submitCustomGeometry`).
- [E] `PrivateViewClient`: `KeyBinding.Category.create(Identifier)` (1.21.9+ key categories).
Also: if Gradle can't find `yarn 1.21.11+build.1`, use the newest build listed at fabricmc.net/develop.
The `com.gradleup.shadow` plugin version may need bumping.

## First-run test checklist
1. Create a Wall Screen on a wall; you should see a dark placeholder with a blue border.
2. Resize with every control; the border should follow live. 3. Load a short MP4: picture and sound.
4. Look away for a second: video pauses; look back: it resumes. 5. Try a bad path and a bad URL: red placeholder + message.
6. Quit and reload the world: screens are restored.
