package com.example

import android.app.Application
import com.example.core.data.UserPreferencesRepository
import com.example.core.data.WhisperKeyDatabase
import com.example.core.data.WhisperKeyRepository

class AppContainer(application: Application) {
    private val database: WhisperKeyDatabase by lazy {
        WhisperKeyDatabase.getInstance(application)
    }

    val preferencesRepository: UserPreferencesRepository by lazy {
        UserPreferencesRepository(application)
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
