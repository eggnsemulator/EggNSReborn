<!--
# SPDX-FileCopyrightText: Copyright 2025 Eden Emulator Project
# SPDX-License-Identifier: GPL-3.0-or-later

# SPDX-FileCopyrightText: 2018 yuzu Emulator Project
# SPDX-License-Identifier: GPL-2.0-or-later
-->


<p align="center">
  <img src="dist/eggns/eggns_logo.png" alt="Egg NS Reborn" width="240">
</p>

<h1 align="center">Egg NS Reborn</h1>

<p align="center"><b>An experimental Nintendo Switch and Switch 2 emulator for Android.</b></p>

Egg NS Reborn is built on [Hokkaido](https://github.com/pavelgajdo/Hokkaido) by pavelgajdo, which continues the work of yuzu, Sudachi, Eden, Eglantine and Lichii. It keeps Hokkaido's emulation core and its built-in Banana Native engine, with a new name, a new logo, and a dark interface based on the logo's colors.

This is an independent, experimental project. It is not affiliated with Nintendo or with the projects it builds on.

## Download

- **Releases:** [github.com/eggnsemulator/EggNSReborn/releases](https://github.com/eggnsemulator/EggNSReborn/releases). Download the `.apk` from the latest `android-*` release and install it on your phone. You may need to allow installs from your browser or file manager.
- **Test builds:** the `android-latest` pre-release is rebuilt automatically from every push to `main`.

Requirements: an arm64 phone with Android 13 or newer and Vulkan 1.3. **Games, keys and firmware are not included.** Only use games and system files you have dumped yourself from hardware you own.

Egg NS Reborn's app ID is `com.eggns.reborn`, so it installs next to Hokkaido instead of replacing it.

## Look and feel

Egg NS Reborn has a minimal dark interface: a Home screen with the game to continue and rows of your games, a Library with search and Switch / Switch 2 filters, a page for each game, and a More tab for settings. Tapping a game opens its page; a long press starts it straight away. The on-screen controller is drawn as see-through outlines so the game stays in view.

| Color | Hex | Used for |
|---|---|---|
| Background | `#1A1A1A` | Screens, splash screen and icon tile, with lighter greys for cards |
| Red | `#FF5556` | The main action on each screen (Play, Continue) and the selected tab |
| Blue | `#00CCED` | Only the Switch 2 label and finished setup steps |
| Yellow | `#FFC61B` | Only the favorite star and warnings |

Text uses [Inter](https://github.com/rsms/inter) (SIL Open Font License). Dark mode is the default; Settings › Theme still offers light mode and the other color sets.

## Two engines

| | Egg NS Reborn | Banana Native |
|---|---|---|
| How it runs a game | Emulates the Switch 2's CPU (NCE) and GPU | Rewrites the game's code once ("Prepare") and runs it natively; draws through Vulkan |
| Games | Any game, with varying results | Only the games it has a profile for |
| First start | Starts at once | Prepares a pack from your dump first, which takes a few minutes |
| GPU on Xclipse phones | Samsung's driver or a custom RADV build | A custom RADV build (Samsung's driver has no placed memory maps) |

- **Choosing:** Game properties › **Engine**: Auto, Egg NS Reborn or Banana Native. Auto picks Banana Native for the games its profiles call playable (Donkey Kong Bananza, Pokémon Pokopia, Mario Kart World, Fire Emblem: Fortune's Weave, Star Fox) and Egg NS Reborn for the rest. The games Banana Native is still bringing up are offered as **Banana Native (experimental)**.
- **Shared:** the GPU driver (the game's own, else the global one), the save folder, and the resolution scale (1x is 1920x1080).
- **In game:** Back or the controller's menu button opens Egg NS Reborn's menu on both engines. On Banana Native, Quick settings shows all of its in-game settings, live.
- **Game options:** Game properties › **Banana Native options** has full vegetation, the RAM saver (and its Strong level) and soft textures; **Build all shaders now** translates a game's whole shader set at once.
- **One APK:** Banana Native is built in. Its own launcher never shows, and nothing else needs installing.
- **Coming from the Banana Native app:** export the game's pack there (Manage › Export pack…), then in Egg NS Reborn use Game properties › **Import Banana Native pack**, so the game doesn't need preparing again.

## Game status

| Game | Engine | Status |
|---|---|---|
| The Legend of Zelda: Ocarina of Time (Switch 2) | Banana Native (experimental) | Playable on the S26 with the custom RADV driver. Egg NS Reborn sets it up for that phone: mesh draws through compute, Hold 60 fps, and lighter textures and memory pools on 12 GB phones. Some distant textures can show pink. |
| The Legend of Zelda: Ocarina of Time (Switch 2) | Egg NS Reborn | Playable. Use 0.5x resolution; 16 GB of RAM recommended. It is no longer optimized for 12 GB phones, where it can run out of memory. |
| Pokémon Pokopia | Banana Native | Playable at 1x resolution, with the save shared with the Egg NS Reborn engine. |
| Pokémon Pokopia | Egg NS Reborn | Playable, also on 8 GB phones, with its sky (since 0.6.6), and with even frames since 0.7.1. It runs slower on the S26 than on the S24. |
| Donkey Kong Bananza | Banana Native | Prepares and starts. |
| Fire Emblem: Fortune's Weave | Egg NS Reborn | Playable. Use 0.5x resolution and leave "Present a frame ahead" on Auto. |
| Orbitals (Global Friends Pass) | Egg NS Reborn | Boots into gameplay. |
| Fast Fusion | Banana Native (experimental) | Plays well on the S26 with the custom RADV driver (since 0.8.0). Use Game properties › Build all shaders now first, or text and menus show as purple boxes. |
| Fast Fusion | Egg NS Reborn | Goes into races, but at low frame rates (the game runs in slow motion). |

Only results tested on the phones above are listed here. (Results inherited from Hokkaido 0.8.1.)

## Recommended settings

- **System:** Handheld mode.
- **CPU:** NCE backend.
- **Graphics:** 0.5x resolution on the Egg NS Reborn engine. Install a custom RADV driver if your phone has an Xclipse GPU; Banana Native needs one there.
- **Banana Native:** run a game's first Prepare on the charger. Expect missing objects and pop-in in the first sessions while its shaders build; each one is built only once.
- Close other apps before starting a game: Android closes games when memory runs low.

## Reporting problems

[Open an issue](https://github.com/eggnsemulator/EggNSReborn/issues) with:

- your phone model, Android version and GPU driver;
- the game and what happened (screenshots help);
- the engine the game ran on;
- the log from the affected session: `Android/data/com.eggns.reborn/files/log/eggns_log.txt` for the Egg NS Reborn engine, or the game's newest log in `Android/data/com.eggns.reborn/files/logs/` for Banana Native (`com.eggns.reborn.relWithDebInfo` for test builds).

Check logs for personal information before uploading. Never upload games, keys, firmware or account data.

### Diagnostic switches

Android can't pass environment variables to an app, so Egg NS Reborn reads them from `Android/data/<app id>/files/env.txt`, one `KEY=VALUE` per line (`#` starts a comment). They take effect the next time the app starts. The available switches are listed in [AGENTS.md](AGENTS.md#debugging-tools). Leave the file empty for normal play: most switches slow the emulator down.

Banana Native reads its own `DM_*` switches from `env.txt` too, or from `env-<title ID>.txt` for one game, at the game's next start. Its switches are listed in Banana Native's `docs/env_switches.tsv`.

## Building

```bash
cd src/android
./gradlew assembleMainlineRelWithDebInfo
```

You need the Android SDK, NDK 28.2 and CMake 3.22. The APK is written to `src/android/app/build/outputs/apk/mainline/relWithDebInfo/`. CI builds every push (see [.github/workflows/android.yml](.github/workflows/android.yml)). Pushing a tag named `android-<version>` publishes a release with the APK.

Banana Native's Android sources are in `src/android/banana/upstream/`, with Egg NS Reborn's changes as patches in `src/android/banana/patches/`. Its native libraries and assets come from the Banana Native release pinned in `src/android/banana/UPSTREAM.txt` (checked by SHA-256): the build downloads it, or takes a local copy with `-PbananaApk=<file>`.

- `tools/android/sync_bananative.sh <checkout> <tag> <apk> <url>` updates the embedded Banana Native to a release.
- `tools/android/build_bananative_native.sh <checkout> <folder> [title IDs]` builds Banana Native's game hosts from source; `-PbananaNativeLibs=<folder>` then puts them into the APK in place of the release's.

More documentation, inherited from upstream: [build guide](docs/Build.md), [coding guidelines](docs/Coding.md).

## Credits and license

Egg NS Reborn is a rebrand of [Hokkaido](https://github.com/pavelgajdo/Hokkaido) by pavelgajdo. Hokkaido continues the work of [Lichii](https://github.com/zortos293/Lichii) by Zortos and of Eglantine, Eden, yuzu and Sudachi, and their contributors, including Eglantine's original developer Camille LaVey.

[Banana Native](https://git.eden-emu.dev/Wick3dPhant0m/BananaNative) is by moceure and its contributors (MIT licence), led from 30 November 2026 by Wick3dPhant0m, based on [nxnative](https://github.com/seedds/nxnative) by seedds. Its frame generation uses Lossless Scaling's LSFG through Eden's port (GPL-3.0). Original copyright notices and third-party licenses are retained.

Egg NS Reborn is licensed under the GPL like the projects it is built on. See [LICENSE.txt](LICENSE.txt) and the source files for the applicable license terms.
