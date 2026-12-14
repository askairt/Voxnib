#pragma once

#include "voxel_document.h"
#include <cstdint>
#include <vector>

namespace voxnib {

struct RaycastHit {
    bool hit = false;
    bool hitFloor = false;
    int vx = 0, vy = 0, vz = 0;
    int ax = 0, ay = 0, az = 0; // adjacent empty voxel (or floor cell)
    int nx = 0, ny = 0, nz = 0;
    uint8_t colorIndex = 0;
};

struct VoxelEditItem {
    int x = 0;
    int y = 0;
    int z = 0;
    uint8_t color = 0;
};

class VoxelTools {
public:
    static RaycastHit raycast(
        const VoxelDocument& doc,
        float ox, float oy, float oz,
        float dx, float dy, float dz,
        float maxDist = 512.0f
    );

    static int setVoxelSymmetric(
        VoxelDocument& doc,
        int x, int y, int z,
        uint8_t colorIndex,
        bool mirrorX, bool mirrorY, bool mirrorZ
    );

    static int setVoxelsBatch(
        VoxelDocument& doc,
        const std::vector<VoxelEditItem>& items,
        bool mirrorX, bool mirrorY, bool mirrorZ
    );

    static int fillBox(
        VoxelDocument& doc,
        int x0, int y0, int z0,
        int x1, int y1, int z1,
        uint8_t colorIndex,
        bool mirrorX, bool mirrorY, bool mirrorZ
    );

    static int fillSphere(
        VoxelDocument& doc,
        float cx, float cy, float cz,
        float radius,
        uint8_t colorIndex,
        bool mirrorX, bool mirrorY, bool mirrorZ
    );

    static int fillCylinder(
        VoxelDocument& doc,
        float cx, float cy, float cz,
        float radius,
        int height,
        int axis, // 0=X, 1=Y, 2=Z
        uint8_t colorIndex,
        bool mirrorX, bool mirrorY, bool mirrorZ
    );

    static int floodFill3D(
        VoxelDocument& doc,
        int x, int y, int z,
        uint8_t newColor
    );

    static int extrudeFace(
        VoxelDocument& doc,
        int x, int y, int z,
        int nx, int ny, int nz,
        uint8_t colorIndex
    );

    static int hollowModel(VoxelDocument& doc);
    static int mirrorModel(VoxelDocument& doc, int axis);
    static int clearActiveLayer(VoxelDocument& doc);

    // Phase 3: 3D Selection Transforms & Stamps
    static int moveSelection(VoxelDocument& doc, int dx, int dy, int dz);
    static int rotateSelectionY90(VoxelDocument& doc);
    static int flipSelection(VoxelDocument& doc, int axis);
    static bool cropToSelection(VoxelDocument& doc);
    static std::vector<uint8_t> extractBoxVoxels(
        const VoxelDocument& doc,
        int x0, int y0, int z0,
        int x1, int y1, int z1
    );
    static int placeStamp(
        VoxelDocument& doc,
        int sx, int sy, int sz,
        const std::vector<uint8_t>& voxels,
        int ox, int oy, int oz
    );
};

} // namespace voxnib
