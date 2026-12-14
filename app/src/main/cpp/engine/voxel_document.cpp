#include "voxel_document.h"

#include <algorithm>
#include <cstring>

namespace voxnib {

namespace {

// Endesga-32 starter palette (ARGB)
constexpr std::array<uint32_t, 32> kEndesga32 = {
    0xFFBE4A2F, 0xFFD77643, 0xFFEAD4AA, 0xFFE4A672,
    0xFFB86F50, 0xFF733E39, 0xFF3E2731, 0xFFA22633,
    0xFFE43B44, 0xFFF77622, 0xFFFEAE34, 0xFFFEE761,
    0xFF63C74D, 0xFF3E8948, 0xFF265C42, 0xFF193C3E,
    0xFF124E89, 0xFF0099DB, 0xFF2CE8F5, 0xFFFFFFFF,
    0xFFC0CBDC, 0xFF8B9BB4, 0xFF5A6988, 0xFF3A4466,
    0xFF262B44, 0xFF181425, 0xFFFF0044, 0xFF68386C,
    0xFFB55088, 0xFFF6757A, 0xFFE8B796, 0xFFC28569
};

} // namespace

VoxelDocument::VoxelDocument() {
    loadDefaultPalette();
    resetMaterials();
    reset(DEFAULT_VOXEL_DIM, DEFAULT_VOXEL_DIM, DEFAULT_VOXEL_DIM);
}

void VoxelDocument::resetMaterials() {
    for (auto& m : materials_) {
        m = VoxelMaterial{};
    }
}

void VoxelDocument::setMaterial(int index, int type, float emission, float metallic, float roughness) {
    if (index <= 0 || index >= 256) return;
    recordUndoBeforeEdit();
    VoxelMaterial m;
    m.type = static_cast<uint8_t>(std::clamp(type, 0, 2));
    m.emission = std::clamp(emission, 0.0f, 3.0f);
    m.metallic = std::clamp(metallic, 0.0f, 1.0f);
    m.roughness = std::clamp(roughness, 0.05f, 1.0f);
    materials_[index] = m;
    markDirty();
}

void VoxelDocument::loadDefaultPalette() {
    palette_.fill(0xFF808080);
    palette_[0] = 0x00000000;
    for (size_t i = 0; i < kEndesga32.size(); ++i) {
        palette_[i + 1] = kEndesga32[i];
    }
    // Fill remaining 33..255 with an RGB cube + grayscale ramp for .vox compatibility
    int idx = 33;
    for (int r = 0; r < 6 && idx < 256; ++r) {
        for (int g = 0; g < 6 && idx < 256; ++g) {
            for (int b = 0; b < 6 && idx < 256; ++b) {
                uint32_t rr = static_cast<uint32_t>(r * 51);
                uint32_t gg = static_cast<uint32_t>(g * 51);
                uint32_t bb = static_cast<uint32_t>(b * 51);
                palette_[idx++] = 0xFF000000u | (rr << 16) | (gg << 8) | bb;
            }
        }
    }
    while (idx < 256) {
        uint32_t v = static_cast<uint32_t>((idx - 249) * 36);
        v = std::min(v, 255u);
        palette_[idx++] = 0xFF000000u | (v << 16) | (v << 8) | v;
    }
}

void VoxelDocument::reset(int sx, int sy, int sz) {
    sizeX_ = std::clamp(sx, 1, MAX_VOXEL_DIM);
    sizeY_ = std::clamp(sy, 1, MAX_VOXEL_DIM);
    sizeZ_ = std::clamp(sz, 1, MAX_VOXEL_DIM);

    frames_.clear();
    frames_.push_back(VoxelFrame{1, 150});
    nextFrameId_ = 2;

    layers_.clear();
    VoxelLayer layer;
    layer.id = 1;
    layer.name = "Layer 1";
    layer.visible = true;
    layer.locked = false;
    layer.frames.emplace_back(volumeSize(), 0);
    layers_.push_back(std::move(layer));
    nextLayerId_ = 2;

    activeLayerIndex_ = 0;
    activeFrameIndex_ = 0;
    selectionActive_ = false;
    selX0_ = selY0_ = selZ0_ = selX1_ = selY1_ = selZ1_ = 0;
    floating_ = FloatingSelection{};
    undoStack_.clear();
    redoStack_.clear();
    txDepth_ = 0;
    txCaptured_ = false;
    markDirty();
}

bool VoxelDocument::resize(int newX, int newY, int newZ) {
    newX = std::clamp(newX, 1, MAX_VOXEL_DIM);
    newY = std::clamp(newY, 1, MAX_VOXEL_DIM);
    newZ = std::clamp(newZ, 1, MAX_VOXEL_DIM);
    if (newX == sizeX_ && newY == sizeY_ && newZ == sizeZ_) return true;

    recordUndoBeforeEdit();

    const size_t newVol = static_cast<size_t>(newX) * static_cast<size_t>(newY) * static_cast<size_t>(newZ);
    const int copyX = std::min(sizeX_, newX);
    const int copyY = std::min(sizeY_, newY);
    const int copyZ = std::min(sizeZ_, newZ);

    for (auto& layer : layers_) {
        for (auto& frameData : layer.frames) {
            std::vector<uint8_t> next(newVol, 0);
            for (int z = 0; z < copyZ; ++z) {
                for (int y = 0; y < copyY; ++y) {
                    const size_t srcOff = static_cast<size_t>(y) * sizeX_ + static_cast<size_t>(z) * sizeX_ * sizeY_;
                    const size_t dstOff = static_cast<size_t>(y) * newX + static_cast<size_t>(z) * newX * newY;
                    std::memcpy(next.data() + dstOff, frameData.data() + srcOff, static_cast<size_t>(copyX));
                }
            }
            frameData = std::move(next);
        }
    }

    sizeX_ = newX;
    sizeY_ = newY;
    sizeZ_ = newZ;
    markDirty();
    return true;
}

bool VoxelDocument::setActiveLayer(int idx) {
    if (idx < 0 || idx >= layerCount()) return false;
    activeLayerIndex_ = idx;
    return true;
}

bool VoxelDocument::setActiveFrame(int idx) {
    if (idx < 0 || idx >= frameCount()) return false;
    if (activeFrameIndex_ != idx) {
        activeFrameIndex_ = idx;
        markDirty();
    }
    return true;
}

int VoxelDocument::addLayer(const std::string& name) {
    recordUndoBeforeEdit();
    VoxelLayer layer;
    layer.id = nextLayerId_++;
    layer.name = name.empty() ? ("Layer " + std::to_string(layer.id)) : name;
    layer.visible = true;
    layer.locked = false;
    layer.frames.assign(frames_.size(), std::vector<uint8_t>(volumeSize(), 0));
    layers_.push_back(std::move(layer));
    activeLayerIndex_ = static_cast<int>(layers_.size()) - 1;
    markDirty();
    return activeLayerIndex_;
}

bool VoxelDocument::deleteLayer(int idx) {
    if (layerCount() <= 1 || idx < 0 || idx >= layerCount()) return false;
    recordUndoBeforeEdit();
    layers_.erase(layers_.begin() + idx);
    activeLayerIndex_ = std::clamp(activeLayerIndex_, 0, layerCount() - 1);
    markDirty();
    return true;
}

bool VoxelDocument::renameLayer(int idx, const std::string& name) {
    if (idx < 0 || idx >= layerCount() || name.empty()) return false;
    recordUndoBeforeEdit();
    layers_[idx].name = name;
    markDirty();
    return true;
}

bool VoxelDocument::setLayerVisible(int idx, bool visible) {
    if (idx < 0 || idx >= layerCount()) return false;
    if (layers_[idx].visible == visible) return true;
    recordUndoBeforeEdit();
    layers_[idx].visible = visible;
    markDirty();
    return true;
}

bool VoxelDocument::setLayerLocked(int idx, bool locked) {
    if (idx < 0 || idx >= layerCount()) return false;
    if (layers_[idx].locked == locked) return true;
    recordUndoBeforeEdit();
    layers_[idx].locked = locked;
    markDirty();
    return true;
}

int VoxelDocument::addFrame(bool duplicateActive, int durationMs) {
    recordUndoBeforeEdit();
    VoxelFrame f;
    f.id = nextFrameId_++;
    f.durationMs = std::clamp(durationMs, 16, 10000);
    frames_.push_back(f);

    const int srcIdx = activeFrameIndex_;
    for (auto& layer : layers_) {
        if (duplicateActive && srcIdx >= 0 && srcIdx < static_cast<int>(layer.frames.size())) {
            layer.frames.push_back(layer.frames[srcIdx]);
        } else {
            layer.frames.emplace_back(volumeSize(), 0);
        }
    }
    activeFrameIndex_ = static_cast<int>(frames_.size()) - 1;
    markDirty();
    return activeFrameIndex_;
}

bool VoxelDocument::deleteFrame(int idx) {
    if (frameCount() <= 1 || idx < 0 || idx >= frameCount()) return false;
    recordUndoBeforeEdit();
    frames_.erase(frames_.begin() + idx);
    for (auto& layer : layers_) {
        if (idx < static_cast<int>(layer.frames.size())) {
            layer.frames.erase(layer.frames.begin() + idx);
        }
    }
    activeFrameIndex_ = std::clamp(activeFrameIndex_, 0, frameCount() - 1);
    markDirty();
    return true;
}

bool VoxelDocument::setFrameDuration(int idx, int durationMs) {
    if (idx < 0 || idx >= frameCount()) return false;
    recordUndoBeforeEdit();
    frames_[idx].durationMs = std::clamp(durationMs, 16, 10000);
    markDirty();
    return true;
}

uint8_t VoxelDocument::getVoxelActive(int x, int y, int z) const {
    if (!inBounds(x, y, z)) return 0;
    const auto& frameData = layers_[activeLayerIndex_].frames[activeFrameIndex_];
    return frameData[voxelIndex(x, y, z)];
}

bool VoxelDocument::setVoxelActive(int x, int y, int z, uint8_t colorIndex) {
    if (!inBounds(x, y, z)) return false;
    if (layers_[activeLayerIndex_].locked) return false;
    auto& frameData = layers_[activeLayerIndex_].frames[activeFrameIndex_];
    const size_t idx = voxelIndex(x, y, z);
    if (frameData[idx] == colorIndex) return false;
    recordUndoBeforeEdit();
    frameData[idx] = colorIndex;
    markDirty();
    return true;
}

const std::vector<uint8_t>& VoxelDocument::compositedVolume() const {
    if (!compositeDirty_) return compositeCache_;
    const size_t vol = volumeSize();
    compositeCache_.assign(vol, 0);
    for (const auto& layer : layers_) {
        if (!layer.visible) continue;
        if (activeFrameIndex_ < 0 || activeFrameIndex_ >= static_cast<int>(layer.frames.size())) continue;
        const auto& src = layer.frames[activeFrameIndex_];
        for (size_t i = 0; i < vol; ++i) {
            if (src[i] != 0) {
                compositeCache_[i] = src[i];
            }
        }
    }
    if (floating_.active) {
        for (int z = 0; z < floating_.sz; ++z) {
            for (int y = 0; y < floating_.sy; ++y) {
                for (int x = 0; x < floating_.sx; ++x) {
                    const uint8_t c = floating_.voxels[
                        static_cast<size_t>(x) +
                        static_cast<size_t>(y) * floating_.sx +
                        static_cast<size_t>(z) * floating_.sx * floating_.sy
                    ];
                    if (c != 0) {
                        const int wx = floating_.ox + x;
                        const int wy = floating_.oy + y;
                        const int wz = floating_.oz + z;
                        if (inBounds(wx, wy, wz)) {
                            compositeCache_[voxelIndex(wx, wy, wz)] = c;
                        }
                    }
                }
            }
        }
    }
    compositeDirty_ = false;
    return compositeCache_;
}

uint8_t VoxelDocument::getCompositedVoxel(int x, int y, int z) const {
    if (!inBounds(x, y, z)) return 0;
    const auto& vol = compositedVolume();
    return vol[voxelIndex(x, y, z)];
}

int VoxelDocument::countNonEmptyVoxels() const {
    const auto& vol = compositedVolume();
    int count = 0;
    for (uint8_t v : vol) {
        if (v != 0) ++count;
    }
    return count;
}

uint32_t VoxelDocument::getPaletteColor(int index) const {
    if (index <= 0 || index >= 256) return 0x00000000;
    return palette_[index];
}

void VoxelDocument::setPaletteColor(int index, uint32_t argb) {
    if (index <= 0 || index >= 256) return;
    recordUndoBeforeEdit();
    palette_[index] = argb | 0xFF000000u;
    markDirty();
}

void VoxelDocument::setPalette(const std::vector<uint32_t>& colors) {
    recordUndoBeforeEdit();
    const int n = std::min(static_cast<int>(colors.size()), 255);
    for (int i = 0; i < n; ++i) {
        palette_[i + 1] = colors[i] | 0xFF000000u;
    }
    markDirty();
}

void VoxelDocument::beginTransaction() {
    if (txDepth_ == 0) {
        txCaptured_ = false;
    }
    ++txDepth_;
}

void VoxelDocument::endTransaction() {
    if (txDepth_ > 0) {
        --txDepth_;
        if (txDepth_ == 0) {
            txCaptured_ = false;
        }
    }
}

void VoxelDocument::pushUndoSnapshot() {
    if (undoStack_.size() >= MAX_UNDO_STATES) {
        undoStack_.erase(undoStack_.begin());
    }
    undoStack_.push_back(captureSnapshot());
    redoStack_.clear();
}

void VoxelDocument::recordUndoBeforeEdit() {
    if (txDepth_ > 0) {
        if (!txCaptured_) {
            pushUndoSnapshot();
            txCaptured_ = true;
        }
        return;
    }
    pushUndoSnapshot();
}

bool VoxelDocument::undo() {
    if (undoStack_.empty()) return false;
    if (redoStack_.size() >= MAX_UNDO_STATES) {
        redoStack_.erase(redoStack_.begin());
    }
    redoStack_.push_back(captureSnapshot());
    DocumentSnapshot snap = std::move(undoStack_.back());
    undoStack_.pop_back();
    restoreSnapshot(snap);
    markDirty();
    return true;
}

bool VoxelDocument::redo() {
    if (redoStack_.empty()) return false;
    if (undoStack_.size() >= MAX_UNDO_STATES) {
        undoStack_.erase(undoStack_.begin());
    }
    undoStack_.push_back(captureSnapshot());
    DocumentSnapshot snap = std::move(redoStack_.back());
    redoStack_.pop_back();
    restoreSnapshot(snap);
    markDirty();
    return true;
}

DocumentSnapshot VoxelDocument::captureSnapshot() const {
    DocumentSnapshot snap;
    snap.sizeX = sizeX_;
    snap.sizeY = sizeY_;
    snap.sizeZ = sizeZ_;
    snap.activeLayerIndex = activeLayerIndex_;
    snap.activeFrameIndex = activeFrameIndex_;
    snap.layers = layers_;
    snap.frames = frames_;
    snap.palette = palette_;
    snap.materials = materials_;
    snap.selectionActive = selectionActive_;
    snap.selX0 = selX0_; snap.selY0 = selY0_; snap.selZ0 = selZ0_;
    snap.selX1 = selX1_; snap.selY1 = selY1_; snap.selZ1 = selZ1_;
    snap.floating = floating_;
    return snap;
}

void VoxelDocument::restoreSnapshot(const DocumentSnapshot& snap) {
    sizeX_ = snap.sizeX;
    sizeY_ = snap.sizeY;
    sizeZ_ = snap.sizeZ;
    activeLayerIndex_ = std::clamp(snap.activeLayerIndex, 0, static_cast<int>(snap.layers.size()) - 1);
    activeFrameIndex_ = std::clamp(snap.activeFrameIndex, 0, static_cast<int>(snap.frames.size()) - 1);
    layers_ = snap.layers;
    frames_ = snap.frames;
    palette_ = snap.palette;
    materials_ = snap.materials;
    selectionActive_ = snap.selectionActive;
    selX0_ = snap.selX0; selY0_ = snap.selY0; selZ0_ = snap.selZ0;
    selX1_ = snap.selX1; selY1_ = snap.selY1; selZ1_ = snap.selZ1;
    floating_ = snap.floating;
}

void VoxelDocument::setSelection(int x0, int y0, int z0, int x1, int y1, int z1) {
    if (floating_.active) {
        commitFloatingSelection();
    }
    if (x0 > x1) std::swap(x0, x1);
    if (y0 > y1) std::swap(y0, y1);
    if (z0 > z1) std::swap(z0, z1);
    selX0_ = std::clamp(x0, 0, sizeX_ - 1);
    selY0_ = std::clamp(y0, 0, sizeY_ - 1);
    selZ0_ = std::clamp(z0, 0, sizeZ_ - 1);
    selX1_ = std::clamp(x1, 0, sizeX_ - 1);
    selY1_ = std::clamp(y1, 0, sizeY_ - 1);
    selZ1_ = std::clamp(z1, 0, sizeZ_ - 1);
    selectionActive_ = true;
    ++revision_;
}

void VoxelDocument::liftSelectionToFloating() {
    if (!selectionActive_ || floating_.active) return;
    if (layers_[activeLayerIndex_].locked) return;
    recordUndoBeforeEdit();

    const int sx = selX1_ - selX0_ + 1;
    const int sy = selY1_ - selY0_ + 1;
    const int sz = selZ1_ - selZ0_ + 1;
    FloatingSelection f;
    f.active = true;
    f.ox = selX0_; f.oy = selY0_; f.oz = selZ0_;
    f.sx = sx; f.sy = sy; f.sz = sz;
    f.voxels.assign(static_cast<size_t>(sx) * static_cast<size_t>(sy) * static_cast<size_t>(sz), 0);

    auto& frameData = layers_[activeLayerIndex_].frames[activeFrameIndex_];
    for (int z = 0; z < sz; ++z) {
        for (int y = 0; y < sy; ++y) {
            for (int x = 0; x < sx; ++x) {
                const size_t wIdx = voxelIndex(selX0_ + x, selY0_ + y, selZ0_ + z);
                const uint8_t c = frameData[wIdx];
                if (c != 0) {
                    f.voxels[static_cast<size_t>(x) + static_cast<size_t>(y) * sx + static_cast<size_t>(z) * sx * sy] = c;
                    frameData[wIdx] = 0;
                }
            }
        }
    }
    floating_ = std::move(f);
    markDirty();
}

void VoxelDocument::commitFloatingSelection() {
    if (!floating_.active) return;
    if (!layers_[activeLayerIndex_].locked) {
        recordUndoBeforeEdit();
        auto& frameData = layers_[activeLayerIndex_].frames[activeFrameIndex_];
        for (int z = 0; z < floating_.sz; ++z) {
            for (int y = 0; y < floating_.sy; ++y) {
                for (int x = 0; x < floating_.sx; ++x) {
                    const uint8_t c = floating_.voxels[
                        static_cast<size_t>(x) +
                        static_cast<size_t>(y) * floating_.sx +
                        static_cast<size_t>(z) * floating_.sx * floating_.sy
                    ];
                    if (c != 0) {
                        const int wx = floating_.ox + x;
                        const int wy = floating_.oy + y;
                        const int wz = floating_.oz + z;
                        if (inBounds(wx, wy, wz)) {
                            frameData[voxelIndex(wx, wy, wz)] = c;
                        }
                    }
                }
            }
        }
    }
    floating_ = FloatingSelection{};
    markDirty();
}

void VoxelDocument::clearSelection() {
    if (floating_.active) {
        commitFloatingSelection();
    }
    if (selectionActive_) {
        selectionActive_ = false;
        ++revision_;
    }
}

void VoxelDocument::markDirty() {
    compositeDirty_ = true;
    ++revision_;
}

} // namespace voxnib
