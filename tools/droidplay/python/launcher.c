// SPDX-FileCopyrightText: Copyright 2026 Egg NS Reborn contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Python as a program (libdpython.so in the app's native library folder, where Android lets an app run programs): DroidPlay's
// tools run in processes of their own, as on a computer. DroidPlayPython.kt sets PYTHONHOME to the unpacked standard library.
// A process started with a bare environment (a tool that clears it for a child) finds it by itself: the app's data folder,
// from this program's path (/data/app/<…>/<package>-<…>/lib/arm64/) and the Android user of its uid, holds
// files/droidplay/current, the link DroidPlayPython.kt keeps to the unpacked home.
#include <Python.h>
#include <limits.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

static void find_home(void) {
    char exe[PATH_MAX];
    ssize_t n = readlink("/proc/self/exe", exe, sizeof exe - 1);
    if (n <= 0) return;
    exe[n] = 0;
    char *slash = strrchr(exe, '/');
    if (!slash) return;
    *slash = 0;   // exe: the native library folder
    if (!getenv("LIBCAPSTONE_PATH")) setenv("LIBCAPSTONE_PATH", exe, 1);
    if (getenv("PYTHONHOME")) return;
    char *lib = strstr(exe, "/lib/");
    if (!lib) return;
    char *start = lib;
    while (start > exe && start[-1] != '/') start--;
    size_t len = (size_t)(lib - start);
    char *dash = memchr(start, '-', len);   // <package>-<random>: a package name has no '-'
    if (dash) len = (size_t)(dash - start);
    char home[PATH_MAX];
    if (snprintf(home, sizeof home, "/data/user/%u/%.*s/files/droidplay/current", (unsigned)(getuid() / 100000), (int)len, start)
        >= (int)sizeof home) return;
    char real[PATH_MAX];
    if (!realpath(home, real)) return;
    char v[PATH_MAX + 32];
    snprintf(v, sizeof v, "%s/prefix", real);
    setenv("PYTHONHOME", v, 1);
    if (!getenv("PYTHONPATH")) {
        snprintf(v, sizeof v, "%s/prefix/site-packages", real);
        setenv("PYTHONPATH", v, 1);
    }
}

int main(int argc, char **argv) {
    find_home();
    return Py_BytesMain(argc, argv);
}
