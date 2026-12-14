#include <jni.h>

#include "vox_io.h"
#include "voxel_document.h"
#include "voxel_mesher.h"
#include "voxel_pathtracer.h"
#include "voxel_tools.h"

#include <mutex>
#include <string>
#include <vector>

namespace {

std::mutex g_mutex;
voxnib::VoxelDocument g_doc;
voxnib::VoxelMesh g_meshCache;

std::string jstrToStd(JNIEnv* env, jstring s) {
    if (!s) return "";
    const char* chars = env->GetStringUTFChars(s, nullptr);
    std::string out(chars ? chars : "");
    if (chars) env->ReleaseStringUTFChars(s, chars);
    return out;
}

} // namespace

extern "C" {

JNIEXPORT jintArray JNICALL
Java_com_voxnib_studio_engine_NativeVoxelEngine_nativeGetModelInfo(JNIEnv* env, jobject) {
    std::lock_guard<std::mutex> lock(g_mutex);
    jint vals[9] = {
        g_doc.sizeX(),
        g_doc.sizeY(),
        g_doc.sizeZ(),
        g_doc.layerCount(),
        g_doc.activeLayerIndex(),
        g_doc.frameCount(),
        g_doc.activeFrameIndex(),
        g_doc.canUndo() ? 1 : 0,
        g_doc.canRedo() ? 1 : 0
    };
    jintArray arr = env->NewIntArray(9);
    env->SetIntArrayRegion(arr, 0, 9, vals);
    return arr;
}

JNIEXPORT jlong JNICALL
Java_com_voxnib_studio_engine_NativeVoxelEngine_nativeGetRevision(JNIEnv*, jobject) {
    std::lock_guard<std::mutex> lock(g_mutex);
    return static_cast<jlong>(g_doc.revision());
}

JNIEXPORT jint JNICALL
Java_com_voxnib_studio_engine_NativeVoxelEngine_nativeCountNonEmpty(JNIEnv*, jobject) {
    std::lock_guard<std::mutex> lock(g_mutex);
    return g_doc.countNonEmptyVoxels();
}

JNIEXPORT void JNICALL
Java_com_voxnib_studio_engine_NativeVoxelEngine_nativeNewModel(JNIEnv*, jobject, jint sx, jint sy, jint sz) {
    std::lock_guard<std::mutex> lock(g_mutex);
    g_doc.reset(sx, sy, sz);
}

JNIEXPORT jboolean JNICALL
Java_com_voxnib_studio_engine_NativeVoxelEngine_nativeResizeModel(JNIEnv*, jobject, jint sx, jint sy, jint sz) {
    std::lock_guard<std::mutex> lock(g_mutex);
    return g_doc.resize(sx, sy, sz) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jint JNICALL
Java_com_voxnib_studio_engine_NativeVoxelEngine_nativeGetVoxel(JNIEnv*, jobject, jint x, jint y, jint z) {
    std::lock_guard<std::mutex> lock(g_mutex);
    return static_cast<jint>(g_doc.getCompositedVoxel(x, y, z));
}

JNIEXPORT jbyteArray JNICALL
Java_com_voxnib_studio_engine_NativeVoxelEngine_nativeGetCompositedVolume(JNIEnv* env, jobject) {
    std::lock_guard<std::mutex> lock(g_mutex);
    const auto& vol = g_doc.compositedVolume();
    jbyteArray arr = env->NewByteArray(static_cast<jsize>(vol.size()));
    env->SetByteArrayRegion(arr, 0, static_cast<jsize>(vol.size()), reinterpret_cast<const jbyte*>(vol.data()));
    return arr;
}

JNIEXPORT jint JNICALL
Java_com_voxnib_studio_engine_NativeVoxelEngine_nativeSetVoxel(
    JNIEnv*, jobject, jint x, jint y, jint z, jint colorIndex,
    jboolean mirrorX, jboolean mirrorY, jboolean mirrorZ
) {
    std::lock_guard<std::mutex> lock(g_mutex);
    return voxnib::VoxelTools::setVoxelSymmetric(
        g_doc, x, y, z, static_cast<uint8_t>(colorIndex & 0xFF),
        mirrorX == JNI_TRUE, mirrorY == JNI_TRUE, mirrorZ == JNI_TRUE
    );
}

JNIEXPORT jint JNICALL
Java_com_voxnib_studio_engine_NativeVoxelEngine_nativeSetVoxelsBatch(
    JNIEnv* env, jobject, jintArray flatCoordsAndColors,
    jboolean mirrorX, jboolean mirrorY, jboolean mirrorZ
) {
    std::lock_guard<std::mutex> lock(g_mutex);
    if (!flatCoordsAndColors) return 0;
    const jsize len = env->GetArrayLength(flatCoordsAndColors);
    const int n = len / 4;
    if (n <= 0) return 0;

    std::vector<jint> raw(static_cast<size_t>(len));
    env->GetIntArrayRegion(flatCoordsAndColors, 0, len, raw.data());

    std::vector<voxnib::VoxelEditItem> items;
    items.reserve(static_cast<size_t>(n));
    for (int i = 0; i < n; ++i) {
        items.push_back(voxnib::VoxelEditItem{
            raw[i * 4],
            raw[i * 4 + 1],
            raw[i * 4 + 2],
            static_cast<uint8_t>(raw[i * 4 + 3] & 0xFF)
        });
    }
    return voxnib::VoxelTools::setVoxelsBatch(
        g_doc, items,
        mirrorX == JNI_TRUE, mirrorY == JNI_TRUE, mirrorZ == JNI_TRUE
    );
}

JNIEXPORT jint JNICALL
Java_com_voxnib_studio_engine_NativeVoxelEngine_nativeFillBox(
    JNIEnv*, jobject, jint x0, jint y0, jint z0, jint x1, jint y1, jint z1,
    jint colorIndex, jboolean mx, jboolean my, jboolean mz
) {
    std::lock_guard<std::mutex> lock(g_mutex);
    return voxnib::VoxelTools::fillBox(
        g_doc, x0, y0, z0, x1, y1, z1,
        static_cast<uint8_t>(colorIndex & 0xFF),
        mx == JNI_TRUE, my == JNI_TRUE, mz == JNI_TRUE
    );
}

JNIEXPORT jint JNICALL
Java_com_voxnib_studio_engine_NativeVoxelEngine_nativeFillSphere(
    JNIEnv*, jobject, jfloat cx, jfloat cy, jfloat cz, jfloat radius,
    jint colorIndex, jboolean mx, jboolean my, jboolean mz
) {
    std::lock_guard<std::mutex> lock(g_mutex);
    return voxnib::VoxelTools::fillSphere(
        g_doc, cx, cy, cz, radius,
        static_cast<uint8_t>(colorIndex & 0xFF),
        mx == JNI_TRUE, my == JNI_TRUE, mz == JNI_TRUE
    );
}

JNIEXPORT jint JNICALL
Java_com_voxnib_studio_engine_NativeVoxelEngine_nativeFillCylinder(
    JNIEnv*, jobject, jfloat cx, jfloat cy, jfloat cz, jfloat radius, jint height, jint axis,
    jint colorIndex, jboolean mx, jboolean my, jboolean mz
) {
    std::lock_guard<std::mutex> lock(g_mutex);
    return voxnib::VoxelTools::fillCylinder(
        g_doc, cx, cy, cz, radius, height, axis,
        static_cast<uint8_t>(colorIndex & 0xFF),
        mx == JNI_TRUE, my == JNI_TRUE, mz == JNI_TRUE
    );
}

JNIEXPORT jint JNICALL
Java_com_voxnib_studio_engine_NativeVoxelEngine_nativeFloodFill3D(
    JNIEnv*, jobject, jint x, jint y, jint z, jint colorIndex
) {
    std::lock_guard<std::mutex> lock(g_mutex);
    return voxnib::VoxelTools::floodFill3D(g_doc, x, y, z, static_cast<uint8_t>(colorIndex & 0xFF));
}

JNIEXPORT jint JNICALL
Java_com_voxnib_studio_engine_NativeVoxelEngine_nativeExtrudeFace(
    JNIEnv*, jobject, jint x, jint y, jint z, jint nx, jint ny, jint nz, jint colorIndex
) {
    std::lock_guard<std::mutex> lock(g_mutex);
    return voxnib::VoxelTools::extrudeFace(g_doc, x, y, z, nx, ny, nz, static_cast<uint8_t>(colorIndex & 0xFF));
}

JNIEXPORT jint JNICALL
Java_com_voxnib_studio_engine_NativeVoxelEngine_nativeHollowModel(JNIEnv*, jobject) {
    std::lock_guard<std::mutex> lock(g_mutex);
    return voxnib::VoxelTools::hollowModel(g_doc);
}

JNIEXPORT jint JNICALL
Java_com_voxnib_studio_engine_NativeVoxelEngine_nativeMirrorModel(JNIEnv*, jobject, jint axis) {
    std::lock_guard<std::mutex> lock(g_mutex);
    return voxnib::VoxelTools::mirrorModel(g_doc, axis);
}

JNIEXPORT jint JNICALL
Java_com_voxnib_studio_engine_NativeVoxelEngine_nativeClearActiveLayer(JNIEnv*, jobject) {
    std::lock_guard<std::mutex> lock(g_mutex);
    return voxnib::VoxelTools::clearActiveLayer(g_doc);
}

JNIEXPORT jintArray JNICALL
Java_com_voxnib_studio_engine_NativeVoxelEngine_nativeRaycast(
    JNIEnv* env, jobject, jfloat ox, jfloat oy, jfloat oz, jfloat dx, jfloat dy, jfloat dz
) {
    std::lock_guard<std::mutex> lock(g_mutex);
    const auto hit = voxnib::VoxelTools::raycast(g_doc, ox, oy, oz, dx, dy, dz);
    jint out[12] = {
        hit.hit ? 1 : 0,
        hit.hitFloor ? 1 : 0,
        hit.vx, hit.vy, hit.vz,
        hit.ax, hit.ay, hit.az,
        hit.nx, hit.ny, hit.nz,
        static_cast<jint>(hit.colorIndex)
    };
    jintArray arr = env->NewIntArray(12);
    env->SetIntArrayRegion(arr, 0, 12, out);
    return arr;
}

JNIEXPORT jfloatArray JNICALL
Java_com_voxnib_studio_engine_NativeVoxelEngine_nativeGetGreedyMesh(JNIEnv* env, jobject) {
    std::lock_guard<std::mutex> lock(g_mutex);
    if (g_meshCache.builtRevision != g_doc.revision()) {
        g_meshCache = voxnib::VoxelMesher::buildGreedyMesh(g_doc);
    }
    const auto& verts = g_meshCache.vertices;
    jfloatArray arr = env->NewFloatArray(static_cast<jsize>(verts.size()));
    if (!verts.empty()) {
        env->SetFloatArrayRegion(arr, 0, static_cast<jsize>(verts.size()), verts.data());
    }
    return arr;
}

JNIEXPORT jintArray JNICALL
Java_com_voxnib_studio_engine_NativeVoxelEngine_nativeGetPalette(JNIEnv* env, jobject) {
    std::lock_guard<std::mutex> lock(g_mutex);
    const auto& pal = g_doc.palette();
    jintArray arr = env->NewIntArray(256);
    env->SetIntArrayRegion(arr, 0, 256, reinterpret_cast<const jint*>(pal.data()));
    return arr;
}

JNIEXPORT void JNICALL
Java_com_voxnib_studio_engine_NativeVoxelEngine_nativeSetPaletteColor(JNIEnv*, jobject, jint index, jint argb) {
    std::lock_guard<std::mutex> lock(g_mutex);
    g_doc.setPaletteColor(index, static_cast<uint32_t>(argb));
}

JNIEXPORT void JNICALL
Java_com_voxnib_studio_engine_NativeVoxelEngine_nativeSetPalette(JNIEnv* env, jobject, jintArray colors) {
    std::lock_guard<std::mutex> lock(g_mutex);
    if (!colors) return;
    const jsize len = env->GetArrayLength(colors);
    std::vector<jint> raw(static_cast<size_t>(len));
    env->GetIntArrayRegion(colors, 0, len, raw.data());
    std::vector<uint32_t> u(raw.begin(), raw.end());
    g_doc.setPalette(u);
}

JNIEXPORT void JNICALL
Java_com_voxnib_studio_engine_NativeVoxelEngine_nativeSetMaterial(
    JNIEnv*, jobject, jint index, jint type, jfloat emission, jfloat metallic, jfloat roughness
) {
    std::lock_guard<std::mutex> lock(g_mutex);
    g_doc.setMaterial(index, type, emission, metallic, roughness);
}

JNIEXPORT jfloatArray JNICALL
Java_com_voxnib_studio_engine_NativeVoxelEngine_nativeGetMaterials(JNIEnv* env, jobject) {
    std::lock_guard<std::mutex> lock(g_mutex);
    const auto& mats = g_doc.materials();
    std::vector<jfloat> raw(256 * 4);
    for (int i = 0; i < 256; ++i) {
        raw[i * 4] = static_cast<jfloat>(mats[i].type);
        raw[i * 4 + 1] = mats[i].emission;
        raw[i * 4 + 2] = mats[i].metallic;
        raw[i * 4 + 3] = mats[i].roughness;
    }
    jfloatArray arr = env->NewFloatArray(256 * 4);
    env->SetFloatArrayRegion(arr, 0, 256 * 4, raw.data());
    return arr;
}

JNIEXPORT void JNICALL
Java_com_voxnib_studio_engine_NativeVoxelEngine_nativeBeginTransaction(JNIEnv*, jobject) {
    std::lock_guard<std::mutex> lock(g_mutex);
    g_doc.beginTransaction();
}

JNIEXPORT void JNICALL
Java_com_voxnib_studio_engine_NativeVoxelEngine_nativeEndTransaction(JNIEnv*, jobject) {
    std::lock_guard<std::mutex> lock(g_mutex);
    g_doc.endTransaction();
}

JNIEXPORT jboolean JNICALL
Java_com_voxnib_studio_engine_NativeVoxelEngine_nativeUndo(JNIEnv*, jobject) {
    std::lock_guard<std::mutex> lock(g_mutex);
    return g_doc.undo() ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_voxnib_studio_engine_NativeVoxelEngine_nativeRedo(JNIEnv*, jobject) {
    std::lock_guard<std::mutex> lock(g_mutex);
    return g_doc.redo() ? JNI_TRUE : JNI_FALSE;
}

// Layers
JNIEXPORT jint JNICALL
Java_com_voxnib_studio_engine_NativeVoxelEngine_nativeAddLayer(JNIEnv* env, jobject, jstring name) {
    std::lock_guard<std::mutex> lock(g_mutex);
    return g_doc.addLayer(jstrToStd(env, name));
}

JNIEXPORT jboolean JNICALL
Java_com_voxnib_studio_engine_NativeVoxelEngine_nativeDeleteLayer(JNIEnv*, jobject, jint idx) {
    std::lock_guard<std::mutex> lock(g_mutex);
    return g_doc.deleteLayer(idx) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_voxnib_studio_engine_NativeVoxelEngine_nativeRenameLayer(JNIEnv* env, jobject, jint idx, jstring name) {
    std::lock_guard<std::mutex> lock(g_mutex);
    return g_doc.renameLayer(idx, jstrToStd(env, name)) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_voxnib_studio_engine_NativeVoxelEngine_nativeSetLayerVisible(JNIEnv*, jobject, jint idx, jboolean visible) {
    std::lock_guard<std::mutex> lock(g_mutex);
    return g_doc.setLayerVisible(idx, visible == JNI_TRUE) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_voxnib_studio_engine_NativeVoxelEngine_nativeSetLayerLocked(JNIEnv*, jobject, jint idx, jboolean locked) {
    std::lock_guard<std::mutex> lock(g_mutex);
    return g_doc.setLayerLocked(idx, locked == JNI_TRUE) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_voxnib_studio_engine_NativeVoxelEngine_nativeSetActiveLayer(JNIEnv*, jobject, jint idx) {
    std::lock_guard<std::mutex> lock(g_mutex);
    return g_doc.setActiveLayer(idx) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jobjectArray JNICALL
Java_com_voxnib_studio_engine_NativeVoxelEngine_nativeGetLayerNames(JNIEnv* env, jobject) {
    std::lock_guard<std::mutex> lock(g_mutex);
    const auto& layers = g_doc.layers();
    jclass strCls = env->FindClass("java/lang/String");
    jobjectArray arr = env->NewObjectArray(static_cast<jsize>(layers.size()), strCls, nullptr);
    for (size_t i = 0; i < layers.size(); ++i) {
        jstring s = env->NewStringUTF(layers[i].name.c_str());
        env->SetObjectArrayElement(arr, static_cast<jsize>(i), s);
        env->DeleteLocalRef(s);
    }
    return arr;
}

JNIEXPORT jintArray JNICALL
Java_com_voxnib_studio_engine_NativeVoxelEngine_nativeGetLayerFlags(JNIEnv* env, jobject) {
    std::lock_guard<std::mutex> lock(g_mutex);
    const auto& layers = g_doc.layers();
    // 3 ints per layer: id, visible, locked
    std::vector<jint> vals;
    vals.reserve(layers.size() * 3);
    for (const auto& l : layers) {
        vals.push_back(l.id);
        vals.push_back(l.visible ? 1 : 0);
        vals.push_back(l.locked ? 1 : 0);
    }
    jintArray arr = env->NewIntArray(static_cast<jsize>(vals.size()));
    if (!vals.empty()) {
        env->SetIntArrayRegion(arr, 0, static_cast<jsize>(vals.size()), vals.data());
    }
    return arr;
}

// Frames
JNIEXPORT jint JNICALL
Java_com_voxnib_studio_engine_NativeVoxelEngine_nativeAddFrame(JNIEnv*, jobject, jboolean dup, jint durationMs) {
    std::lock_guard<std::mutex> lock(g_mutex);
    return g_doc.addFrame(dup == JNI_TRUE, durationMs);
}

JNIEXPORT jboolean JNICALL
Java_com_voxnib_studio_engine_NativeVoxelEngine_nativeDeleteFrame(JNIEnv*, jobject, jint idx) {
    std::lock_guard<std::mutex> lock(g_mutex);
    return g_doc.deleteFrame(idx) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_voxnib_studio_engine_NativeVoxelEngine_nativeSetActiveFrame(JNIEnv*, jobject, jint idx) {
    std::lock_guard<std::mutex> lock(g_mutex);
    return g_doc.setActiveFrame(idx) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_voxnib_studio_engine_NativeVoxelEngine_nativeSetFrameDuration(JNIEnv*, jobject, jint idx, jint durationMs) {
    std::lock_guard<std::mutex> lock(g_mutex);
    return g_doc.setFrameDuration(idx, durationMs) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jintArray JNICALL
Java_com_voxnib_studio_engine_NativeVoxelEngine_nativeGetFrameDurations(JNIEnv* env, jobject) {
    std::lock_guard<std::mutex> lock(g_mutex);
    const auto& frames = g_doc.frames();
    std::vector<jint> durs;
    durs.reserve(frames.size());
    for (const auto& f : frames) durs.push_back(f.durationMs);
    jintArray arr = env->NewIntArray(static_cast<jsize>(durs.size()));
    if (!durs.empty()) {
        env->SetIntArrayRegion(arr, 0, static_cast<jsize>(durs.size()), durs.data());
    }
    return arr;
}

// .vox & .obj IO
JNIEXPORT jbyteArray JNICALL
Java_com_voxnib_studio_engine_NativeVoxelEngine_nativeWriteVox(JNIEnv* env, jobject) {
    std::lock_guard<std::mutex> lock(g_mutex);
    const auto bytes = voxnib::VoxIo::writeVox(g_doc);
    jbyteArray arr = env->NewByteArray(static_cast<jsize>(bytes.size()));
    if (!bytes.empty()) {
        env->SetByteArrayRegion(arr, 0, static_cast<jsize>(bytes.size()), reinterpret_cast<const jbyte*>(bytes.data()));
    }
    return arr;
}

JNIEXPORT jboolean JNICALL
Java_com_voxnib_studio_engine_NativeVoxelEngine_nativeReadVox(JNIEnv* env, jobject, jbyteArray data) {
    std::lock_guard<std::mutex> lock(g_mutex);
    if (!data) return JNI_FALSE;
    const jsize len = env->GetArrayLength(data);
    std::vector<uint8_t> buf(static_cast<size_t>(len));
    env->GetByteArrayRegion(data, 0, len, reinterpret_cast<jbyte*>(buf.data()));
    return voxnib::VoxIo::readVox(buf.data(), buf.size(), g_doc) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jobjectArray JNICALL
Java_com_voxnib_studio_engine_NativeVoxelEngine_nativeExportObj(JNIEnv* env, jobject, jstring mtlName) {
    std::lock_guard<std::mutex> lock(g_mutex);
    const auto res = voxnib::VoxIo::exportObj(g_doc, jstrToStd(env, mtlName));
    jclass strCls = env->FindClass("java/lang/String");
    jobjectArray arr = env->NewObjectArray(2, strCls, nullptr);
    jstring sObj = env->NewStringUTF(res.obj.c_str());
    jstring sMtl = env->NewStringUTF(res.mtl.c_str());
    env->SetObjectArrayElement(arr, 0, sObj);
    env->SetObjectArrayElement(arr, 1, sMtl);
    env->DeleteLocalRef(sObj);
    env->DeleteLocalRef(sMtl);
    return arr;
}

// Phase 3: 3D Selection, Transforms & Stamps
JNIEXPORT jintArray JNICALL
Java_com_voxnib_studio_engine_NativeVoxelEngine_nativeGetSelection(JNIEnv* env, jobject) {
    std::lock_guard<std::mutex> lock(g_mutex);
    jint vals[7] = {
        g_doc.selectionActive() ? 1 : 0,
        g_doc.selX0(), g_doc.selY0(), g_doc.selZ0(),
        g_doc.selX1(), g_doc.selY1(), g_doc.selZ1()
    };
    jintArray arr = env->NewIntArray(7);
    env->SetIntArrayRegion(arr, 0, 7, vals);
    return arr;
}

JNIEXPORT void JNICALL
Java_com_voxnib_studio_engine_NativeVoxelEngine_nativeSetSelection(
    JNIEnv*, jobject, jint x0, jint y0, jint z0, jint x1, jint y1, jint z1
) {
    std::lock_guard<std::mutex> lock(g_mutex);
    g_doc.setSelection(x0, y0, z0, x1, y1, z1);
}

JNIEXPORT void JNICALL
Java_com_voxnib_studio_engine_NativeVoxelEngine_nativeClearSelection(JNIEnv*, jobject) {
    std::lock_guard<std::mutex> lock(g_mutex);
    g_doc.clearSelection();
}

JNIEXPORT jint JNICALL
Java_com_voxnib_studio_engine_NativeVoxelEngine_nativeMoveSelection(JNIEnv*, jobject, jint dx, jint dy, jint dz) {
    std::lock_guard<std::mutex> lock(g_mutex);
    return voxnib::VoxelTools::moveSelection(g_doc, dx, dy, dz);
}

JNIEXPORT jint JNICALL
Java_com_voxnib_studio_engine_NativeVoxelEngine_nativeRotateSelectionY90(JNIEnv*, jobject) {
    std::lock_guard<std::mutex> lock(g_mutex);
    return voxnib::VoxelTools::rotateSelectionY90(g_doc);
}

JNIEXPORT jint JNICALL
Java_com_voxnib_studio_engine_NativeVoxelEngine_nativeFlipSelection(JNIEnv*, jobject, jint axis) {
    std::lock_guard<std::mutex> lock(g_mutex);
    return voxnib::VoxelTools::flipSelection(g_doc, axis);
}

JNIEXPORT jboolean JNICALL
Java_com_voxnib_studio_engine_NativeVoxelEngine_nativeCropToSelection(JNIEnv*, jobject) {
    std::lock_guard<std::mutex> lock(g_mutex);
    return voxnib::VoxelTools::cropToSelection(g_doc) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jbyteArray JNICALL
Java_com_voxnib_studio_engine_NativeVoxelEngine_nativeExtractBoxVoxels(
    JNIEnv* env, jobject, jint x0, jint y0, jint z0, jint x1, jint y1, jint z1
) {
    std::lock_guard<std::mutex> lock(g_mutex);
    const auto bytes = voxnib::VoxelTools::extractBoxVoxels(g_doc, x0, y0, z0, x1, y1, z1);
    jbyteArray arr = env->NewByteArray(static_cast<jsize>(bytes.size()));
    if (!bytes.empty()) {
        env->SetByteArrayRegion(arr, 0, static_cast<jsize>(bytes.size()), reinterpret_cast<const jbyte*>(bytes.data()));
    }
    return arr;
}

JNIEXPORT jint JNICALL
Java_com_voxnib_studio_engine_NativeVoxelEngine_nativePlaceStamp(
    JNIEnv* env, jobject, jint sx, jint sy, jint sz, jbyteArray voxels, jint ox, jint oy, jint oz
) {
    std::lock_guard<std::mutex> lock(g_mutex);
    if (!voxels) return 0;
    const jsize len = env->GetArrayLength(voxels);
    std::vector<uint8_t> buf(static_cast<size_t>(len));
    env->GetByteArrayRegion(voxels, 0, len, reinterpret_cast<jbyte*>(buf.data()));
    return voxnib::VoxelTools::placeStamp(g_doc, sx, sy, sz, buf, ox, oy, oz);
}

JNIEXPORT jintArray JNICALL
Java_com_voxnib_studio_engine_NativeVoxelEngine_nativeRenderPathTraced(
    JNIEnv* env, jobject,
    jint width, jint height, jint samples, jint bounces,
    jfloat camX, jfloat camY, jfloat camZ,
    jfloat targetX, jfloat targetY, jfloat targetZ,
    jint timeOfDay, jboolean transparentBg,
    jfloat exposure, jfloat bloomStrength
) {
    // Snapshot under lock, or lock briefly? Locking during render prevents mid-edit tearing
    std::lock_guard<std::mutex> lock(g_mutex);
    const auto pixels = voxnib::VoxelPathTracer::render(
        g_doc, width, height, samples, bounces,
        camX, camY, camZ, targetX, targetY, targetZ, timeOfDay,
        transparentBg == JNI_TRUE,
        static_cast<float>(exposure),
        static_cast<float>(bloomStrength)
    );
    jintArray arr = env->NewIntArray(static_cast<jsize>(pixels.size()));
    if (!pixels.empty()) {
        env->SetIntArrayRegion(arr, 0, static_cast<jsize>(pixels.size()), reinterpret_cast<const jint*>(pixels.data()));
    }
    return arr;
}

} // extern "C"
