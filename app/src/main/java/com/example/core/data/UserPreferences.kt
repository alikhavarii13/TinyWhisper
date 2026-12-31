package com.example.core.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.whisperKeyDataStore by preferencesDataStore(name = "whisperkey_prefs")

enum class ThemeMode(val label: String) {
    DARK("Dark"),
    LIGHT("Light"),
    SYSTEM("System");

    companion object {
        fun fromName(value: String?): ThemeMode =
            entries.firstOrNull { it.name == value } ?: DARK
    }
}

data class UserPreferences(
    val autoCapitalize: Boolean = true,
    val removeFillerWords: Boolean = true,
    val spokenPunctuation: Boolean = true,
    val saveTranscriptHistory: Boolean = true,
    val hapticFeedback: Boolean = true,
    val autoSpaceBetweenDictations: Boolean = true,
    val holdToTalkMode: Boolean = false,
    val selectedLanguageTag: String = "en-US",
    val preferredProfileId: String = "LOW_LATENCY",
    val engineBackendId: String = "AUTO",
    val selectedTinyAsrModel: String = "",
    val themeMode: ThemeMode = ThemeMode.DARK
)

class UserPreferencesRepository(private val context: Context) {

    private object Keys {
        val AUTO_CAPITALIZE = booleanPreferencesKey("auto_capitalize")
        val REMOVE_FILLERS = booleanPreferencesKey("remove_fillers")
        val SPOKEN_PUNCTUATION = booleanPreferencesKey("spoken_punctuation")
        val SAVE_HISTORY = booleanPreferencesKey("save_history")
        val HAPTIC_FEEDBACK = booleanPreferencesKey("haptic_feedback")
        val AUTO_SPACE = booleanPreferencesKey("auto_space")
        val HOLD_TO_TALK = booleanPreferencesKey("hold_to_talk")
        val LANGUAGE_TAG = stringPreferencesKey("language_tag")
        val PROFILE_ID = stringPreferencesKey("profile_id")
        val ENGINE_BACKEND = stringPreferencesKey("engine_backend")
        val TINY_ASR_MODEL = stringPreferencesKey("tiny_asr_model")
        val THEME_MODE = stringPreferencesKey("theme_mode")
    }

    val preferencesFlow: Flow<UserPreferences> = context.whisperKeyDataStore.data.map { prefs ->
        UserPreferences(
            autoCapitalize = prefs[Keys.AUTO_CAPITALIZE] ?: true,
            removeFillerWords = prefs[Keys.REMOVE_FILLERS] ?: true,
            spokenPunctuation = prefs[Keys.SPOKEN_PUNCTUATION] ?: true,
            saveTranscriptHistory = prefs[Keys.SAVE_HISTORY] ?: true,
            hapticFeedback = prefs[Keys.HAPTIC_FEEDBACK] ?: true,
            autoSpaceBetweenDictations = prefs[Keys.AUTO_SPACE] ?: true,
            holdToTalkMode = prefs[Keys.HOLD_TO_TALK] ?: false,
            selectedLanguageTag = prefs[Keys.LANGUAGE_TAG] ?: "en-US",
            preferredProfileId = prefs[Keys.PROFILE_ID] ?: "LOW_LATENCY",
            engineBackendId = prefs[Keys.ENGINE_BACKEND] ?: "AUTO",
            selectedTinyAsrModel = prefs[Keys.TINY_ASR_MODEL] ?: "",
            themeMode = ThemeMode.fromName(prefs[Keys.THEME_MODE])
        )
    }

    suspend fun setAutoCapitalize(enabled: Boolean) {
        context.whisperKeyDataStore.edit { it[Keys.AUTO_CAPITALIZE] = enabled }
    }

    suspend fun setRemoveFillerWords(enabled: Boolean) {
        context.whisperKeyDataStore.edit { it[Keys.REMOVE_FILLERS] = enabled }
    }

    suspend fun setSpokenPunctuation(enabled: Boolean) {
        context.whisperKeyDataStore.edit { it[Keys.SPOKEN_PUNCTUATION] = enabled }
    }

    suspend fun setSaveTranscriptHistory(enabled: Boolean) {
        context.whisperKeyDataStore.edit { it[Keys.SAVE_HISTORY] = enabled }
    }

    suspend fun setHapticFeedback(enabled: Boolean) {
        context.whisperKeyDataStore.edit { it[Keys.HAPTIC_FEEDBACK] = enabled }
    }

    suspend fun setAutoSpace(enabled: Boolean) {
        context.whisperKeyDataStore.edit { it[Keys.AUTO_SPACE] = enabled }
    }

    suspend fun setHoldToTalkMode(enabled: Boolean) {
        context.whisperKeyDataStore.edit { it[Keys.HOLD_TO_TALK] = enabled }
    }

    suspend fun setLanguageTag(tag: String) {
        context.whisperKeyDataStore.edit { it[Keys.LANGUAGE_TAG] = tag }
    }

    suspend fun setProfileId(profileId: String) {
        context.whisperKeyDataStore.edit { it[Keys.PROFILE_ID] = profileId }
    }

    suspend fun setEngineBackendId(backendId: String) {
        context.whisperKeyDataStore.edit { it[Keys.ENGINE_BACKEND] = backendId }
    }

    suspend fun setSelectedTinyAsrModel(fileName: String) {
        context.whisperKeyDataStore.edit { it[Keys.TINY_ASR_MODEL] = fileName }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.whisperKeyDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }
}
