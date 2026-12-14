#include "voxel_pathtracer.h"

#include <algorithm>
#include <atomic>
#include <cmath>
#include <thread>
#include <vector>

namespace voxnib {

namespace {

struct Vec3 {
    float x = 0.0f, y = 0.0f, z = 0.0f;
    Vec3 operator+(const Vec3& o) const { return {x + o.x, y + o.y, z + o.z}; }
    Vec3 operator-(const Vec3& o) const { return {x - o.x, y - o.y, z - o.z}; }
    Vec3 operator*(float s) const { return {x * s, y * s, z * s}; }
    Vec3 operator*(const Vec3& o) const { return {x * o.x, y * o.y, z * o.z}; }
    Vec3& operator+=(const Vec3& o) { x += o.x; y += o.y; z += o.z; return *this; }
};

inline float dot(const Vec3& a, const Vec3& b) {
    return a.x * b.x + a.y * b.y + a.z * b.z;
}

inline Vec3 cross(const Vec3& a, const Vec3& b) {
    return {a.y * b.z - a.z * b.y, a.z * b.x - a.x * b.z, a.x * b.y - a.y * b.x};
}

inline Vec3 normalize(const Vec3& v) {
    const float len = std::sqrt(dot(v, v));
    if (len < 1e-6f) return {0.0f, 1.0f, 0.0f};
    return v * (1.0f / len);
}

inline float randFloat(uint32_t& state) {
    state ^= state << 13;
    state ^= state >> 17;
    state ^= state << 5;
    return static_cast<float>(state & 0x00FFFFFFu) / static_cast<float>(0x01000000u);
}

inline Vec3 randomInUnitSphere(uint32_t& rng) {
    while (true) {
        const float x = randFloat(rng) * 2.0f - 1.0f;
        const float y = randFloat(rng) * 2.0f - 1.0f;
        const float z = randFloat(rng) * 2.0f - 1.0f;
        if (x * x + y * y + z * z < 1.0f) return {x, y, z};
    }
}

inline Vec3 cosineSampleHemisphere(const Vec3& n, uint32_t& rng) {
    const float r1 = randFloat(rng);
    const float r2 = randFloat(rng);
    const float phi = 2.0f * 3.14159265f * r1;
    const float r = std::sqrt(r2);
    const float x = r * std::cos(phi);
    const float y = r * std::sin(phi);
    const float z = std::sqrt(std::max(0.0f, 1.0f - r2));

    const Vec3 up = std::abs(n.y) < 0.99f ? Vec3{0.0f, 1.0f, 0.0f} : Vec3{1.0f, 0.0f, 0.0f};
    const Vec3 t = normalize(cross(up, n));
    const Vec3 b = cross(n, t);
    return normalize(t * x + b * y + n * z);
}

struct TraceHit {
    bool hit = false;
    float t = 0.0f;
    Vec3 pos;
    Vec3 normal;
    uint8_t colorIndex = 0;
};

struct EmissiveVoxel {
    Vec3 center;
    Vec3 radiance;
};

TraceHit traceVolume(
    const std::vector<uint8_t>& vol,
    int sx, int sy, int sz,
    const Vec3& orig,
    const Vec3& dir,
    float maxDist = 512.0f
) {
    TraceHit res;
    const float sxF = static_cast<float>(sx);
    const float syF = static_cast<float>(sy);
    const float szF = static_cast<float>(sz);

    float tMin = 0.0f;
    float tMax = maxDist;
    auto slab = [&](float o, float d, float lo, float hi) -> bool {
        if (std::abs(d) < 1e-7f) return o >= lo && o <= hi;
        float t1 = (lo - o) / d;
        float t2 = (hi - o) / d;
        if (t1 > t2) std::swap(t1, t2);
        tMin = std::max(tMin, t1);
        tMax = std::min(tMax, t2);
        return tMin <= tMax;
    };

    const bool hitsBox = slab(orig.x, dir.x, 0.0f, sxF) &&
                         slab(orig.y, dir.y, 0.0f, syF) &&
                         slab(orig.z, dir.z, 0.0f, szF);

    if (hitsBox && tMax >= 0.0f) {
        const float startT = std::max(0.0f, tMin) + 1e-4f;
        const Vec3 p = orig + dir * startT;
        int vx = static_cast<int>(std::floor(p.x));
        int vy = static_cast<int>(std::floor(p.y));
        int vz = static_cast<int>(std::floor(p.z));

        const int stepX = dir.x > 0 ? 1 : (dir.x < 0 ? -1 : 0);
        const int stepY = dir.y > 0 ? 1 : (dir.y < 0 ? -1 : 0);
        const int stepZ = dir.z > 0 ? 1 : (dir.z < 0 ? -1 : 0);

        const float tDeltaX = stepX != 0 ? std::abs(1.0f / dir.x) : 1e30f;
        const float tDeltaY = stepY != 0 ? std::abs(1.0f / dir.y) : 1e30f;
        const float tDeltaZ = stepZ != 0 ? std::abs(1.0f / dir.z) : 1e30f;

        auto nextB = [](float coord, int v, int step) -> float {
            if (step > 0) return static_cast<float>(v + 1) - coord;
            if (step < 0) return coord - static_cast<float>(v);
            return 1e30f;
        };

        float tMaxX = stepX != 0 ? nextB(p.x, vx, stepX) * tDeltaX : 1e30f;
        float tMaxY = stepY != 0 ? nextB(p.y, vy, stepY) * tDeltaY : 1e30f;
        float tMaxZ = stepZ != 0 ? nextB(p.z, vz, stepZ) * tDeltaZ : 1e30f;

        Vec3 normal{0.0f, 1.0f, 0.0f};
        if (tMin > 0.0f) {
            const float eps = 1e-3f;
            if (std::abs(p.x) < eps) normal = {-1, 0, 0};
            else if (std::abs(p.x - sxF) < eps) normal = {1, 0, 0};
            else if (std::abs(p.y) < eps) normal = {0, -1, 0};
            else if (std::abs(p.y - syF) < eps) normal = {0, 1, 0};
            else if (std::abs(p.z) < eps) normal = {0, 0, -1};
            else if (std::abs(p.z - szF) < eps) normal = {0, 0, 1};
        }

        float curT = startT;
        const size_t sxy = static_cast<size_t>(sx) * static_cast<size_t>(sy);
        const int maxSteps = sx + sy + sz + 16;
        for (int i = 0; i < maxSteps; ++i) {
            if (vx < 0 || vx >= sx || vy < 0 || vy >= sy || vz < 0 || vz >= sz) break;
            const uint8_t c = vol[static_cast<size_t>(vx) + static_cast<size_t>(vy) * sx + static_cast<size_t>(vz) * sxy];
            if (c != 0) {
                res.hit = true;
                res.t = curT;
                res.pos = orig + dir * curT;
                res.normal = normal;
                res.colorIndex = c;
                return res;
            }
            if (tMaxX < tMaxY && tMaxX < tMaxZ) {
                curT = startT + tMaxX;
                vx += stepX; tMaxX += tDeltaX;
                normal = {static_cast<float>(-stepX), 0.0f, 0.0f};
            } else if (tMaxY < tMaxZ) {
                curT = startT + tMaxY;
                vy += stepY; tMaxY += tDeltaY;
                normal = {0.0f, static_cast<float>(-stepY), 0.0f};
            } else {
                curT = startT + tMaxZ;
                vz += stepZ; tMaxZ += tDeltaZ;
                normal = {0.0f, 0.0f, static_cast<float>(-stepZ)};
            }
        }
    }
    return res;
}

inline Vec3 acesToneMap(const Vec3& x) {
    constexpr float a = 2.51f, b = 0.03f, c = 2.43f, d = 0.59f, e = 0.14f;
    auto tm = [&](float v) -> float {
        return std::clamp((v * (a * v + b)) / (v * (c * v + d) + e), 0.0f, 1.0f);
    };
    return {tm(x.x), tm(x.y), tm(x.z)};
}

// Inverse of acesToneMap plus the sRGB encode used at write-out, so a backdrop
// authored as an sRGB colour reaches the pixel unchanged. Writing the sRGB value
// straight into the linear buffer (the old `pow(v, 2.2f)` form) made ACES crush
// the night sky to near-black. Solves the quadratic that acesToneMap() implies:
//   (2.43y - 2.51)x^2 + (0.59y - 0.03)x + 0.14y = 0
inline float linearForScreenSrgb(float srgb) {
    const float y = std::pow(std::clamp(srgb, 0.0f, 1.0f), 2.2f);
    const float qa = 2.43f * y - 2.51f;
    const float qb = 0.59f * y - 0.03f;
    const float qc = 0.14f * y;
    const float disc = qb * qb - 4.0f * qa * qc;
    if (disc <= 0.0f || std::abs(qa) < 1e-9f) return y;
    const float root = std::sqrt(disc);
    const float x1 = (-qb + root) / (2.0f * qa);
    const float x2 = (-qb - root) / (2.0f * qa);
    if (x1 > 0.0f && x2 > 0.0f) return std::min(x1, x2);
    return std::max(x1, x2);
}

inline Vec3 screenSrgbVec(float r, float g, float b) {
    return {linearForScreenSrgb(r), linearForScreenSrgb(g), linearForScreenSrgb(b)};
}

} // namespace

std::vector<uint32_t> VoxelPathTracer::render(
    const VoxelDocument& doc,
    int width,
    int height,
    int samples,
    int maxBounces,
    float camX, float camY, float camZ,
    float targetX, float targetY, float targetZ,
    int timeOfDay,
    bool transparentBg,
    float exposure,
    float bloomStrength
) {
    const int w = std::clamp(width, 64, 1024);
    const int h = std::clamp(height, 64, 1024);
    const int spp = std::clamp(samples, 1, 64);
    const int bounces = std::clamp(maxBounces, 1, 4);

    const int sx = doc.sizeX();
    const int sy = doc.sizeY();
    const int sz = doc.sizeZ();
    const auto vol = doc.compositedVolume();
    const auto pal = doc.palette();
    const auto mats = doc.materials();

    std::vector<EmissiveVoxel> emissives;
    const size_t sxy = static_cast<size_t>(sx) * static_cast<size_t>(sy);
    for (int z = 0; z < sz; ++z) {
        for (int y = 0; y < sy; ++y) {
            for (int x = 0; x < sx; ++x) {
                const uint8_t c = vol[static_cast<size_t>(x) + static_cast<size_t>(y) * sx + static_cast<size_t>(z) * sxy];
                if (c == 0) continue;
                const auto& m = mats[c];
                if (m.type == 2 && m.emission > 0.01f) {
                    const uint32_t argb = pal[c];
                    const float r = std::pow(static_cast<float>((argb >> 16) & 0xFF) / 255.0f, 2.2f);
                    const float g = std::pow(static_cast<float>((argb >> 8) & 0xFF) / 255.0f, 2.2f);
                    const float b = std::pow(static_cast<float>(argb & 0xFF) / 255.0f, 2.2f);
                    emissives.push_back(EmissiveVoxel{
                        {x + 0.5f, y + 0.5f, z + 0.5f},
                        Vec3{r, g, b} * (m.emission * 2.8f)
                    });
                }
            }
        }
    }

    // Match ShaderMod sky & lighting colors (linear space for GI, sRGB-matched gradient for BG)
    Vec3 sunDir, sunRad, skyTopGi, skyHorGi, bgTopLin, bgHorLin;
    if (timeOfDay == 1) { // Sunset
        sunDir = normalize({0.75f, 0.36f, 0.52f});
        sunRad = Vec3{1.00f, 0.58f, 0.30f} * 2.6f;
        skyTopGi = Vec3{0.10f, 0.09f, 0.22f} * 1.4f;
        skyHorGi = Vec3{0.44f, 0.22f, 0.16f} * 1.4f;
        // Authored as sRGB and inverse-ACES'd so the sunset backdrop survives tone mapping.
        bgTopLin = screenSrgbVec(0.10f, 0.09f, 0.20f);
        bgHorLin = screenSrgbVec(0.42f, 0.20f, 0.16f);
    } else if (timeOfDay == 2) { // Night
        sunDir = normalize({-0.40f, 0.70f, -0.35f});
        sunRad = Vec3{0.26f, 0.36f, 0.58f} * 0.65f;
        skyTopGi = Vec3{0.05f, 0.07f, 0.14f};
        skyHorGi = Vec3{0.09f, 0.12f, 0.22f};
        // Targets sampled from the ShaderMod night viewport: (8,10,21) overhead
        // lifting to (15,20,36) at the horizon, so the backdrop carries the same
        // lifted, slightly blue night as ShaderMod and no seam against the ground.
        bgTopLin = screenSrgbVec(0.0314f, 0.0392f, 0.0824f);
        bgHorLin = screenSrgbVec(0.0588f, 0.0784f, 0.1412f);
    } else { // Day
        sunDir = normalize({0.55f, 0.78f, 0.38f});
        sunRad = Vec3{1.00f, 0.96f, 0.90f} * 3.3f;
        skyTopGi = Vec3{0.18f, 0.28f, 0.45f};
        skyHorGi = Vec3{0.34f, 0.42f, 0.56f};
        // Authored as sRGB and inverse-ACES'd so the day backdrop survives tone mapping.
        bgTopLin = screenSrgbVec(0.11f, 0.18f, 0.30f);
        bgHorLin = screenSrgbVec(0.24f, 0.30f, 0.42f);
    }

    const Vec3 camOrigin{camX, camY, camZ};
    const Vec3 forward = normalize(Vec3{targetX, targetY, targetZ} - camOrigin);
    const Vec3 right = normalize(cross(forward, Vec3{0.0f, 1.0f, 0.0f}));
    const Vec3 up = cross(right, forward);
    const float aspect = static_cast<float>(w) / static_cast<float>(h);
    const float tanHalfFov = std::tan(22.5f * 3.14159265f / 180.0f);

    const size_t pixelCount = static_cast<size_t>(w) * static_cast<size_t>(h);
    std::vector<Vec3> hdrBuf(pixelCount, Vec3{0.0f, 0.0f, 0.0f});
    std::vector<uint8_t> alphaBuf(pixelCount, 255);
    std::atomic<int> nextRow{0};

    const unsigned hw = std::thread::hardware_concurrency();
    const int numThreads = static_cast<int>(std::clamp(hw == 0 ? 4u : hw, 2u, 8u));

    auto worker = [&]() {
        while (true) {
            const int py = nextRow.fetch_add(1);
            if (py >= h) break;

            const float screenV = 1.0f - static_cast<float>(py) / static_cast<float>(h);
            const float skyT = std::clamp((screenV - 0.05f) / 0.90f, 0.0f, 1.0f);
            const Vec3 screenSky = bgHorLin * (1.0f - skyT) + bgTopLin * skyT;

            for (int px = 0; px < w; ++px) {
                uint32_t rng = static_cast<uint32_t>((py * 1973 + px * 9277 + 1337) | 1u);
                Vec3 accum{0.0f, 0.0f, 0.0f};
                int hitPrimaryCount = 0;

                for (int s = 0; s < spp; ++s) {
                    const float jx = randFloat(rng);
                    const float jy = randFloat(rng);
                    const float ndcX = (2.0f * (px + jx) / static_cast<float>(w) - 1.0f) * aspect * tanHalfFov;
                    const float ndcY = (1.0f - 2.0f * (py + jy) / static_cast<float>(h)) * tanHalfFov;

                    Vec3 rayOrig = camOrigin;
                    Vec3 rayDir = normalize(forward + right * ndcX + up * ndcY);
                    Vec3 throughput{1.0f, 1.0f, 1.0f};
                    Vec3 radiance{0.0f, 0.0f, 0.0f};

                    for (int bounce = 0; bounce < bounces; ++bounce) {
                        const TraceHit hit = traceVolume(vol, sx, sy, sz, rayOrig, rayDir);
                        if (!hit.hit) {
                            if (bounce == 0) {
                                if (!transparentBg) radiance += screenSky;
                            } else {
                                const float t = std::clamp(rayDir.y * 0.5f + 0.5f, 0.0f, 1.0f);
                                Vec3 env = skyHorGi * (1.0f - t) + skyTopGi * t;
                                radiance += throughput * env;
                            }
                            break;
                        }

                        if (bounce == 0) ++hitPrimaryCount;

                        const uint32_t argb = pal[hit.colorIndex];
                        const Vec3 albedo{
                            std::pow(static_cast<float>((argb >> 16) & 0xFF) / 255.0f, 2.2f),
                            std::pow(static_cast<float>((argb >> 8) & 0xFF) / 255.0f, 2.2f),
                            std::pow(static_cast<float>(argb & 0xFF) / 255.0f, 2.2f)
                        };
                        const VoxelMaterial& mat = mats[hit.colorIndex];

                        if (mat.type == 2 && mat.emission > 0.01f) {
                            if (bounce == 0) {
                                radiance += throughput * albedo * (mat.emission * 3.2f);
                            }
                            break;
                        }

                        const Vec3 pBias = hit.pos + hit.normal * 1e-3f;

                        // 1. Direct Sun Shadow Ray (soft cone)
                        const Vec3 jitterSun = normalize(sunDir + randomInUnitSphere(rng) * 0.045f);
                        const float sunCos = dot(hit.normal, jitterSun);
                        if (sunCos > 0.0f) {
                            const TraceHit sHit = traceVolume(vol, sx, sy, sz, pBias, jitterSun, 256.0f);
                            if (!sHit.hit) {
                                radiance += throughput * albedo * sunRad * (sunCos / 3.14159f);
                            }
                        }

                        // 2. Direct Emissive NEE (bright colored point lights in Night/Sunset/Day)
                        if (!emissives.empty() && mat.type != 1) {
                            const size_t eIdx = static_cast<size_t>(randFloat(rng) * emissives.size()) % emissives.size();
                            const auto& em = emissives[eIdx];
                            Vec3 toLight = em.center + randomInUnitSphere(rng) * 0.35f - pBias;
                            const float dist2 = dot(toLight, toLight);
                            const float dist = std::sqrt(dist2);
                            if (dist > 0.05f && dist < 24.0f) {
                                Vec3 lDir = toLight * (1.0f / dist);
                                const float lCos = dot(hit.normal, lDir);
                                if (lCos > 0.0f) {
                                    const TraceHit lHit = traceVolume(vol, sx, sy, sz, pBias, lDir, dist - 0.65f);
                                    if (!lHit.hit) {
                                        const float atten = static_cast<float>(emissives.size()) * lCos / (1.0f + dist2 * 0.24f);
                                        radiance += throughput * (albedo * 0.85f + Vec3{0.15f, 0.15f, 0.15f}) * em.radiance * atten * 0.55f;
                                    }
                                }
                            }
                        }

                        // 3. Next Bounce
                        rayOrig = pBias;
                        if (mat.type == 1) {
                            Vec3 refl = rayDir - hit.normal * (2.0f * dot(rayDir, hit.normal));
                            rayDir = normalize(refl + randomInUnitSphere(rng) * mat.roughness);
                            if (dot(rayDir, hit.normal) <= 0.0f) break;
                            throughput = throughput * albedo;
                        } else {
                            rayDir = cosineSampleHemisphere(hit.normal, rng);
                            throughput = throughput * albedo;
                        }
                    }
                    accum += radiance;
                }

                const size_t idx = static_cast<size_t>(py) * static_cast<size_t>(w) + static_cast<size_t>(px);
                hdrBuf[idx] = accum * (1.0f / static_cast<float>(spp));
                alphaBuf[idx] = transparentBg
                    ? static_cast<uint8_t>(std::clamp((hitPrimaryCount * 255) / spp, 0, 255))
                    : 255;
            }
        }
    };

    std::vector<std::thread> threads;
    threads.reserve(static_cast<size_t>(numThreads));
    for (int i = 0; i < numThreads; ++i) threads.emplace_back(worker);
    for (auto& t : threads) t.join();

    // Exposure is applied to the linear HDR buffer before bloom, so raising it also
    // lets more pixels cross the bloom threshold (matches a camera opening up).
    const float expo = std::clamp(exposure, 0.05f, 8.0f);
    if (std::abs(expo - 1.0f) > 1e-4f) {
        for (auto& c : hdrBuf) c = c * expo;
    }

    // Linear HDR Separable Emissive Bloom Pass
    const float bloomGain = std::max(0.0f, bloomStrength);
    const bool doBloom = bloomGain > 1e-3f;
    std::vector<Vec3> bloomA(pixelCount, Vec3{0.0f, 0.0f, 0.0f});
    std::vector<Vec3> bloomB(pixelCount, Vec3{0.0f, 0.0f, 0.0f});
    for (size_t i = 0; doBloom && i < pixelCount; ++i) {
        const Vec3& c = hdrBuf[i];
        const float peak = std::max({c.x, c.y, c.z});
        if (peak > 1.0f) {
            const float wgt = std::min((peak - 1.0f) * 0.85f, 2.5f) / peak;
            bloomA[i] = c * wgt;
        }
    }

    const int radius = std::clamp(w / 48, 4, 12);
    // Horizontal box/tent blur x2 -> approximates Gaussian nicely
    for (int pass = 0; doBloom && pass < 2; ++pass) {
        for (int py = 0; py < h; ++py) {
            for (int px = 0; px < w; ++px) {
                Vec3 sum{0, 0, 0};
                float wsum = 0.0f;
                for (int dx = -radius; dx <= radius; ++dx) {
                    const int sxIdx = std::clamp(px + dx, 0, w - 1);
                    const float wt = static_cast<float>(radius + 1 - std::abs(dx));
                    sum += bloomA[static_cast<size_t>(py) * w + sxIdx] * wt;
                    wsum += wt;
                }
                bloomB[static_cast<size_t>(py) * w + px] = sum * (1.0f / wsum);
            }
        }
        for (int py = 0; py < h; ++py) {
            for (int px = 0; px < w; ++px) {
                Vec3 sum{0, 0, 0};
                float wsum = 0.0f;
                for (int dy = -radius; dy <= radius; ++dy) {
                    const int syIdx = std::clamp(py + dy, 0, h - 1);
                    const float wt = static_cast<float>(radius + 1 - std::abs(dy));
                    sum += bloomB[static_cast<size_t>(syIdx) * w + px] * wt;
                    wsum += wt;
                }
                bloomA[static_cast<size_t>(py) * w + px] = sum * (1.0f / wsum);
            }
        }
    }

    std::vector<uint32_t> out(pixelCount, 0);
    for (size_t i = 0; i < pixelCount; ++i) {
        Vec3 combined = doBloom ? (hdrBuf[i] + bloomA[i] * (0.65f * bloomGain)) : hdrBuf[i];
        Vec3 mapped = acesToneMap(combined);
        const uint32_t a = alphaBuf[i];
        const uint32_t r = static_cast<uint32_t>(std::clamp(std::pow(mapped.x, 1.0f / 2.2f) * 255.0f + 0.5f, 0.0f, 255.0f));
        const uint32_t g = static_cast<uint32_t>(std::clamp(std::pow(mapped.y, 1.0f / 2.2f) * 255.0f + 0.5f, 0.0f, 255.0f));
        const uint32_t b = static_cast<uint32_t>(std::clamp(std::pow(mapped.z, 1.0f / 2.2f) * 255.0f + 0.5f, 0.0f, 255.0f));
        out[i] = (a << 24) | (r << 16) | (g << 8) | b;
    }

    return out;
}

} // namespace voxnib
