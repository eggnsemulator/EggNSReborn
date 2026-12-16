// SPDX-FileCopyrightText: Copyright 2026 Egg NS Reborn
// SPDX-License-Identifier: GPL-3.0-or-later

#pragma once

#include <string>

namespace EggNS {

/// Writes a short report to report_path if the emulator core crashes. Safe to call more than once;
/// only the first call installs it.
void InstallNativeCrashRecorder(const std::string& report_path);

} // namespace EggNS
