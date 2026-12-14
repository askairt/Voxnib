#pragma once

#include <array>
#include <cstdint>
#include <string>
#include <vector>

namespace voxnib {

constexpr int MAX_VOXEL_DIM = 128;
constexpr int DEFAULT_VOXEL_DIM = 32;
constexpr int MAX_UNDO_STATES = 64;

struct VoxelLayer {
    int id = 1;
    std::string name = "Layer 1";
    bool visible = true;
    bool locked = false;
    // frames[frameIdx] has size = sizeX * sizeY * sizeZ
    // index = x + y * sizeX + z * sizeX * sizeY
    std::vector<std::vector<uint8_t>> frames;
};

struct VoxelFrame {
    int id = 1;
    int durationMs = 150;
};

// Material type: 0 = MATTE, 1 = METAL, 2 = EMISSIVE
struct VoxelMaterial {
    uint8_t type = 0;
    float emission = 0.0f;
    float metallic = 0.0f;
    float roughness = 0.85f;
};

struct FloatingSelection {
    bool active = false;
    int ox = 0, oy = 0, oz = 0;
    int sx = 0, sy = 0, sz = 0;
    std::vector<uint8_t> voxels;
};

struct DocumentSnapshot {
    int sizeX = DEFAULT_VOXEL_DIM;
    int sizeY = DEFAULT_VOXEL_DIM;
    int sizeZ = DEFAULT_VOXEL_DIM;
    int activeLayerIndex = 0;
    int activeFrameIndex = 0;
    std::vector<VoxelLayer> layers;
    std::vector<VoxelFrame> frames;
    std::array<uint32_t, 256> palette{};
    std::array<VoxelMaterial, 256> materials{};
    bool selectionActive = false;
    int selX0 = 0, selY0 = 0, selZ0 = 0;
    int selX1 = 0, selY1 = 0, selZ1 = 0;
    FloatingSelection floating;
};

class VoxelDocument {
public:
    VoxelDocument();

    void reset(int sx = DEFAULT_VOXEL_DIM, int sy = DEFAULT_VOXEL_DIM, int sz = DEFAULT_VOXEL_DIM);
    bool resize(int newX, int newY, int newZ);

    int sizeX() const { return sizeX_; }
    int sizeY() const { return sizeY_; }
    int sizeZ() const { return sizeZ_; }
    size_t volumeSize() const {
        return static_cast<size_t>(sizeX_) * static_cast<size_t>(sizeY_) * static_cast<size_t>(sizeZ_);
    }

    bool inBounds(int x, int y, int z) const {
        return x >= 0 && x < sizeX_ && y >= 0 && y < sizeY_ && z >= 0 && z < sizeZ_;
    }

    size_t voxelIndex(int x, int y, int z) const {
        return static_cast<size_t>(x) +
               static_cast<size_t>(y) * static_cast<size_t>(sizeX_) +
               static_cast<size_t>(z) * static_cast<size_t>(sizeX_) * static_cast<size_t>(sizeY_);
    }

    // Active layer/frame accessors
    int layerCount() const { return static_cast<int>(layers_.size()); }
    int frameCount() const { return static_cast<int>(frames_.size()); }
    int activeLayerIndex() const { return activeLayerIndex_; }
    int activeFrameIndex() const { return activeFrameIndex_; }

    const std::vector<VoxelLayer>& layers() const { return layers_; }
    std::vector<VoxelLayer>& layersMut() { return layers_; }
    const std::vector<VoxelFrame>& frames() const { return frames_; }
    std::vector<VoxelFrame>& framesMut() { return frames_; }

    bool setActiveLayer(int idx);
    bool setActiveFrame(int idx);

    int addLayer(const std::string& name);
    bool deleteLayer(int idx);
    bool renameLayer(int idx, const std::string& name);
    bool setLayerVisible(int idx, bool visible);
    bool setLayerLocked(int idx, bool locked);

    int addFrame(bool duplicateActive, int durationMs = 150);
    bool deleteFrame(int idx);
    bool setFrameDuration(int idx, int durationMs);

    // Voxel read/write on active layer & active frame
    uint8_t getVoxelActive(int x, int y, int z) const;
    bool setVoxelActive(int x, int y, int z, uint8_t colorIndex);

    // Composited visible voxels at active frame
    const std::vector<uint8_t>& compositedVolume() const;
    uint8_t getCompositedVoxel(int x, int y, int z) const;
    int countNonEmptyVoxels() const;

    // Palette (ARGB 0xAARRGGBB; index 0 is always 0)
    const std::array<uint32_t, 256>& palette() const { return palette_; }
    uint32_t getPaletteColor(int index) const;
    void setPaletteColor(int index, uint32_t argb);
    void setPalette(const std::vector<uint32_t>& colors);
    void loadDefaultPalette();

    // Materials per palette entry
    const std::array<VoxelMaterial, 256>& materials() const { return materials_; }
    void setMaterial(int index, int type, float emission, float metallic, float roughness);
    void resetMaterials();

    // Transactions & Undo/Redo
    void beginTransaction();
    void endTransaction();
    void pushUndoSnapshot();
    bool canUndo() const { return !undoStack_.empty(); }
    bool canRedo() const { return !redoStack_.empty(); }
    bool undo();
    bool redo();

    uint64_t revision() const { return revision_; }
    void markDirty();

    // 3D Selection Box
    bool selectionActive() const { return selectionActive_; }
    int selX0() const { return selX0_; }
    int selY0() const { return selY0_; }
    int selZ0() const { return selZ0_; }
    int selX1() const { return selX1_; }
    int selY1() const { return selY1_; }
    int selZ1() const { return selZ1_; }
    void setSelection(int x0, int y0, int z0, int x1, int y1, int z1);
    void clearSelection();

    // Non-destructive floating selection buffer
    bool hasFloatingSelection() const { return floating_.active; }
    FloatingSelection& floatingMut() { return floating_; }
    const FloatingSelection& floating() const { return floating_; }
    void liftSelectionToFloating();
    void commitFloatingSelection();

private:
    int sizeX_ = DEFAULT_VOXEL_DIM;
    int sizeY_ = DEFAULT_VOXEL_DIM;
    int sizeZ_ = DEFAULT_VOXEL_DIM;
    int activeLayerIndex_ = 0;
    int activeFrameIndex_ = 0;
    int nextLayerId_ = 2;
    int nextFrameId_ = 2;

    std::vector<VoxelLayer> layers_;
    std::vector<VoxelFrame> frames_;
    std::array<uint32_t, 256> palette_{};
    std::array<VoxelMaterial, 256> materials_{};

    mutable std::vector<uint8_t> compositeCache_;
    mutable bool compositeDirty_ = true;

    int txDepth_ = 0;
    bool txCaptured_ = false;
    std::vector<DocumentSnapshot> undoStack_;
    std::vector<DocumentSnapshot> redoStack_;
    uint64_t revision_ = 1;

    bool selectionActive_ = false;
    int selX0_ = 0, selY0_ = 0, selZ0_ = 0;
    int selX1_ = 0, selY1_ = 0, selZ1_ = 0;
    FloatingSelection floating_;

    DocumentSnapshot captureSnapshot() const;
    void restoreSnapshot(const DocumentSnapshot& snap);
    void recordUndoBeforeEdit();
};

} // namespace voxnib
