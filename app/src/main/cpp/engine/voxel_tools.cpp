#include "voxel_tools.h"

#include <algorithm>
#include <cmath>
#include <queue>
#include <tuple>

namespace voxnib {

namespace {

void collectSymmetryPoints(
    const VoxelDocument& doc,
    int x, int y, int z,
    bool mx, bool my, bool mz,
    std::vector<std::tuple<int, int, int>>& out
) {
    out.clear();
    const int xs[2] = {x, doc.sizeX() - 1 - x};
    const int ys[2] = {y, doc.sizeY() - 1 - y};
    const int zs[2] = {z, doc.sizeZ() - 1 - z};

    const int nx = mx ? 2 : 1;
    const int ny = my ? 2 : 1;
    const int nz = mz ? 2 : 1;

    for (int ix = 0; ix < nx; ++ix) {
        for (int iy = 0; iy < ny; ++iy) {
            for (int iz = 0; iz < nz; ++iz) {
                std::tuple<int, int, int> pt{xs[ix], ys[iy], zs[iz]};
                if (std::find(out.begin(), out.end(), pt) == out.end()) {
                    out.push_back(pt);
                }
            }
        }
    }
}

} // namespace

RaycastHit VoxelTools::raycast(
    const VoxelDocument& doc,
    float ox, float oy, float oz,
    float dx, float dy, float dz,
    float maxDist
) {
    RaycastHit result;
    const float len = std::sqrt(dx * dx + dy * dy + dz * dz);
    if (len < 1e-6f) return result;
    dx /= len;
    dy /= len;
    dz /= len;

    const int sx = doc.sizeX();
    const int sy = doc.sizeY();
    const int sz = doc.sizeZ();

    // Intersect ray with bounding box [0..sx, 0..sy, 0..sz]
    float tMin = 0.0f;
    float tMax = maxDist;

    auto slab = [&](float o, float d, float lo, float hi) -> bool {
        if (std::abs(d) < 1e-8f) {
            return o >= lo && o <= hi;
        }
        float t1 = (lo - o) / d;
        float t2 = (hi - o) / d;
        if (t1 > t2) std::swap(t1, t2);
        tMin = std::max(tMin, t1);
        tMax = std::min(tMax, t2);
        return tMin <= tMax;
    };

    const bool hitsBox = slab(ox, dx, 0.0f, static_cast<float>(sx)) &&
                         slab(oy, dy, 0.0f, static_cast<float>(sy)) &&
                         slab(oz, dz, 0.0f, static_cast<float>(sz));

    if (hitsBox && tMax >= 0.0f) {
        const float startT = std::max(0.0f, tMin) + 1e-4f;
        float px = ox + dx * startT;
        float py = oy + dy * startT;
        float pz = oz + dz * startT;

        int vx = static_cast<int>(std::floor(px));
        int vy = static_cast<int>(std::floor(py));
        int vz = static_cast<int>(std::floor(pz));

        const int stepX = dx > 0 ? 1 : (dx < 0 ? -1 : 0);
        const int stepY = dy > 0 ? 1 : (dy < 0 ? -1 : 0);
        const int stepZ = dz > 0 ? 1 : (dz < 0 ? -1 : 0);

        const float tDeltaX = stepX != 0 ? std::abs(1.0f / dx) : 1e30f;
        const float tDeltaY = stepY != 0 ? std::abs(1.0f / dy) : 1e30f;
        const float tDeltaZ = stepZ != 0 ? std::abs(1.0f / dz) : 1e30f;

        auto nextBound = [](float p, int v, int step) -> float {
            if (step > 0) return static_cast<float>(v + 1) - p;
            if (step < 0) return p - static_cast<float>(v);
            return 1e30f;
        };

        float tMaxX = stepX != 0 ? nextBound(px, vx, stepX) * tDeltaX : 1e30f;
        float tMaxY = stepY != 0 ? nextBound(py, vy, stepY) * tDeltaY : 1e30f;
        float tMaxZ = stepZ != 0 ? nextBound(pz, vz, stepZ) * tDeltaZ : 1e30f;

        // Initial entry normal if we entered from outside the box
        int lastNx = 0, lastNy = 0, lastNz = 0;
        if (tMin > 0.0f) {
            const float eps = 1e-3f;
            if (std::abs(px - 0.0f) < eps) lastNx = -1;
            else if (std::abs(px - sx) < eps) lastNx = 1;
            else if (std::abs(py - 0.0f) < eps) lastNy = -1;
            else if (std::abs(py - sy) < eps) lastNy = 1;
            else if (std::abs(pz - 0.0f) < eps) lastNz = -1;
            else if (std::abs(pz - sz) < eps) lastNz = 1;
        }

        const auto& vol = doc.compositedVolume();
        const int maxSteps = sx + sy + sz + 16;

        for (int i = 0; i < maxSteps; ++i) {
            if (vx < 0 || vx >= sx || vy < 0 || vy >= sy || vz < 0 || vz >= sz) break;

            const uint8_t c = vol[doc.voxelIndex(vx, vy, vz)];
            if (c != 0) {
                result.hit = true;
                result.hitFloor = false;
                result.vx = vx;
                result.vy = vy;
                result.vz = vz;
                result.nx = lastNx;
                result.ny = lastNy;
                result.nz = lastNz;
                result.ax = vx + lastNx;
                result.ay = vy + lastNy;
                result.az = vz + lastNz;
                result.colorIndex = c;
                return result;
            }

            if (tMaxX < tMaxY && tMaxX < tMaxZ) {
                vx += stepX;
                tMaxX += tDeltaX;
                lastNx = -stepX; lastNy = 0; lastNz = 0;
            } else if (tMaxY < tMaxZ) {
                vy += stepY;
                tMaxY += tDeltaY;
                lastNx = 0; lastNy = -stepY; lastNz = 0;
            } else {
                vz += stepZ;
                tMaxZ += tDeltaZ;
                lastNx = 0; lastNy = 0; lastNz = -stepZ;
            }
        }
    }

    // Fallback: check floor plane y = 0 inside [0..sx, 0..sz]
    if (std::abs(dy) > 1e-6f) {
        const float tFloor = (0.0f - oy) / dy;
        if (tFloor > 0.0f && tFloor < maxDist) {
            const float fx = ox + dx * tFloor;
            const float fz = oz + dz * tFloor;
            const int gx = static_cast<int>(std::floor(fx));
            const int gz = static_cast<int>(std::floor(fz));
            if (gx >= 0 && gx < sx && gz >= 0 && gz < sz) {
                result.hit = false;
                result.hitFloor = true;
                result.vx = gx;
                result.vy = 0;
                result.vz = gz;
                result.ax = gx;
                result.ay = 0;
                result.az = gz;
                result.nx = 0;
                result.ny = 1;
                result.nz = 0;
            }
        }
    }

    return result;
}

int VoxelTools::setVoxelSymmetric(
    VoxelDocument& doc,
    int x, int y, int z,
    uint8_t colorIndex,
    bool mirrorX, bool mirrorY, bool mirrorZ
) {
    doc.beginTransaction();
    std::vector<std::tuple<int, int, int>> pts;
    collectSymmetryPoints(doc, x, y, z, mirrorX, mirrorY, mirrorZ, pts);
    int changed = 0;
    for (const auto& [px, py, pz] : pts) {
        if (doc.setVoxelActive(px, py, pz, colorIndex)) {
            ++changed;
        }
    }
    doc.endTransaction();
    return changed;
}

int VoxelTools::setVoxelsBatch(
    VoxelDocument& doc,
    const std::vector<VoxelEditItem>& items,
    bool mirrorX, bool mirrorY, bool mirrorZ
) {
    doc.beginTransaction();
    int changed = 0;
    std::vector<std::tuple<int, int, int>> pts;
    for (const auto& item : items) {
        collectSymmetryPoints(doc, item.x, item.y, item.z, mirrorX, mirrorY, mirrorZ, pts);
        for (const auto& [px, py, pz] : pts) {
            if (doc.setVoxelActive(px, py, pz, item.color)) {
                ++changed;
            }
        }
    }
    doc.endTransaction();
    return changed;
}

int VoxelTools::fillBox(
    VoxelDocument& doc,
    int x0, int y0, int z0,
    int x1, int y1, int z1,
    uint8_t colorIndex,
    bool mirrorX, bool mirrorY, bool mirrorZ
) {
    if (x0 > x1) std::swap(x0, x1);
    if (y0 > y1) std::swap(y0, y1);
    if (z0 > z1) std::swap(z0, z1);
    x0 = std::max(0, x0); y0 = std::max(0, y0); z0 = std::max(0, z0);
    x1 = std::min(doc.sizeX() - 1, x1);
    y1 = std::min(doc.sizeY() - 1, y1);
    z1 = std::min(doc.sizeZ() - 1, z1);

    doc.beginTransaction();
    int changed = 0;
    std::vector<std::tuple<int, int, int>> pts;
    for (int z = z0; z <= z1; ++z) {
        for (int y = y0; y <= y1; ++y) {
            for (int x = x0; x <= x1; ++x) {
                collectSymmetryPoints(doc, x, y, z, mirrorX, mirrorY, mirrorZ, pts);
                for (const auto& [px, py, pz] : pts) {
                    if (doc.setVoxelActive(px, py, pz, colorIndex)) {
                        ++changed;
                    }
                }
            }
        }
    }
    doc.endTransaction();
    return changed;
}

int VoxelTools::fillSphere(
    VoxelDocument& doc,
    float cx, float cy, float cz,
    float radius,
    uint8_t colorIndex,
    bool mirrorX, bool mirrorY, bool mirrorZ
) {
    if (radius <= 0.0f) return 0;
    const int minX = std::max(0, static_cast<int>(std::floor(cx - radius)));
    const int maxX = std::min(doc.sizeX() - 1, static_cast<int>(std::ceil(cx + radius)));
    const int minY = std::max(0, static_cast<int>(std::floor(cy - radius)));
    const int maxY = std::min(doc.sizeY() - 1, static_cast<int>(std::ceil(cy + radius)));
    const int minZ = std::max(0, static_cast<int>(std::floor(cz - radius)));
    const int maxZ = std::min(doc.sizeZ() - 1, static_cast<int>(std::ceil(cz + radius)));

    const float r2 = radius * radius;
    doc.beginTransaction();
    int changed = 0;
    std::vector<std::tuple<int, int, int>> pts;
    for (int z = minZ; z <= maxZ; ++z) {
        for (int y = minY; y <= maxY; ++y) {
            for (int x = minX; x <= maxX; ++x) {
                const float dx = static_cast<float>(x) - cx;
                const float dy = static_cast<float>(y) - cy;
                const float dz = static_cast<float>(z) - cz;
                if (dx * dx + dy * dy + dz * dz <= r2 + 0.25f) {
                    collectSymmetryPoints(doc, x, y, z, mirrorX, mirrorY, mirrorZ, pts);
                    for (const auto& [px, py, pz] : pts) {
                        if (doc.setVoxelActive(px, py, pz, colorIndex)) {
                            ++changed;
                        }
                    }
                }
            }
        }
    }
    doc.endTransaction();
    return changed;
}

int VoxelTools::fillCylinder(
    VoxelDocument& doc,
    float cx, float cy, float cz,
    float radius,
    int height,
    int axis,
    uint8_t colorIndex,
    bool mirrorX, bool mirrorY, bool mirrorZ
) {
    if (radius <= 0.0f || height <= 0) return 0;
    const float r2 = radius * radius;
    doc.beginTransaction();
    int changed = 0;
    std::vector<std::tuple<int, int, int>> pts;

    for (int z = 0; z < doc.sizeZ(); ++z) {
        for (int y = 0; y < doc.sizeY(); ++y) {
            for (int x = 0; x < doc.sizeX(); ++x) {
                bool inside = false;
                if (axis == 0) {
                    const int base = static_cast<int>(std::floor(cx));
                    if (x >= base && x < base + height) {
                        const float dy = static_cast<float>(y) - cy;
                        const float dz = static_cast<float>(z) - cz;
                        inside = (dy * dy + dz * dz <= r2 + 0.25f);
                    }
                } else if (axis == 2) {
                    const int base = static_cast<int>(std::floor(cz));
                    if (z >= base && z < base + height) {
                        const float dx = static_cast<float>(x) - cx;
                        const float dy = static_cast<float>(y) - cy;
                        inside = (dx * dx + dy * dy <= r2 + 0.25f);
                    }
                } else {
                    const int base = static_cast<int>(std::floor(cy));
                    if (y >= base && y < base + height) {
                        const float dx = static_cast<float>(x) - cx;
                        const float dz = static_cast<float>(z) - cz;
                        inside = (dx * dx + dz * dz <= r2 + 0.25f);
                    }
                }
                if (inside) {
                    collectSymmetryPoints(doc, x, y, z, mirrorX, mirrorY, mirrorZ, pts);
                    for (const auto& [px, py, pz] : pts) {
                        if (doc.setVoxelActive(px, py, pz, colorIndex)) {
                            ++changed;
                        }
                    }
                }
            }
        }
    }
    doc.endTransaction();
    return changed;
}

int VoxelTools::floodFill3D(
    VoxelDocument& doc,
    int x, int y, int z,
    uint8_t newColor
) {
    if (!doc.inBounds(x, y, z)) return 0;
    const uint8_t target = doc.getVoxelActive(x, y, z);
    if (target == newColor) return 0;

    doc.beginTransaction();
    int changed = 0;
    std::queue<std::tuple<int, int, int>> q;
    q.emplace(x, y, z);

    std::vector<uint8_t> visited(doc.volumeSize(), 0);
    visited[doc.voxelIndex(x, y, z)] = 1;

    constexpr int dirs[6][3] = {{1,0,0},{-1,0,0},{0,1,0},{0,-1,0},{0,0,1},{0,0,-1}};
    while (!q.empty()) {
        auto [cx, cy, cz] = q.front();
        q.pop();
        if (doc.setVoxelActive(cx, cy, cz, newColor)) {
            ++changed;
        }
        for (const auto& d : dirs) {
            const int nx = cx + d[0];
            const int ny = cy + d[1];
            const int nz = cz + d[2];
            if (!doc.inBounds(nx, ny, nz)) continue;
            const size_t idx = doc.voxelIndex(nx, ny, nz);
            if (visited[idx]) continue;
            if (doc.getVoxelActive(nx, ny, nz) == target) {
                visited[idx] = 1;
                q.emplace(nx, ny, nz);
            }
        }
    }
    doc.endTransaction();
    return changed;
}

int VoxelTools::extrudeFace(
    VoxelDocument& doc,
    int x, int y, int z,
    int nx, int ny, int nz,
    uint8_t colorIndex
) {
    if (!doc.inBounds(x, y, z)) return 0;
    const uint8_t baseColor = doc.getVoxelActive(x, y, z);
    if (baseColor == 0) return 0;
    if (std::abs(nx) + std::abs(ny) + std::abs(nz) != 1) return 0;

    // Collect coplanar exposed voxels of matching color
    std::vector<std::tuple<int, int, int>> toPlace;
    std::vector<uint8_t> visited(doc.volumeSize(), 0);
    std::queue<std::tuple<int, int, int>> q;
    q.emplace(x, y, z);
    visited[doc.voxelIndex(x, y, z)] = 1;

    // 4 tangent directions perpendicular to (nx, ny, nz)
    std::vector<std::tuple<int, int, int>> tangents;
    if (nx == 0) { tangents.emplace_back(1,0,0); tangents.emplace_back(-1,0,0); }
    if (ny == 0) { tangents.emplace_back(0,1,0); tangents.emplace_back(0,-1,0); }
    if (nz == 0) { tangents.emplace_back(0,0,1); tangents.emplace_back(0,0,-1); }

    while (!q.empty()) {
        auto [cx, cy, cz] = q.front();
        q.pop();
        const int ax = cx + nx;
        const int ay = cy + ny;
        const int az = cz + nz;
        if (doc.inBounds(ax, ay, az) && doc.getVoxelActive(ax, ay, az) == 0) {
            toPlace.emplace_back(ax, ay, az);
        } else {
            continue;
        }
        for (const auto& [tx, ty, tz] : tangents) {
            const int px = cx + tx;
            const int py = cy + ty;
            const int pz = cz + tz;
            if (!doc.inBounds(px, py, pz)) continue;
            const size_t idx = doc.voxelIndex(px, py, pz);
            if (visited[idx]) continue;
            if (doc.getVoxelActive(px, py, pz) == baseColor) {
                visited[idx] = 1;
                q.emplace(px, py, pz);
            }
        }
    }

    const uint8_t placeColor = colorIndex == 0 ? baseColor : colorIndex;
    doc.beginTransaction();
    int changed = 0;
    for (const auto& [px, py, pz] : toPlace) {
        if (doc.setVoxelActive(px, py, pz, placeColor)) {
            ++changed;
        }
    }
    doc.endTransaction();
    return changed;
}

int VoxelTools::hollowModel(VoxelDocument& doc) {
    const int sx = doc.sizeX();
    const int sy = doc.sizeY();
    const int sz = doc.sizeZ();
    std::vector<std::tuple<int, int, int>> interior;

    constexpr int dirs[6][3] = {{1,0,0},{-1,0,0},{0,1,0},{0,-1,0},{0,0,1},{0,0,-1}};
    for (int z = 1; z < sz - 1; ++z) {
        for (int y = 1; y < sy - 1; ++y) {
            for (int x = 1; x < sx - 1; ++x) {
                if (doc.getVoxelActive(x, y, z) == 0) continue;
                bool surrounded = true;
                for (const auto& d : dirs) {
                    if (doc.getVoxelActive(x + d[0], y + d[1], z + d[2]) == 0) {
                        surrounded = false;
                        break;
                    }
                }
                if (surrounded) {
                    interior.emplace_back(x, y, z);
                }
            }
        }
    }

    if (interior.empty()) return 0;
    doc.beginTransaction();
    int removed = 0;
    for (const auto& [x, y, z] : interior) {
        if (doc.setVoxelActive(x, y, z, 0)) {
            ++removed;
        }
    }
    doc.endTransaction();
    return removed;
}

int VoxelTools::mirrorModel(VoxelDocument& doc, int axis) {
    const int sx = doc.sizeX();
    const int sy = doc.sizeY();
    const int sz = doc.sizeZ();
    std::vector<VoxelEditItem> edits;

    for (int z = 0; z < sz; ++z) {
        for (int y = 0; y < sy; ++y) {
            for (int x = 0; x < sx; ++x) {
                const uint8_t c = doc.getVoxelActive(x, y, z);
                if (c == 0) continue;
                int mx = x, my = y, mz = z;
                if (axis == 0) mx = sx - 1 - x;
                else if (axis == 1) my = sy - 1 - y;
                else mz = sz - 1 - z;
                if (doc.getVoxelActive(mx, my, mz) == 0) {
                    edits.push_back(VoxelEditItem{mx, my, mz, c});
                }
            }
        }
    }
    if (edits.empty()) return 0;
    doc.beginTransaction();
    int changed = 0;
    for (const auto& e : edits) {
        if (doc.setVoxelActive(e.x, e.y, e.z, e.color)) {
            ++changed;
        }
    }
    doc.endTransaction();
    return changed;
}

int VoxelTools::clearActiveLayer(VoxelDocument& doc) {
    doc.beginTransaction();
    int cleared = 0;
    for (int z = 0; z < doc.sizeZ(); ++z) {
        for (int y = 0; y < doc.sizeY(); ++y) {
            for (int x = 0; x < doc.sizeX(); ++x) {
                if (doc.setVoxelActive(x, y, z, 0)) {
                    ++cleared;
                }
            }
        }
    }
    doc.endTransaction();
    return cleared;
}

int VoxelTools::moveSelection(VoxelDocument& doc, int dx, int dy, int dz) {
    if (!doc.selectionActive()) return 0;
    doc.beginTransaction();
    doc.liftSelectionToFloating();
    auto& f = doc.floatingMut();
    if (!f.active) { doc.endTransaction(); return 0; }
    doc.pushUndoSnapshot();
    f.ox = std::clamp(f.ox + dx, -(f.sx - 1), doc.sizeX() - 1);
    f.oy = std::clamp(f.oy + dy, -(f.sy - 1), doc.sizeY() - 1);
    f.oz = std::clamp(f.oz + dz, -(f.sz - 1), doc.sizeZ() - 1);
    // Sync selection box without committing floating buffer
    const int nx0 = std::clamp(f.ox, 0, doc.sizeX() - 1);
    const int ny0 = std::clamp(f.oy, 0, doc.sizeY() - 1);
    const int nz0 = std::clamp(f.oz, 0, doc.sizeZ() - 1);
    const int nx1 = std::clamp(f.ox + f.sx - 1, 0, doc.sizeX() - 1);
    const int ny1 = std::clamp(f.oy + f.sy - 1, 0, doc.sizeY() - 1);
    const int nz1 = std::clamp(f.oz + f.sz - 1, 0, doc.sizeZ() - 1);
    FloatingSelection saved = std::move(f);
    doc.floatingMut().active = false;
    doc.setSelection(nx0, ny0, nz0, nx1, ny1, nz1);
    doc.floatingMut() = std::move(saved);
    doc.markDirty();
    doc.endTransaction();
    return 1;
}

int VoxelTools::rotateSelectionY90(VoxelDocument& doc) {
    if (!doc.selectionActive()) return 0;
    doc.beginTransaction();
    doc.liftSelectionToFloating();
    auto& f = doc.floatingMut();
    if (!f.active) { doc.endTransaction(); return 0; }
    doc.pushUndoSnapshot();

    const int oldSx = f.sx, oldSy = f.sy, oldSz = f.sz;
    const int newSx = oldSz, newSz = oldSx;
    std::vector<uint8_t> rot(static_cast<size_t>(newSx) * oldSy * newSz, 0);
    for (int z = 0; z < oldSz; ++z) {
        for (int y = 0; y < oldSy; ++y) {
            for (int x = 0; x < oldSx; ++x) {
                const uint8_t c = f.voxels[static_cast<size_t>(x) + static_cast<size_t>(y) * oldSx + static_cast<size_t>(z) * oldSx * oldSy];
                if (c != 0) {
                    const int nx = oldSz - 1 - z;
                    const int nz = x;
                    rot[static_cast<size_t>(nx) + static_cast<size_t>(y) * newSx + static_cast<size_t>(nz) * newSx * oldSy] = c;
                }
            }
        }
    }
    f.sx = newSx; f.sz = newSz;
    f.voxels = std::move(rot);

    FloatingSelection saved = std::move(f);
    doc.floatingMut().active = false;
    doc.setSelection(saved.ox, saved.oy, saved.oz, saved.ox + saved.sx - 1, saved.oy + saved.sy - 1, saved.oz + saved.sz - 1);
    doc.floatingMut() = std::move(saved);
    doc.markDirty();
    doc.endTransaction();
    return 1;
}

int VoxelTools::flipSelection(VoxelDocument& doc, int axis) {
    if (!doc.selectionActive()) return 0;
    doc.beginTransaction();
    doc.liftSelectionToFloating();
    auto& f = doc.floatingMut();
    if (!f.active) { doc.endTransaction(); return 0; }
    doc.pushUndoSnapshot();

    std::vector<uint8_t> flp(f.voxels.size(), 0);
    for (int z = 0; z < f.sz; ++z) {
        for (int y = 0; y < f.sy; ++y) {
            for (int x = 0; x < f.sx; ++x) {
                const uint8_t c = f.voxels[static_cast<size_t>(x) + static_cast<size_t>(y) * f.sx + static_cast<size_t>(z) * f.sx * f.sy];
                if (c != 0) {
                    const int nx = (axis == 0) ? (f.sx - 1 - x) : x;
                    const int ny = (axis == 1) ? (f.sy - 1 - y) : y;
                    const int nz = (axis == 2) ? (f.sz - 1 - z) : z;
                    flp[static_cast<size_t>(nx) + static_cast<size_t>(ny) * f.sx + static_cast<size_t>(nz) * f.sx * f.sy] = c;
                }
            }
        }
    }
    f.voxels = std::move(flp);
    doc.markDirty();
    doc.endTransaction();
    return 1;
}

bool VoxelTools::cropToSelection(VoxelDocument& doc) {
    if (!doc.selectionActive()) return false;
    doc.beginTransaction();
    doc.commitFloatingSelection();
    const int x0 = doc.selX0(), y0 = doc.selY0(), z0 = doc.selZ0();
    const int x1 = doc.selX1(), y1 = doc.selY1(), z1 = doc.selZ1();
    const int nx = x1 - x0 + 1;
    const int ny = y1 - y0 + 1;
    const int nz = z1 - z0 + 1;
    if (nx <= 0 || ny <= 0 || nz <= 0) { doc.endTransaction(); return false; }

    const int oldSx = doc.sizeX();
    const int oldSy = doc.sizeY();
    const int oldSz = doc.sizeZ();
    std::vector<std::vector<std::vector<uint8_t>>> croppedLayers;
    const int frameCount = doc.frameCount();
    const size_t newVol = static_cast<size_t>(nx) * static_cast<size_t>(ny) * static_cast<size_t>(nz);

    for (const auto& layer : doc.layers()) {
        std::vector<std::vector<uint8_t>> croppedFrames;
        for (int fi = 0; fi < frameCount; ++fi) {
            std::vector<uint8_t> data(newVol, 0);
            const auto& src = layer.frames[fi];
            for (int z = 0; z < nz; ++z) {
                for (int y = 0; y < ny; ++y) {
                    for (int x = 0; x < nx; ++x) {
                        const int sx = x0 + x, sy = y0 + y, sz = z0 + z;
                        if (sx >= 0 && sx < oldSx && sy >= 0 && sy < oldSy && sz >= 0 && sz < oldSz) {
                            const size_t sIdx = static_cast<size_t>(sx) + static_cast<size_t>(sy) * oldSx + static_cast<size_t>(sz) * oldSx * oldSy;
                            const size_t dIdx = static_cast<size_t>(x) + static_cast<size_t>(y) * nx + static_cast<size_t>(z) * nx * ny;
                            data[dIdx] = src[sIdx];
                        }
                    }
                }
            }
            croppedFrames.push_back(std::move(data));
        }
        croppedLayers.push_back(std::move(croppedFrames));
    }

    doc.resize(nx, ny, nz);
    auto& mutLayers = doc.layersMut();
    for (size_t li = 0; li < mutLayers.size() && li < croppedLayers.size(); ++li) {
        mutLayers[li].frames = std::move(croppedLayers[li]);
    }
    doc.clearSelection();
    doc.markDirty();
    doc.endTransaction();
    return true;
}

std::vector<uint8_t> VoxelTools::extractBoxVoxels(
    const VoxelDocument& doc,
    int x0, int y0, int z0,
    int x1, int y1, int z1
) {
    if (x0 > x1) std::swap(x0, x1);
    if (y0 > y1) std::swap(y0, y1);
    if (z0 > z1) std::swap(z0, z1);
    const int sx = x1 - x0 + 1;
    const int sy = y1 - y0 + 1;
    const int sz = z1 - z0 + 1;
    std::vector<uint8_t> out(static_cast<size_t>(sx) * static_cast<size_t>(sy) * static_cast<size_t>(sz), 0);
    for (int z = 0; z < sz; ++z) {
        for (int y = 0; y < sy; ++y) {
            for (int x = 0; x < sx; ++x) {
                const uint8_t c = doc.getCompositedVoxel(x0 + x, y0 + y, z0 + z);
                out[static_cast<size_t>(x) + static_cast<size_t>(y) * sx + static_cast<size_t>(z) * sx * sy] = c;
            }
        }
    }
    return out;
}

int VoxelTools::placeStamp(
    VoxelDocument& doc,
    int sx, int sy, int sz,
    const std::vector<uint8_t>& voxels,
    int ox, int oy, int oz
) {
    if (sx <= 0 || sy <= 0 || sz <= 0) return 0;
    const size_t expected = static_cast<size_t>(sx) * static_cast<size_t>(sy) * static_cast<size_t>(sz);
    if (voxels.size() < expected) return 0;

    doc.beginTransaction();
    int placed = 0;
    for (int z = 0; z < sz; ++z) {
        for (int y = 0; y < sy; ++y) {
            for (int x = 0; x < sx; ++x) {
                const uint8_t c = voxels[static_cast<size_t>(x) + static_cast<size_t>(y) * sx + static_cast<size_t>(z) * sx * sy];
                if (c != 0) {
                    if (doc.setVoxelActive(ox + x, oy + y, oz + z, c)) ++placed;
                }
            }
        }
    }
    doc.endTransaction();
    return placed;
}

} // namespace voxnib
