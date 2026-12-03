# Kirby's Return to Dream Land — Android ARM64 Native Port (BYOR)

An Android ARM64 port and launcher for the North American Wii release of **Kirby's Return to Dream Land** (`SUKE01`, revision 0), built on [ExpansionPak/DolRecomp](https://github.com/ExpansionPak/DolRecomp) and [ExpansionPak/RecompCore](https://github.com/ExpansionPak/RecompCore).

> **Bring Your Own ROM (BYOR):** This repository contains **zero Nintendo copyrighted code, binaries, disc images, or official artwork**. You must supply your own legally dumped North American Wii disc image (`SUKE01`, revision 0, `.rvz`, `.iso`, or `.wbfs`).

## Features

- **Native Kirby Engine (~3.3 MB Static ARM64 AOT + Selective Fastmem JIT)**: Statically recompiles the **entire HAL Laboratory Kirby game engine (`0x801a6a00–0x801aaa00 + 0x8024aa00–0x80709080`, >200 verified chunks)** to native ARM64 (ordinary traversal on Retroid Pocket Classic measured a 16.67 ms median frame interval, though transitions and first-use effects can take longer), with ARM64 `FPCR` sync gating and selective block-linking for low-level Wii SDK / MetaFortress ranges. Also includes selectable **Full Native (All)** and **Dolphin JIT** modes.
- **Anti-Glitch Audio Pipeline (Cubeb AAudio + Smooth Mixer)**: Enables native Android **AAudio** via Cubeb, `140 ms` cushion buffer, pitch-preserving audio stretch, and immediate smooth underrun fade in `Mixer.cpp` to reduce buzzing during transient slowdowns.
- **Interactive Kirby-Themed Launcher**: Full **Touch + Gamepad** (`D-Pad`, `A`/`B`, `L1`/`R1` tab switching, `Start` to launch) multi-screen UI with live framing preview, display/aspect controls, graphics/audio & anti-stutter settings, CRT & custom shader selector, and Retroid control map.
- **Aspect-Ratio Framing Fixes**:
  - **Retroid Pocket Classic** uses the Native panel camera. The 3D projection follows the display aspect while preserving the Wii vertical field of view. The health bar and counters stay at the panel corners, while dialogue uses a proportional Wii canvas. The launcher migrates the former 31:27 preset and disables the widescreen stretch hack for this mode.
  - **Ultrawide (`21:9`) & Super Ultrawide (`32:9`)**: True Hor+ panoramic 3D view with uniform 16:9 UI safe-zone scaling so HUD, dialogue boxes, and menus stay proportional and intact while fullscreen passes fill the panel.
  - Standard `Original`, `16:9`, `4:3`, and `Stretch` modes also supported.
- **Post-Processing & CRT Shaders**:
  - Bundled lightweight Vulkan/GLES shaders: **CRT Trinitron (PVM)**, **CRT Flat Scanlines**, **CRT Curved TV**, **Dream Land Vivid (CAS OLED)**, **Star Glow** (soft highlights), **Handheld LCD**, **FXAA**, and **Toon Outline**.
  - Internal resolution choices include 4× Wii for faster GPUs.
  - Built-in **Import Custom Shader (`.glsl`)** picker for any Dolphin-compatible post-processing shader.
- **Anti-Stutter Vulkan Pipeline**:
  - Low-priority runtime async shader worker threads on Android (`nice +10`) after full-speed boot precompilation.
  - The Retroid preset uses a 150% emulated CPU clock and shorter ARM64 JIT blocks to reduce first-use transformation hitches.
  - One-tap **Optimal Smoothness Preset** (`Vulkan`, `Async Skip Drawing`, precompiled shader cache, multithreaded backend, EFB/XFB stutter-reduction defaults).
- **High-Refresh Motion Interpolation**: Optional `90–120 Hz` motion-compensated frame interpolation without speeding up Kirby's 60 Hz game physics.
- **Retroid Pocket Classic Sideways Wii Controls**: Pre-configured upright D-pad orientation (`A` Jump, `B` Inhale/Ability, `X` Guard, `R2` Shake, `B + R2` Super Inhale, `Start` Pause, `Select` Drop Ability).

## Quick Start

