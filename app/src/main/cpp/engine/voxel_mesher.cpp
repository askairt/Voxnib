#include "voxel_mesher.h"

#include <algorithm>
#include <array>
#include <queue>
#include <tuple>

namespace voxnib {

namespace {

constexpr std::array<float, 4> kAoTable = {0.48f, 0.65f, 0.82f, 1.00f};
constexpr float kLightMax = 2.5f;

struct MaskCell {
    uint8_t color = 0;
    uint8_t ao00 = 3;
    uint8_t ao10 = 3;
    uint8_t ao11 = 3;
    uint8_t ao01 = 3;
    uint8_t emitR = 0;
    uint8_t emitG = 0;
    uint8_t emitB = 0;
    uint8_t matType = 0; // 0=matte, 1=metal, 2=emissive

    bool operator==(const MaskCell& o) const {
        return color == o.color &&
               ao00 == o.ao00 &&
               ao10 == o.ao10 &&
               ao11 == o.ao11 &&
               ao01 == o.ao01 &&
               emitR == o.emitR &&
               emitG == o.emitG &&
               emitB == o.emitB &&
               matType == o.matType;
    }
};

inline bool isOccupied(const std::vector<uint8_t>& vol, int sx, int sy, int sz, int x, int y, int z) {
    if (x < 0 || x >= sx || y < 0 || y >= sy || z < 0 || z >= sz) return false;
    return vol[static_cast<size_t>(x) +
               static_cast<size_t>(y) * sx +
               static_cast<size_t>(z) * sx * sy] != 0;
}

inline uint8_t getAt(const std::vector<uint8_t>& vol, int sx, int sy, int sz, int x, int y, int z) {
    if (x < 0 || x >= sx || y < 0 || y >= sy || z < 0 || z >= sz) return 0;
    return vol[static_cast<size_t>(x) +
               static_cast<size_t>(y) * sx +
               static_cast<size_t>(z) * sx * sy];
}

uint8_t computeCornerAo(
    const std::vector<uint8_t>& vol,
    int sx, int sy, int sz,
    const int base[3],
    int d, int dir, int uAxis, int vAxis,
    int su, int sv
) {
    int p[3] = {base[0], base[1], base[2]};
    p[d] += dir;

    const int du = su ? 1 : -1;
    const int dv = sv ? 1 : -1;

    int s1[3] = {p[0], p[1], p[2]};
    s1[uAxis] += du;
    int s2[3] = {p[0], p[1], p[2]};
    s2[vAxis] += dv;
    int c[3] = {p[0], p[1], p[2]};
    c[uAxis] += du;
    c[vAxis] += dv;

    const int occ1 = isOccupied(vol, sx, sy, sz, s1[0], s1[1], s1[2]) ? 1 : 0;
    const int occ2 = isOccupied(vol, sx, sy, sz, s2[0], s2[1], s2[2]) ? 1 : 0;
    if (occ1 && occ2) return 0;
    const int occC = isOccupied(vol, sx, sy, sz, c[0], c[1], c[2]) ? 1 : 0;
    return static_cast<uint8_t>(3 - (occ1 + occ2 + occC));
}

// 3D BFS colored light propagation from all EMISSIVE voxels
std::vector<float> computeLightField(
    const std::vector<uint8_t>& vol,
    const std::array<uint32_t, 256>& pal,
    const std::array<VoxelMaterial, 256>& mats,
    int sx, int sy, int sz
) {
    bool anyEmissive = false;
    for (int i = 1; i < 256; ++i) {
        if (mats[i].type == 2 && mats[i].emission > 0.01f) {
            anyEmissive = true;
            break;
        }
    }
    if (!anyEmissive) return {};

    const size_t total = static_cast<size_t>(sx) * static_cast<size_t>(sy) * static_cast<size_t>(sz);
    std::vector<float> light(total * 3, 0.0f);
    std::queue<std::tuple<int, int, int>> q;

    const size_t sxy = static_cast<size_t>(sx) * static_cast<size_t>(sy);
    for (int z = 0; z < sz; ++z) {
        for (int y = 0; y < sy; ++y) {
            for (int x = 0; x < sx; ++x) {
                const size_t idx = static_cast<size_t>(x) + static_cast<size_t>(y) * sx + static_cast<size_t>(z) * sxy;
                const uint8_t c = vol[idx];
                if (c == 0) continue;
                const auto& m = mats[c];
                if (m.type == 2 && m.emission > 0.01f) {
                    const uint32_t argb = pal[c];
                    const float r = (static_cast<float>((argb >> 16) & 0xFF) / 255.0f) * m.emission;
                    const float g = (static_cast<float>((argb >> 8) & 0xFF) / 255.0f) * m.emission;
                    const float b = (static_cast<float>(argb & 0xFF) / 255.0f) * m.emission;
                    light[idx * 3] = std::min(r, kLightMax);
                    light[idx * 3 + 1] = std::min(g, kLightMax);
                    light[idx * 3 + 2] = std::min(b, kLightMax);
                    q.emplace(x, y, z);
                }
            }
        }
    }

    constexpr int dirs[6][3] = {{1,0,0},{-1,0,0},{0,1,0},{0,-1,0},{0,0,1},{0,0,-1}};
    constexpr float decay = 0.78f;

    while (!q.empty()) {
        auto [cx, cy, cz] = q.front();
        q.pop();
        const size_t cIdx = static_cast<size_t>(cx) + static_cast<size_t>(cy) * sx + static_cast<size_t>(cz) * sxy;
        const float nr = light[cIdx * 3] * decay;
        const float ng = light[cIdx * 3 + 1] * decay;
        const float nb = light[cIdx * 3 + 2] * decay;
        if (std::max({nr, ng, nb}) < 0.04f) continue;

        for (const auto& d : dirs) {
            const int nx = cx + d[0];
            const int ny = cy + d[1];
            const int nz = cz + d[2];
            if (nx < 0 || nx >= sx || ny < 0 || ny >= sy || nz < 0 || nz >= sz) continue;
            const size_t nIdx = static_cast<size_t>(nx) + static_cast<size_t>(ny) * sx + static_cast<size_t>(nz) * sxy;
            if (vol[nIdx] != 0) continue; // blocked by opaque voxel

            bool updated = false;
            if (nr > light[nIdx * 3] + 0.02f) { light[nIdx * 3] = nr; updated = true; }
            if (ng > light[nIdx * 3 + 1] + 0.02f) { light[nIdx * 3 + 1] = ng; updated = true; }
            if (nb > light[nIdx * 3 + 2] + 0.02f) { light[nIdx * 3 + 2] = nb; updated = true; }
            if (updated) {
                q.emplace(nx, ny, nz);
            }
        }
    }

    return light;
}

inline uint8_t quantizeLight(float v) {
    const int q = static_cast<int>(std::clamp(v / kLightMax, 0.0f, 1.0f) * 255.0f + 0.5f);
    return static_cast<uint8_t>(std::clamp(q, 0, 255));
}

inline float dequantizeLight(uint8_t q) {
    return (static_cast<float>(q) / 255.0f) * kLightMax;
}

inline void pushVertex(
    std::vector<float>& out,
    float px, float py, float pz,
    float nx, float ny, float nz,
    float r, float g, float b,
    float ao,
    float emitR, float emitG, float emitB,
    float matSpec
) {
    out.push_back(px);
    out.push_back(py);
    out.push_back(pz);
    out.push_back(nx);
    out.push_back(ny);
    out.push_back(nz);
    out.push_back(r);
    out.push_back(g);
    out.push_back(b);
    out.push_back(ao);
    out.push_back(emitR);
    out.push_back(emitG);
    out.push_back(emitB);
    out.push_back(matSpec);
}

} // namespace

VoxelMesh VoxelMesher::buildGreedyMesh(const VoxelDocument& doc) {
    VoxelMesh mesh;
    mesh.builtRevision = doc.revision();

    const int sx = doc.sizeX();
    const int sy = doc.sizeY();
    const int sz = doc.sizeZ();
    const int dims[3] = {sx, sy, sz};
    const auto& vol = doc.compositedVolume();
    const auto& pal = doc.palette();
    const auto& mats = doc.materials();

    const std::vector<float> lightField = computeLightField(vol, pal, mats, sx, sy, sz);
    const bool hasLights = !lightField.empty();
    const size_t sxy = static_cast<size_t>(sx) * static_cast<size_t>(sy);

    std::vector<MaskCell> mask;

    for (int d = 0; d < 3; ++d) {
        const int uAxis = (d + 1) % 3;
        const int vAxis = (d + 2) % 3;
        const int uSize = dims[uAxis];
        const int vSize = dims[vAxis];
        const int dSize = dims[d];

        mask.resize(static_cast<size_t>(uSize) * static_cast<size_t>(vSize));

        for (int dir : {1, -1}) {
            const float nx = (d == 0) ? static_cast<float>(dir) : 0.0f;
            const float ny = (d == 1) ? static_cast<float>(dir) : 0.0f;
            const float nz = (d == 2) ? static_cast<float>(dir) : 0.0f;

            for (int slice = 0; slice < dSize; ++slice) {
                std::fill(mask.begin(), mask.end(), MaskCell{});

                for (int v = 0; v < vSize; ++v) {
                    for (int u = 0; u < uSize; ++u) {
                        int pos[3];
                        pos[d] = slice;
                        pos[uAxis] = u;
                        pos[vAxis] = v;

                        const uint8_t c = getAt(vol, sx, sy, sz, pos[0], pos[1], pos[2]);
                        if (c == 0) continue;

                        int adj[3] = {pos[0], pos[1], pos[2]};
                        adj[d] += dir;
                        if (isOccupied(vol, sx, sy, sz, adj[0], adj[1], adj[2])) continue;

                        MaskCell cell;
                        cell.color = c;
                        cell.ao00 = computeCornerAo(vol, sx, sy, sz, pos, d, dir, uAxis, vAxis, 0, 0);
                        cell.ao10 = computeCornerAo(vol, sx, sy, sz, pos, d, dir, uAxis, vAxis, 1, 0);
                        cell.ao11 = computeCornerAo(vol, sx, sy, sz, pos, d, dir, uAxis, vAxis, 1, 1);
                        cell.ao01 = computeCornerAo(vol, sx, sy, sz, pos, d, dir, uAxis, vAxis, 0, 1);

                        const auto& mat = mats[c];
                        cell.matType = mat.type;
                        if (mat.type == 2 && mat.emission > 0.01f) {
                            const uint32_t argb = pal[c];
                            const float r = static_cast<float>((argb >> 16) & 0xFF) / 255.0f;
                            const float g = static_cast<float>((argb >> 8) & 0xFF) / 255.0f;
                            const float b = static_cast<float>(argb & 0xFF) / 255.0f;
                            cell.emitR = quantizeLight(r * mat.emission);
                            cell.emitG = quantizeLight(g * mat.emission);
                            cell.emitB = quantizeLight(b * mat.emission);
                        } else if (hasLights &&
                                   adj[0] >= 0 && adj[0] < sx &&
                                   adj[1] >= 0 && adj[1] < sy &&
                                   adj[2] >= 0 && adj[2] < sz) {
                            const size_t aIdx = static_cast<size_t>(adj[0]) +
                                                static_cast<size_t>(adj[1]) * sx +
                                                static_cast<size_t>(adj[2]) * sxy;
                            cell.emitR = quantizeLight(lightField[aIdx * 3]);
                            cell.emitG = quantizeLight(lightField[aIdx * 3 + 1]);
                            cell.emitB = quantizeLight(lightField[aIdx * 3 + 2]);
                        }

                        mask[static_cast<size_t>(v) * uSize + u] = cell;
                    }
                }

                for (int v = 0; v < vSize; ++v) {
                    for (int u = 0; u < uSize;) {
                        const MaskCell cell = mask[static_cast<size_t>(v) * uSize + u];
                        if (cell.color == 0) {
                            ++u;
                            continue;
                        }

                        int w = 1;
                        while (u + w < uSize && mask[static_cast<size_t>(v) * uSize + (u + w)] == cell) {
                            ++w;
                        }

                        int h = 1;
                        bool done = false;
                        while (v + h < vSize && !done) {
                            for (int k = 0; k < w; ++k) {
                                if (!(mask[static_cast<size_t>(v + h) * uSize + (u + k)] == cell)) {
                                    done = true;
                                    break;
                                }
                            }
                            if (!done) ++h;
                        }

                        const uint32_t argb = pal[cell.color];
                        const float r = static_cast<float>((argb >> 16) & 0xFF) / 255.0f;
                        const float g = static_cast<float>((argb >> 8) & 0xFF) / 255.0f;
                        const float b = static_cast<float>(argb & 0xFF) / 255.0f;

                        const float eR = dequantizeLight(cell.emitR);
                        const float eG = dequantizeLight(cell.emitG);
                        const float eB = dequantizeLight(cell.emitB);
                        const float matSpec = (cell.matType == 2) ? 1.0f : ((cell.matType == 1) ? 0.65f : 0.0f);

                        const float plane = static_cast<float>(dir > 0 ? (slice + 1) : slice);

                        float p00[3], p10[3], p11[3], p01[3];
                        p00[d] = p10[d] = p11[d] = p01[d] = plane;
                        p00[uAxis] = static_cast<float>(u);     p00[vAxis] = static_cast<float>(v);
                        p10[uAxis] = static_cast<float>(u + w); p10[vAxis] = static_cast<float>(v);
                        p11[uAxis] = static_cast<float>(u + w); p11[vAxis] = static_cast<float>(v + h);
                        p01[uAxis] = static_cast<float>(u);     p01[vAxis] = static_cast<float>(v + h);

                        const float ao00 = kAoTable[cell.ao00];
                        const float ao10 = kAoTable[cell.ao10];
                        const float ao11 = kAoTable[cell.ao11];
                        const float ao01 = kAoTable[cell.ao01];

                        const bool flipDiag = (cell.ao00 + cell.ao11) <= (cell.ao10 + cell.ao01);

                        if (dir > 0) {
                            if (!flipDiag) {
                                pushVertex(mesh.vertices, p00[0], p00[1], p00[2], nx, ny, nz, r, g, b, ao00, eR, eG, eB, matSpec);
                                pushVertex(mesh.vertices, p10[0], p10[1], p10[2], nx, ny, nz, r, g, b, ao10, eR, eG, eB, matSpec);
                                pushVertex(mesh.vertices, p11[0], p11[1], p11[2], nx, ny, nz, r, g, b, ao11, eR, eG, eB, matSpec);
                                pushVertex(mesh.vertices, p00[0], p00[1], p00[2], nx, ny, nz, r, g, b, ao00, eR, eG, eB, matSpec);
                                pushVertex(mesh.vertices, p11[0], p11[1], p11[2], nx, ny, nz, r, g, b, ao11, eR, eG, eB, matSpec);
                                pushVertex(mesh.vertices, p01[0], p01[1], p01[2], nx, ny, nz, r, g, b, ao01, eR, eG, eB, matSpec);
                            } else {
                                pushVertex(mesh.vertices, p10[0], p10[1], p10[2], nx, ny, nz, r, g, b, ao10, eR, eG, eB, matSpec);
                                pushVertex(mesh.vertices, p11[0], p11[1], p11[2], nx, ny, nz, r, g, b, ao11, eR, eG, eB, matSpec);
                                pushVertex(mesh.vertices, p01[0], p01[1], p01[2], nx, ny, nz, r, g, b, ao01, eR, eG, eB, matSpec);
                                pushVertex(mesh.vertices, p10[0], p10[1], p10[2], nx, ny, nz, r, g, b, ao10, eR, eG, eB, matSpec);
                                pushVertex(mesh.vertices, p01[0], p01[1], p01[2], nx, ny, nz, r, g, b, ao01, eR, eG, eB, matSpec);
                                pushVertex(mesh.vertices, p00[0], p00[1], p00[2], nx, ny, nz, r, g, b, ao00, eR, eG, eB, matSpec);
                            }
                        } else {
                            if (!flipDiag) {
                                pushVertex(mesh.vertices, p00[0], p00[1], p00[2], nx, ny, nz, r, g, b, ao00, eR, eG, eB, matSpec);
                                pushVertex(mesh.vertices, p11[0], p11[1], p11[2], nx, ny, nz, r, g, b, ao11, eR, eG, eB, matSpec);
                                pushVertex(mesh.vertices, p10[0], p10[1], p10[2], nx, ny, nz, r, g, b, ao10, eR, eG, eB, matSpec);
                                pushVertex(mesh.vertices, p00[0], p00[1], p00[2], nx, ny, nz, r, g, b, ao00, eR, eG, eB, matSpec);
                                pushVertex(mesh.vertices, p01[0], p01[1], p01[2], nx, ny, nz, r, g, b, ao01, eR, eG, eB, matSpec);
                                pushVertex(mesh.vertices, p11[0], p11[1], p11[2], nx, ny, nz, r, g, b, ao11, eR, eG, eB, matSpec);
                            } else {
                                pushVertex(mesh.vertices, p10[0], p10[1], p10[2], nx, ny, nz, r, g, b, ao10, eR, eG, eB, matSpec);
                                pushVertex(mesh.vertices, p01[0], p01[1], p01[2], nx, ny, nz, r, g, b, ao01, eR, eG, eB, matSpec);
                                pushVertex(mesh.vertices, p11[0], p11[1], p11[2], nx, ny, nz, r, g, b, ao11, eR, eG, eB, matSpec);
                                pushVertex(mesh.vertices, p10[0], p10[1], p10[2], nx, ny, nz, r, g, b, ao10, eR, eG, eB, matSpec);
                                pushVertex(mesh.vertices, p00[0], p00[1], p00[2], nx, ny, nz, r, g, b, ao00, eR, eG, eB, matSpec);
                                pushVertex(mesh.vertices, p01[0], p01[1], p01[2], nx, ny, nz, r, g, b, ao01, eR, eG, eB, matSpec);
                            }
                        }

                        for (int dy = 0; dy < h; ++dy) {
                            for (int dx = 0; dx < w; ++dx) {
                                mask[static_cast<size_t>(v + dy) * uSize + (u + dx)] = MaskCell{};
                            }
                        }

                        u += w;
                    }
                }
            }
        }
    }

    mesh.vertexCount = static_cast<int>(mesh.vertices.size() / FLOATS_PER_VERTEX);
    return mesh;
}

} // namespace voxnib
