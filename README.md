# Voxnib

Native Android 3D voxel editor with a **C++20 NDK engine**, **OpenGL ES 3.0 PBR viewport**, built-in **Cycles-style path tracer**, **in-app Voxnib AI chat**, and an on-device **MCP server** (port `38422`).

Built with Kotlin + Jetpack Compose, Material 3, C++20, and OpenGL ES 3.0.

## Highlights

- **3D Voxel Engine (C++20 NDK)**
  - Up to `128×128×128` voxel volumes with **layers** (visibility/lock) and **animation frames** (duration + playback).
  - Greedy meshing with ambient occlusion (AO) and per-swatch PBR materials (`matte`, `metal`, `emissive` with emission `0..3.0`).
  - Sculpting tools: `fill_box`, `fill_sphere`, `fill_cylinder`, `set_voxels`, `paint_voxels`, `flood_fill_3d`, `extrude_face`, `hollow_model`, `mirror_model`, 3D selection box (move / rotate / flip / crop), 3D symmetry (`X`/`Y`/`Z`), and atomic Undo/Redo transactions (`batch_calls`).
  - Custom 3D stamps library and autosaved project gallery.
- **Rendering & Export**
  - Real-time OpenGL ES 3.0 viewport with ShaderMod presets, time-of-day lighting, AO, grid, and 3D slice cursor.
  - Built-in CPU path tracer (**Render Photo**) for stills and animated 360° turntable GIFs.
  - **MagicaVoxel `.vox` I/O** with **`MATL` material chunk persistence** (`_type`, `_emit`, `_metal`, `_rough`) across autosave reloads, manual Save/Open, and MCP `export_vox` / `import_vox`.
  - Exports **`.obj` + `.mtl`**, **`.glb` (glTF 2.0 binary)**, **isometric/perspective `.png`**, and **360° turntable `.gif` (GIF89a)**.
- **In-App Voxnib AI Chat**
  - Drives all **50 live MCP tools** in-process via `McpBridgeService.protocol` — no Termux or external server required.
  - Accessible from the **sparkle icon** in the top bar, **Studio Menu → STUDIO & MCP → Voxnib AI**, and the **Termux MCP Bridge** sheet (**Open In-App AI Chat**).
  - OpenAI-compatible SSE streaming client (`HttpURLConnection`, JSON fallback, `<think>` / `reasoning_content` extraction, throttled `StreamBuffer` UI updates, **Reasoning Effort** picker, `keepScreenOn` while streaming, stop/cancel, sanitized errors).
  - Provider presets: **OpenAI**, **OpenRouter**, **DeepSeek**, **Token Harbor**, **Gemini (OpenAI-compat)**, **Ollama / Local**, and **Custom** — with native Gemini `/v1beta/models` listing and URL normalization.
  - API keys encrypted at rest with **Android Keystore (AES-256-GCM)**; HTTPS enforced with cleartext HTTP allowed only for `localhost`, `127.0.0.1`, and `10.0.2.2`.
  - **Pro Mode**: full 50-tool catalog, `ProceduralVoxelEngine` (`render_procedural_animation` JSON spec for multi-layer/multi-frame 3D scenes & PBR materials in one Undo step), 16-step floor, transient network auto-retry (`1s`/`2s`), and `PRO` header badge.
  - Curated 22-tool compact 3D set (or full 50-tool catalog), **Voxel Craft & Quality Guide**, live model context (`get_model_info` + `voxnib://model/palette`), `render_view` vision feedback, optional **Attach 3D render PNG**, and a 3-strike circuit breaker.
- **Termux MCP Bridge (50 tools, 4 resources, 3 prompts)**
  - Binds to `http://127.0.0.1:38422/mcp` inside a `dataSync` foreground service with optional bearer token.
  - Resources: `voxnib://model/info`, `voxnib://model/palette`, `voxnib://model/preview.png`, `voxnib://server/tools`.
  - Prompts: `voxel_character`, `isometric_room`, `lowpoly_prop`.
- **Workspace & Themes**
  - 12 built-in themes, adjustable UI scale (`70–125%`), and docked side panel on wide/landscape displays.

## Build

Requires **JDK 17**, **Android SDK (API 34)**, **Build Tools `34.0.0`**, **NDK `26.1.10909125`**, and **CMake `3.22.1`**.

```bash
./gradlew testDebugUnitTest assembleDebug
```

ABIs built: `arm64-v8a`, `armeabi-v7a`, `x86_64`.

## Releases

Prebuilt APKs are published on GitHub Actions under [Releases](https://github.com/askairt/Voxnib/releases) whenever a `v*` tag is pushed.

### Recent Changes

- **v0.3.1** — Fixed the Android 11 (API 30) top bar being covered by an opaque system-bar scrim while remaining touchable; system bars are now transparent with contrast enforcement disabled.
- **v0.3.0** — Added **Pro Mode** (`ProceduralVoxelEngine` + `render_procedural_animation` MCP tool, full 50-tool mode, 16-step floor, transient network auto-retry, `PRO` badge), **Reasoning Effort** picker, `keepScreenOn` during streaming, Gemini model fetch & URL normalization, throttled thinking stream rendering, and typed/flexible MCP `batch_calls`.
- **v0.2.1** — Persist palette materials (`emissive`, `metal`, `matte`, roughness) across app reload, `.vox` Save/Open, and MCP `export_vox`/`import_vox` via MagicaVoxel `MATL` chunks; added README.
- **v0.2.0** — Added in-app Voxnib AI chat (OpenAI-compatible SSE streaming, Keystore-encrypted keys, 49 MCP tools in-process, compact 21-tool mode, voxel craft guide, `render_view` vision feedback).
- **v0.1.0** — Initial native Android release with C++20 voxel engine, PBR ShaderMod viewport, Cycles path tracer, and Termux MCP bridge.

## Project Layout

```text
app/src/main/cpp/engine/
  jni_bridge.cpp            JNI bindings to NativeVoxelEngine
  voxel_document.h/.cpp     Volume, layers, frames, palette, materials, undo/redo
  voxel_mesher.h/.cpp       Greedy meshing, AO, emissive lighting
  voxel_pathtracer.h/.cpp   CPU path tracer for Render Studio
  voxel_tools.h/.cpp        3D sculpting & selection operations
  vox_io.h/.cpp             MagicaVoxel .vox I/O (SIZE/XYZI/RGBA/MATL) & OBJ export
app/src/main/java/com/voxnib/studio/
  ai/                       AiChatViewModel, AiSettings/Store, AiEndpoints, OpenAiCompatClient, McpToolAgent, ProceduralVoxelEngine, ThinkingTextFormatter
  engine/                   NativeVoxelEngine, VoxelCommandTarget
  mcp/                      McpProtocol (50 tools), McpHttpServer, McpBridgeService
  storage/                  AutosaveManager, GlbExporter, GifEncoder, TurntableGifExporter, StampLibrary
  ui/                       StudioScreen, AiChatSheet, AiSettingsSheet, McpBridgeSheet, RenderStudioSheet, ...
  viewport/                 VoxelCanvasView (GLES 3.0), VoxelSoftwareRenderer, CameraBridge
app/src/test/java/com/voxnib/studio/
  ai/                       McpOpenAiSchemaConverterTest, McpToolAgentTest
  mcp/                      McpProtocolTest
  storage/                  GifEncoderTest
```

## Credits

UI patterns, MCP bridge architecture, and the in-app AI chat design are adapted from [Bitnib](https://github.com/askairt/bitnib-android) by the same author.
