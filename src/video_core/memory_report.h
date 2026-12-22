// SPDX-FileCopyrightText: Copyright 2026 Eden Emulator Project
// SPDX-License-Identifier: GPL-3.0-or-later

#pragma once

#include <atomic>

#include "common/common_types.h"

namespace VideoCommon::MemoryReport {

/// What the caches hold, for the periodic GPU memory report (StagingBufferPool::TickFrame).
inline std::atomic<u64> image_bytes{};
inline std::atomic<u64> image_count{};
inline std::atomic<u64> buffer_cache_bytes{};

} // namespace VideoCommon::MemoryReport
