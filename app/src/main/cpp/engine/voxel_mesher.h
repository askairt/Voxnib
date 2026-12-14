#pragma once

#include "voxel_document.h"
#include <vector>

namespace voxnib {

// Interleaved vertex format (14 floats):
// px, py, pz, nx, ny, nz, r, g, b, ao, emitR, emitG, emitB, matSpec
constexpr int FLOATS_PER_VERTEX = 14;

struct VoxelMesh {
    std::vector<float> vertices;
    int vertexCount = 0;
    uint64_t builtRevision = 0;
};

class VoxelMesher {
public:
    static VoxelMesh buildGreedyMesh(const VoxelDocument& doc);
};

} // namespace voxnib
