// SPDX-FileCopyrightText: Copyright 2026 Egg NS Reborn contributors
// SPDX-License-Identifier: GPL-3.0-or-later
// Python as a program (libdpython.so in the app's native library folder, where Android lets an app run programs): DroidPlay's
// tools run in processes of their own, as on a computer. DroidPlayPython.kt sets PYTHONHOME to the unpacked standard library.
#include <Python.h>

int main(int argc, char **argv) {
    return Py_BytesMain(argc, argv);
}
