#pragma once

#include "voxel_document.h"
#include <cstdint>
#include <string>
#include <vector>

namespace voxnib {

struct ObjExportData {
    std::string obj;
    std::string mtl;
};

class VoxIo {
public:
    static std::vector<uint8_t> writeVox(const VoxelDocument& doc);
    static bool readVox(const uint8_t* data, size_t size, VoxelDocument& doc);
    static ObjExportData exportObj(const VoxelDocument& doc, const std::string& mtlFileName = "model.mtl");
};

} // namespace voxnib
