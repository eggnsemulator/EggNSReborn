// SPDX-FileCopyrightText: Copyright 2026 Egg NS Reborn
// SPDX-License-Identifier: GPL-3.0-or-later

#include <algorithm>
#include <array>
#include <chrono>
#include <map>
#include <mutex>
#include <string>
#include <vector>
#if defined(__linux__) || defined(__ANDROID__)
#include <dirent.h>
#include <unistd.h>
#endif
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

std::string DescribeBusyThreads() {
#if defined(__linux__) || defined(__ANDROID__)
    struct Sample {
        std::string name;
        unsigned long long ticks;
        unsigned long long system_ticks;
        unsigned long long major_faults;
    };
    static std::mutex mutex;
    static std::map<int, Sample> previous;
    static std::chrono::steady_clock::time_point previous_time;
    std::scoped_lock lk{mutex};

    std::map<int, Sample> current;
    if (DIR* const tasks = opendir("/proc/self/task")) {
        while (const dirent* const entry = readdir(tasks)) {
            const int tid = std::atoi(entry->d_name);
            if (tid <= 0) {
                continue;
            }
            char path[64];
            std::snprintf(path, sizeof(path), "/proc/self/task/%d/stat", tid);
            std::FILE* const f = std::fopen(path, "r");
            if (f == nullptr) {
                continue;
            }
            char line[1024];
            const bool read = std::fgets(line, sizeof(line), f) != nullptr;
            std::fclose(f);
            if (!read) {
                continue;
            }
            // "tid (name) state ppid ... minflt cminflt majflt cmajflt utime stime ..."
            const char* const open = std::strchr(line, '(');
            const char* const close = std::strrchr(line, ')');
            if (open == nullptr || close == nullptr || close < open) {
                continue;
            }
            unsigned long long majflt = 0;
            unsigned long long utime = 0;
            unsigned long long stime = 0;
            if (std::sscanf(close + 2, "%*c %*d %*d %*d %*d %*d %*u %*u %*u %llu %*u %llu %llu",
                            &majflt, &utime, &stime) != 3) {
                continue;
            }
            current[tid] = {std::string(open + 1, close), utime + stime, stime, majflt};
        }
        closedir(tasks);
    }
    const auto now = std::chrono::steady_clock::now();
    const double seconds = std::chrono::duration<double>(now - previous_time).count();
    std::string result;
    if (!previous.empty() && seconds > 0.5) {
        const double ticks_per_second = static_cast<double>(sysconf(_SC_CLK_TCK));
        struct Busy {
            std::string name;
            double cpu;
            double system_cpu;
            double faults;
        };
        std::map<std::string, Busy> by_name;
        double total_cpu = 0.0;
        double total_faults = 0.0;
        for (const auto& [tid, sample] : current) {
            const auto it = previous.find(tid);
            const unsigned long long ticks =
                it == previous.end() ? sample.ticks : sample.ticks - (std::min)(sample.ticks, it->second.ticks);
            const unsigned long long faults =
                it == previous.end() ? sample.major_faults
                                     : sample.major_faults - (std::min)(sample.major_faults, it->second.major_faults);
            const unsigned long long system_ticks =
                it == previous.end() ? sample.system_ticks
                                     : sample.system_ticks - (std::min)(sample.system_ticks, it->second.system_ticks);
            const double cpu = 100.0 * static_cast<double>(ticks) / ticks_per_second / seconds;
            const double system_cpu =
                100.0 * static_cast<double>(system_ticks) / ticks_per_second / seconds;
            const double fault_rate = static_cast<double>(faults) / seconds;
            auto& busy = by_name[sample.name];
            busy.name = sample.name;
            busy.cpu += cpu;
            busy.system_cpu += system_cpu;
            busy.faults += fault_rate;
            total_cpu += cpu;
            total_faults += fault_rate;
        }
        std::vector<Busy> busiest;
        for (auto& [name, busy] : by_name) {
            busiest.push_back(busy);
        }
        std::sort(busiest.begin(), busiest.end(),
                  [](const Busy& a, const Busy& b) { return a.cpu + a.faults > b.cpu + b.faults; });
        result = fmt::format("all threads {:.0f}% CPU, {:.0f} pages/s read back from storage or swap;",
                             total_cpu, total_faults);
        // Adreno: how busy the GPU was lately and at what clock, where the kernel lets apps read it.
        const auto read_number = [](const char* path) -> long long {
            std::FILE* const f = std::fopen(path, "r");
            if (f == nullptr) {
                return -1;
            }
            long long value = -1;
            if (std::fscanf(f, "%lld", &value) != 1) {
                value = -1;
            }
            std::fclose(f);
            return value;
        };
        const long long busy = read_number("/sys/class/kgsl/kgsl-3d0/gpu_busy_percentage");
        const long long clock = read_number("/sys/class/kgsl/kgsl-3d0/gpuclk");
        if (busy >= 0) {
            result += fmt::format(" GPU {}% busy", busy);
            if (clock > 0) {
                result += fmt::format(" at {} MHz", clock / 1000000);
            }
            result += ";";
        }
        for (size_t i = 0; i < busiest.size() && i < 10; ++i) {
            result += fmt::format(" {} {:.0f}% ({:.0f}% in the kernel) {:.0f}/s,", busiest[i].name,
                                  busiest[i].cpu, busiest[i].system_cpu, busiest[i].faults);
        }
        if (!result.empty() && result.back() == ',') {
            result.pop_back();
        }
    }
    previous = std::move(current);
    previous_time = now;
    return result;
#else
    return {};
#endif
}

} // namespace Common
