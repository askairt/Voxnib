#include "vox_io.h"
#include "voxel_mesher.h"

#include <algorithm>
#include <cstring>
#include <iomanip>
#include <sstream>
#include <unordered_map>

namespace voxnib {

namespace {

void appendU32(std::vector<uint8_t>& out, uint32_t v) {
    out.push_back(static_cast<uint8_t>(v & 0xFF));
    out.push_back(static_cast<uint8_t>((v >> 8) & 0xFF));
    out.push_back(static_cast<uint8_t>((v >> 16) & 0xFF));
    out.push_back(static_cast<uint8_t>((v >> 24) & 0xFF));
}

void appendTag(std::vector<uint8_t>& out, const char tag[4]) {
    out.push_back(static_cast<uint8_t>(tag[0]));
    out.push_back(static_cast<uint8_t>(tag[1]));
    out.push_back(static_cast<uint8_t>(tag[2]));
    out.push_back(static_cast<uint8_t>(tag[3]));
}

uint32_t readU32(const uint8_t* p) {
    return static_cast<uint32_t>(p[0]) |
           (static_cast<uint32_t>(p[1]) << 8) |
           (static_cast<uint32_t>(p[2]) << 16) |
           (static_cast<uint32_t>(p[3]) << 24);
}

} // namespace

std::vector<uint8_t> VoxIo::writeVox(const VoxelDocument& doc) {
    const int sx = doc.sizeX();
    const int sy = doc.sizeY();
    const int sz = doc.sizeZ();
    const auto& vol = doc.compositedVolume();

    // Collect non-empty voxels (MagicaVoxel is Z-up: vx=x, vy=z, vz=y)
    std::vector<uint8_t> xyziPayload;
    uint32_t count = 0;
    xyziPayload.resize(4); // reserve count
    for (int z = 0; z < sz; ++z) {
        for (int y = 0; y < sy; ++y) {
            for (int x = 0; x < sx; ++x) {
                const uint8_t c = vol[doc.voxelIndex(x, y, z)];
                if (c != 0) {
                    xyziPayload.push_back(static_cast<uint8_t>(x));
                    xyziPayload.push_back(static_cast<uint8_t>(z));
                    xyziPayload.push_back(static_cast<uint8_t>(y));
                    xyziPayload.push_back(c);
                    ++count;
                }
            }
        }
    }
    xyziPayload[0] = static_cast<uint8_t>(count & 0xFF);
    xyziPayload[1] = static_cast<uint8_t>((count >> 8) & 0xFF);
    xyziPayload[2] = static_cast<uint8_t>((count >> 16) & 0xFF);
    xyziPayload[3] = static_cast<uint8_t>((count >> 24) & 0xFF);

    // SIZE chunk (12 bytes) + XYZI chunk + RGBA chunk (1024 bytes)
    const uint32_t sizeChunkTotal = 12 + 12;
    const uint32_t xyziChunkTotal = 12 + static_cast<uint32_t>(xyziPayload.size());
    const uint32_t rgbaChunkTotal = 12 + 1024;
    const uint32_t mainChildrenSize = sizeChunkTotal + xyziChunkTotal + rgbaChunkTotal;

    std::vector<uint8_t> out;
    out.reserve(8 + 12 + mainChildrenSize);

    // Header
    appendTag(out, "VOX ");
    appendU32(out, 150);

    // MAIN chunk
    appendTag(out, "MAIN");
    appendU32(out, 0);
    appendU32(out, mainChildrenSize);

    // SIZE chunk (MagicaVoxel: sizeX, sizeY=depth(z), sizeZ=height(y))
    appendTag(out, "SIZE");
    appendU32(out, 12);
    appendU32(out, 0);
    appendU32(out, static_cast<uint32_t>(sx));
    appendU32(out, static_cast<uint32_t>(sz));
    appendU32(out, static_cast<uint32_t>(sy));

    // XYZI chunk
    appendTag(out, "XYZI");
    appendU32(out, static_cast<uint32_t>(xyziPayload.size()));
    appendU32(out, 0);
    out.insert(out.end(), xyziPayload.begin(), xyziPayload.end());

    // RGBA chunk (entry i corresponds to colorIndex i + 1)
    appendTag(out, "RGBA");
    appendU32(out, 1024);
    appendU32(out, 0);
    const auto& pal = doc.palette();
    for (int i = 0; i < 256; ++i) {
        const uint32_t argb = (i < 255) ? pal[i + 1] : 0x00000000u;
        out.push_back(static_cast<uint8_t>((argb >> 16) & 0xFF)); // R
        out.push_back(static_cast<uint8_t>((argb >> 8) & 0xFF));  // G
        out.push_back(static_cast<uint8_t>(argb & 0xFF));         // B
        out.push_back(static_cast<uint8_t>((argb >> 24) & 0xFF)); // A
    }

    return out;
}

bool VoxIo::readVox(const uint8_t* data, size_t size, VoxelDocument& doc) {
    if (!data || size < 20) return false;
    if (std::memcmp(data, "VOX ", 4) != 0) return false;
    // uint32_t version = readU32(data + 4); // usually 150

    size_t pos = 8;
    if (pos + 12 > size) return false;
    if (std::memcmp(data + pos, "MAIN", 4) != 0) return false;
    const uint32_t mainContent = readU32(data + pos + 4);
    const uint32_t mainChildren = readU32(data + pos + 8);
    pos += 12 + mainContent;
    const size_t endPos = std::min(size, pos + static_cast<size_t>(mainChildren));

    int sx = DEFAULT_VOXEL_DIM;
    int sy = DEFAULT_VOXEL_DIM;
    int sz = DEFAULT_VOXEL_DIM;
    bool gotSize = false;
    std::vector<uint8_t> voxels; // packed 4 bytes: x, y, z, color
    std::array<uint32_t, 256> parsedPalette = doc.palette();
    bool gotPalette = false;

    while (pos + 12 <= endPos) {
        const char* id = reinterpret_cast<const char*>(data + pos);
        const uint32_t contentSize = readU32(data + pos + 4);
        const uint32_t childrenSize = readU32(data + pos + 8);
        const size_t contentStart = pos + 12;
        if (contentStart + contentSize > size) break;

        if (std::memcmp(id, "SIZE", 4) == 0 && contentSize >= 12) {
            const int vx = static_cast<int>(readU32(data + contentStart));
            const int vy = static_cast<int>(readU32(data + contentStart + 4));
            const int vz = static_cast<int>(readU32(data + contentStart + 8));
            // Convert MagicaVoxel (vx, vy, vz) -> Voxnib (x=vx, y=vz, z=vy)
            sx = std::clamp(vx, 1, MAX_VOXEL_DIM);
            sy = std::clamp(vz, 1, MAX_VOXEL_DIM);
            sz = std::clamp(vy, 1, MAX_VOXEL_DIM);
            gotSize = true;
        } else if (std::memcmp(id, "XYZI", 4) == 0 && contentSize >= 4 && voxels.empty()) {
            const uint32_t n = readU32(data + contentStart);
            const size_t avail = (contentSize - 4) / 4;
            const size_t count = std::min<size_t>(n, avail);
            voxels.assign(data + contentStart + 4, data + contentStart + 4 + count * 4);
        } else if (std::memcmp(id, "RGBA", 4) == 0 && contentSize >= 1024) {
            parsedPalette[0] = 0x00000000u;
            for (int i = 0; i < 255; ++i) {
                const size_t off = contentStart + static_cast<size_t>(i) * 4;
                const uint32_t r = data[off];
                const uint32_t g = data[off + 1];
                const uint32_t b = data[off + 2];
                const uint32_t a = data[off + 3];
                parsedPalette[i + 1] = ((a == 0 ? 0xFFu : a) << 24) | (r << 16) | (g << 8) | b;
            }
            gotPalette = true;
        }

        pos = contentStart + contentSize + childrenSize;
    }

    if (!gotSize) return false;
    doc.reset(sx, sy, sz);
    if (gotPalette) {
        std::vector<uint32_t> palColors(parsedPalette.begin() + 1, parsedPalette.end());
        doc.setPalette(palColors);
    }

    const size_t count = voxels.size() / 4;
    doc.beginTransaction();
    for (size_t i = 0; i < count; ++i) {
        const int vx = voxels[i * 4];
        const int vy = voxels[i * 4 + 1];
        const int vz = voxels[i * 4 + 2];
        const uint8_t c = voxels[i * 4 + 3];
        // Map (vx, vy, vz) -> (x=vx, y=vz, z=vy)
        doc.setVoxelActive(vx, vz, vy, c);
    }
    doc.endTransaction();
    return true;
}

ObjExportData VoxIo::exportObj(const VoxelDocument& doc, const std::string& mtlFileName) {
    const VoxelMesh mesh = VoxelMesher::buildGreedyMesh(doc);
    std::ostringstream obj;
    std::ostringstream mtl;

    obj << "# Voxnib Greedy-Meshed Voxel Export\n";
    obj << "mtllib " << mtlFileName << "\n";
    obj << "o VoxnibModel\n";

    std::unordered_map<uint32_t, std::string> colorToMat;
    int matIdx = 0;

    auto rgbKey = [](float r, float g, float b) -> uint32_t {
        const uint32_t ri = static_cast<uint32_t>(std::clamp(static_cast<int>(r * 255.0f + 0.5f), 0, 255));
        const uint32_t gi = static_cast<uint32_t>(std::clamp(static_cast<int>(g * 255.0f + 0.5f), 0, 255));
        const uint32_t bi = static_cast<uint32_t>(std::clamp(static_cast<int>(b * 255.0f + 0.5f), 0, 255));
        return (ri << 16) | (gi << 8) | bi;
    };

    const int triCount = mesh.vertexCount / 3;
    // Emit vertices & normals
    obj << std::fixed << std::setprecision(4);
    for (int i = 0; i < mesh.vertexCount; ++i) {
        const int base = i * FLOATS_PER_VERTEX;
        obj << "v " << mesh.vertices[base] << " " << mesh.vertices[base + 1] << " " << mesh.vertices[base + 2] << "\n";
        obj << "vn " << mesh.vertices[base + 3] << " " << mesh.vertices[base + 4] << " " << mesh.vertices[base + 5] << "\n";
    }

    std::string currentMat;
    for (int t = 0; t < triCount; ++t) {
        const int vBase = t * 3;
        const int fBase = vBase * FLOATS_PER_VERTEX;
        const float r = mesh.vertices[fBase + 6];
        const float g = mesh.vertices[fBase + 7];
        const float b = mesh.vertices[fBase + 8];
        const uint32_t key = rgbKey(r, g, b);

        auto it = colorToMat.find(key);
        if (it == colorToMat.end()) {
            std::string name = "mat_" + std::to_string(++matIdx);
            colorToMat[key] = name;
            mtl << "newmtl " << name << "\n";
            mtl << std::fixed << std::setprecision(4)
                << "Kd " << r << " " << g << " " << b << "\n"
                << "Ka 0.1 0.1 0.1\n"
                << "Ks 0.0 0.0 0.0\n\n";
            it = colorToMat.find(key);
        }

        if (currentMat != it->second) {
            currentMat = it->second;
            obj << "usemtl " << currentMat << "\n";
        }

        const int i1 = vBase + 1;
        const int i2 = vBase + 2;
        const int i3 = vBase + 3;
        obj << "f " << i1 << "//" << i1 << " " << i2 << "//" << i2 << " " << i3 << "//" << i3 << "\n";
    }

    return ObjExportData{obj.str(), mtl.str()};
}

} // namespace voxnib
