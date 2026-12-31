package com.example

import android.app.Application
import com.example.core.asr.tinyasr.TinyAsrEngine
import com.example.core.asr.tinyasr.TinyAsrModelManager
import com.example.core.data.UserPreferencesRepository
import com.example.core.data.WhisperKeyDatabase
import com.example.core.data.WhisperKeyRepository

class AppContainer(private val application: Application) {
    private val database: WhisperKeyDatabase by lazy {
        WhisperKeyDatabase.getInstance(application)
    }

    val preferencesRepository: UserPreferencesRepository by lazy {
        UserPreferencesRepository(application)
    }

    val tinyAsrModelManager: TinyAsrModelManager by lazy {
        TinyAsrModelManager(application)
    }

    // Shared singleton across MainActivity and WhisperInputMethodService so the quantized INT4
    // TinyASR model stays warm in RAM once across the whole phone.
    val sharedTinyAsrEngine: TinyAsrEngine by lazy {
        TinyAsrEngine(application, tinyAsrModelManager)
    }

    val repository: WhisperKeyRepository by lazy {
        WhisperKeyRepository(
            transcriptDao = database.transcriptDao(),
            snippetRuleDao = database.snippetRuleDao(),
            preferencesRepository = preferencesRepository
        )
    }
}

class WhisperKeyApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
