# SPDX-FileCopyrightText: Copyright 2026 Egg NS Reborn contributors
# SPDX-License-Identifier: MIT
# libnxloader.so: the DroidPlay game activity's library (loader.c). The game's host comes with the imported game.
cmake_minimum_required(VERSION 3.22)
project(droidplay_loader C)
add_library(nxloader SHARED loader.c)
target_compile_options(nxloader PRIVATE -O2 -Wall -fvisibility=hidden)
target_link_libraries(nxloader log android dl)
target_link_options(nxloader PRIVATE -Wl,--no-undefined -Wl,-z,max-page-size=16384)
