// SPDX-FileCopyrightText: Copyright 2026 Egg NS Reborn
// SPDX-License-Identifier: GPL-3.0-or-later

#include <array>
#include <cstdio>
#include <cstring>

#include <fmt/format.h>

#include "common/memory_breakdown.h"

namespace Common {

std::string DescribeProcessMemory() {
#if defined(__linux__) || defined(__ANDROID__)
    std::FILE* const f = std::fopen("/proc/self/smaps", "r");
    if (f == nullptr) {
        return {};
    }
    enum Kind { Guest, Gpu, Heap, Code, Other, Count };
    std::array<unsigned long long, Count> rss_kib{};
    std::array<unsigned long long, Count> swap_kib{};
    Kind kind = Other;
    char line[512];
    while (std::fgets(line, sizeof(line), f)) {
        unsigned long long kib = 0;
        if (std::sscanf(line, "Rss: %llu kB", &kib) == 1) {
            rss_kib[kind] += kib;
            continue;
        }
        if (std::sscanf(line, "Swap: %llu kB", &kib) == 1) {
            swap_kib[kind] += kib;
            continue;
        }
        // A mapping's header: "start-end perms offset dev inode [name]".
        unsigned long start = 0;
        unsigned long end = 0;
        if (std::sscanf(line, "%lx-%lx ", &start, &end) != 2) {
            continue;
        }
        if (std::strstr(line, "HostMemory") != nullptr) {
            kind = Guest;
        } else if (std::strstr(line, "kgsl") != nullptr || std::strstr(line, "/dev/dri") != nullptr ||
                   std::strstr(line, "dmabuf") != nullptr) {
            kind = Gpu;
        } else if (std::strstr(line, "scudo") != nullptr || std::strstr(line, "malloc") != nullptr ||
                   std::strstr(line, "[heap]") != nullptr) {
            kind = Heap;
        } else if (std::strstr(line, ".so") != nullptr || std::strstr(line, ".apk") != nullptr ||
                   std::strstr(line, ".oat") != nullptr || std::strstr(line, ".art") != nullptr ||
                   std::strstr(line, "dalvik") != nullptr || std::strstr(line, ".vdex") != nullptr) {
            kind = Code;
        } else {
            kind = Other;
        }
    }
    std::fclose(f);
    const auto mib = [&](Kind k) { return (rss_kib[k] + swap_kib[k]) / 1024; };
    const auto swapped = [&](Kind k) { return swap_kib[k] / 1024; };
    return fmt::format("console RAM {} MiB ({} swapped), GPU driver {} MiB ({} swapped), host heap "
                       "{} MiB ({} swapped), code and Java {} MiB, other {} MiB ({} swapped)",
                       mib(Guest), swapped(Guest), mib(Gpu), swapped(Gpu), mib(Heap), swapped(Heap),
                       mib(Code), mib(Other), swapped(Other));
#else
    return {};
#endif
}

} // namespace Common
