package com.voxnib.studio.ai

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Persists [AiSettings]. The API key is encrypted with an Android Keystore AES-256-GCM key and
 * only the IV + ciphertext are written to a dedicated SharedPreferences file.
 * The key never leaves the Keystore, is never logged, and is never written into .vox files.
 */
object AiSettingsStore {
    private const val PREFS = "voxnib_ai_prefs"
    private const val SECURE_PREFS = "voxnib_ai_secure"
    private const val KEY_ENCRYPTED_API = "api_key_enc"
    private const val KEY_PRESET = "preset_id"
    private const val KEY_BASE_URL = "base_url"
    private const val KEY_MODEL = "model"
    private const val KEY_SYSTEM_ADDON = "system_addon"
    private const val KEY_MAX_STEPS = "max_steps"
    private const val KEY_TEMPERATURE = "temperature"
    private const val KEY_VISION = "vision_enabled"
    private const val KEY_COMPACT = "compact_tools"
    private const val KEY_SHOW_THINKING = "show_thinking"
    private const val KEY_VERBOSITY = "verbosity"
    private const val KEY_VOXEL_CRAFT_GUIDE = "voxel_craft_guide"
    private const val KEY_PRO_MODE = "pro_mode"
    private const val KEY_REASONING_EFFORT = "reasoning_effort"

    private const val KEYSTORE = "AndroidKeyStore"
    private const val KEY_ALIAS = "voxnib_ai_api_key"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val IV_LENGTH = 12
    private const val TAG_BITS = 128

    fun load(context: Context): AiSettings {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val defaults = AiSettings()
        return AiSettings(
            presetId = prefs.getString(KEY_PRESET, defaults.presetId) ?: defaults.presetId,
            baseUrl = prefs.getString(KEY_BASE_URL, defaults.baseUrl) ?: defaults.baseUrl,
            model = prefs.getString(KEY_MODEL, defaults.model) ?: defaults.model,
            apiKey = readApiKey(context),
            systemPromptAddon = prefs.getString(KEY_SYSTEM_ADDON, "") ?: "",
            maxToolSteps = prefs.getInt(KEY_MAX_STEPS, defaults.maxToolSteps),
            temperature = prefs.getFloat(KEY_TEMPERATURE, defaults.temperature.toFloat()).toDouble(),
            visionEnabled = prefs.getBoolean(KEY_VISION, defaults.visionEnabled),
            compactToolSet = prefs.getBoolean(KEY_COMPACT, defaults.compactToolSet),
            showThinking = prefs.getBoolean(KEY_SHOW_THINKING, defaults.showThinking),
            verbosity = AiVerbosity.fromId(prefs.getString(KEY_VERBOSITY, defaults.verbosity.id)),
            voxelCraftGuide = prefs.getBoolean(KEY_VOXEL_CRAFT_GUIDE, defaults.voxelCraftGuide),
            proMode = prefs.getBoolean(KEY_PRO_MODE, defaults.proMode),
            reasoningEffort = AiReasoningEffort.fromId(prefs.getString(KEY_REASONING_EFFORT, defaults.reasoningEffort.id))
        ).sanitized()
    }

    fun save(context: Context, settings: AiSettings) {
        val clean = settings.sanitized()
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_PRESET, clean.presetId)
            .putString(KEY_BASE_URL, clean.baseUrl)
            .putString(KEY_MODEL, clean.model)
            .putString(KEY_SYSTEM_ADDON, clean.systemPromptAddon)
            .putInt(KEY_MAX_STEPS, clean.maxToolSteps)
            .putFloat(KEY_TEMPERATURE, clean.temperature.toFloat())
            .putBoolean(KEY_VISION, clean.visionEnabled)
            .putBoolean(KEY_COMPACT, clean.compactToolSet)
            .putBoolean(KEY_SHOW_THINKING, clean.showThinking)
            .putString(KEY_VERBOSITY, clean.verbosity.id)
            .putBoolean(KEY_VOXEL_CRAFT_GUIDE, clean.voxelCraftGuide)
            .putBoolean(KEY_PRO_MODE, clean.proMode)
            .putString(KEY_REASONING_EFFORT, clean.reasoningEffort.id)
            .apply()
        writeApiKey(context, clean.apiKey)
    }

    private fun readApiKey(context: Context): String {
        val stored = context.getSharedPreferences(SECURE_PREFS, Context.MODE_PRIVATE)
            .getString(KEY_ENCRYPTED_API, null)
        if (stored.isNullOrBlank()) return ""
        return runCatching {
            val raw = Base64.decode(stored, Base64.NO_WRAP)
            if (raw.size <= IV_LENGTH) return ""
            val iv = raw.copyOfRange(0, IV_LENGTH)
            val ciphertext = raw.copyOfRange(IV_LENGTH, raw.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(TAG_BITS, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        }.getOrDefault("")
    }

    private fun writeApiKey(context: Context, apiKey: String) {
        val secure = context.getSharedPreferences(SECURE_PREFS, Context.MODE_PRIVATE)
        if (apiKey.isBlank()) {
            secure.edit().remove(KEY_ENCRYPTED_API).apply()
            return
        }
        runCatching {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
            val iv = cipher.iv
            val ciphertext = cipher.doFinal(apiKey.toByteArray(Charsets.UTF_8))
            val packed = Base64.encodeToString(iv + ciphertext, Base64.NO_WRAP)
            secure.edit().putString(KEY_ENCRYPTED_API, packed).apply()
        }
    }

    fun clearApiKey(context: Context) {
        context.getSharedPreferences(SECURE_PREFS, Context.MODE_PRIVATE)
            .edit().remove(KEY_ENCRYPTED_API).apply()
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }
}