### Option A: Direct Sideload (No PC Build Required)
1. Download `Kirby-Return-to-Dream-Land-BYOR-v1.3.0.apk` from the [Latest Release](https://github.com/dawoodtogoo2020-code/kirby-return-to-dreamland-android/releases/latest) (zero Nintendo code or assets included).
2. Install the APK on your Android ARM64 device, open **Kirby Wii Native**, and select your own US `SUKE01` Wii disc dump (`.rvz`, `.iso`, or `.wbfs`).
3. Runs immediately via ARM64 JIT fallback with the full Kirby launcher, framing fixes, Retroid controls, and CRT shaders — and automatically activates Hybrid Native ARM64 if you later copy a compiled `libkirby_suke01.so` into `Android/data/local.retroid.kirbywii.debug/files/Modules/`.

### Option B: One-Command Installer (Full Hybrid Native ARM64 AOT Build)

### Prerequisites
- macOS or Linux with `git`, `python3`, `cmake`, `ninja`, and JDK 17+
- Android SDK (`ANDROID_HOME`) and Android NDK r28c (`ANDROID_NDK_HOME`)
- [decomp-toolkit (`dtk`)](https://github.com/encounter/decomp-toolkit/releases) on `PATH` (for full native module compilation)
- Your own legally dumped US `Kirby's Return to Dream Land` disc (`SUKE01`, rev 0)

### 1. Build & Install Full Hybrid Native ARM64 APK (Recommended)
```bash
git clone https://github.com/dawoodtogoo2020-code/kirby-return-to-dreamland-android.git
cd kirby-return-to-dreamland-android
chmod +x install.sh
./install.sh "/path/to/Kirby's Return to Dream Land (USA).rvz" --install
```
The installer verifies your `main.dol` SHA-256 (`f05f4c99e42ec4bcb32780a724088ced17dfc51c540f4c3a0e03411d7fe3a289`), builds `dolrecomp` if needed, translates your disc's executable to ARM64 `gSUKE01_recomp.so`, compiles the signed APK, and installs it over `adb`.

### 2. Fast BYOR Build (No Native Module Compile)
```bash
./install.sh --jit-only --install
```
Builds the full Kirby launcher, framing fixes, CRT shaders, and Retroid controls without needing `dtk` or compiling `gSUKE01_recomp.so` (falls back cleanly to ARM64 JIT; you can also drop a compiled `libkirby_suke01.so` into `Android/data/local.retroid.kirbywii.debug/files/Modules/` later).

### 3. First Launch on Android
1. Open **Kirby Wii Native** on your Android handheld or phone.
2. Select your US `SUKE01` disc image (`.rvz`, `.iso`, or `.wbfs`).
3. On a Retroid Pocket Classic, optimal Vulkan/framing/control defaults apply automatically — press **Start** or tap **▶ PLAY KIRBY**.
4. Use **Display** to switch aspect ratios or activate **CRT Shaders** / import custom `.glsl` shaders.

## Retroid Pocket Classic Benchmarks

Measured in Cookie Country 1-1 traversal (`Vulkan`, `1× Wii`, `Retroid Classic 1240×1080`, `Hybrid Native+JIT`, `Async Skip + Precompiled Shaders`):
- **Cold boot**: `4.3 s`
- **Internal frame times (warm pass, 1,015 frames)**: `59.94 FPS` · p50 `16.66 ms` · p95 `17.70 ms` · p99 `18.86 ms` · max `28.91 ms` · **0 frames > 33.4 ms**
- **SurfaceFlinger BLAST presentation (126 frames, shader off)**: `60.00 Hz` · p50 `16.67 ms` · p95 `16.68 ms` · p99 `16.69 ms` · max `16.69 ms` · **0 frames > 25 ms**
- **SurfaceFlinger BLAST presentation (125 frames, `CRT_Trinitron` active)**: `60.00 Hz` · p50 `16.67 ms` · p95 `16.69 ms` · max `16.73 ms` · **0 frames > 25 ms**

## Credits & License

AI tools assisted with code, documentation and original launcher artwork.

Licensed under **GPL-2.0-or-later**. Built on top of:
- [ExpansionPak/DolRecomp](https://github.com/ExpansionPak/DolRecomp) & [ExpansionPak/RecompCore](https://github.com/ExpansionPak/RecompCore)
- [Dolphin Emulator](https://github.com/dolphin-emu/dolphin)
- [encounter/decomp-toolkit](https://github.com/encounter/decomp-toolkit)
