// SPDX-FileCopyrightText: Copyright 2026 Egg NS Reborn
// SPDX-License-Identifier: GPL-3.0-or-later

#pragma once

#include <string>

namespace Common {

/// One line saying where this process's memory is (resident plus swapped out, MiB): the emulated
/// console's RAM, the GPU driver, the host heap, code, and the rest. Reads /proc/self/smaps, which
/// takes tens of milliseconds: call it off the game's threads. Empty where it can't be read.
[[nodiscard]] std::string DescribeProcessMemory();

/// One line with the busiest threads since the last call: CPU time (% of one core) and major page
/// faults per second (pages read back from storage or swap), by thread name, plus the process's totals.
/// Empty on the first call and where it can't be read.
[[nodiscard]] std::string DescribeBusyThreads();

} // namespace Common
