// SPDX-License-Identifier: GPL-3.0-or-later

#pragma once

#include <algorithm>
#include <array>

#include "common/common_types.h"
#include "video_core/vulkan_common/vulkan.h"

namespace Vulkan {

inline bool BuildsUnoptimized(VkDriverId driver_id, u64 shader_hash) {
    // The Legend of Zelda: Ocarina of Time (0400486024DEC000), driver 2.0.353 on an RX 6600 XT
    static constexpr std::array<u64, 2> amd_proprietary{
        0xeff3ccbe1438679dULL, // compute shader built as the AV1 intro starts: 6 min (#200)
        0xf9ea14a22394f5b1ULL, // compute shader built as the AV1 intro starts: 18 min (#200)
    };
    return driver_id == VK_DRIVER_ID_AMD_PROPRIETARY &&
           std::ranges::find(amd_proprietary, shader_hash) != amd_proprietary.end();
}

/// Shaders the driver's compiler fails on as translated: their global memory emulation functions
/// are kept out of line, and their SPIR-V is dumped for inspection.
inline bool OutlinesGlobalMemory(VkDriverId driver_id, u64 shader_hash) {
    // The Legend of Zelda: Ocarina of Time (0400486024DEC000), Adreno 830 driver 512.800.64
    // (Galaxy S25 Ultra): the compute shader run right after the first cutscene (32 storage
    // buffers reached through global memory, global atomics, int64). The compiler grinds for 4 s,
    // fails with VK_ERROR_UNKNOWN with or without optimization, and the device is lost moments
    // later. Its 64-bit math cannot be lowered: global addressing needs int64.
    static constexpr std::array<u64, 1> qualcomm_proprietary{
        0x331e607152ce78d5ULL,
    };
    return driver_id == VK_DRIVER_ID_QUALCOMM_PROPRIETARY &&
           std::ranges::find(qualcomm_proprietary, shader_hash) != qualcomm_proprietary.end();
}

} // namespace Vulkan
