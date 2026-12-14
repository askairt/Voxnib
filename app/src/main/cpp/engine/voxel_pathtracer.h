#pragma once

#include "voxel_document.h"
#include <cstdint>
#include <vector>

namespace voxnib {

class VoxelPathTracer {
public:
    static std::vector<uint32_t> render(
        const VoxelDocument& doc,
        int width,
        int height,
        int samples,
        int maxBounces,
        float camX, float camY, float camZ,
        float targetX, float targetY, float targetZ,
        int timeOfDay, // 0=Day, 1=Sunset, 2=Night
        bool transparentBg = false,
        float exposure = 1.0f,      // linear brightness multiplier applied before tone mapping
        float bloomStrength = 1.0f  // 0 disables the bloom pass; 1 is the tuned default
    );
};

} // namespace voxnib
