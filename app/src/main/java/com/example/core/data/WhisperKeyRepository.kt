package com.example.core.data

import kotlinx.coroutines.flow.Flow

class WhisperKeyRepository(
    private val transcriptDao: TranscriptDao,
    private val snippetRuleDao: SnippetRuleDao,
    val preferencesRepository: UserPreferencesRepository
) {
    val transcripts: Flow<List<TranscriptEntity>> = transcriptDao.observeAll()
    val rules: Flow<List<SnippetRuleEntity>> = snippetRuleDao.observeAll()
    val enabledRules: Flow<List<SnippetRuleEntity>> = snippetRuleDao.observeEnabled()
    val preferences: Flow<UserPreferences> = preferencesRepository.preferencesFlow

    suspend fun saveTranscript(entry: TranscriptEntity): Long = transcriptDao.insert(entry)

    suspend fun deleteTranscript(id: Long) = transcriptDao.deleteById(id)

    suspend fun clearAllTranscripts() = transcriptDao.clearAll()

    suspend fun addRule(
        spokenTrigger: String,
        replacement: String,
        category: RuleCategory
    ): Long {
        return snippetRuleDao.insert(
            SnippetRuleEntity(
                spokenTrigger = spokenTrigger.trim(),
                replacement = replacement,
                category = category,
                isEnabled = true
            )
        )
    }

    suspend fun updateRule(rule: SnippetRuleEntity) = snippetRuleDao.update(rule)

    suspend fun toggleRule(rule: SnippetRuleEntity) =
        snippetRuleDao.update(rule.copy(isEnabled = !rule.isEnabled))

    suspend fun deleteRule(id: Long) = snippetRuleDao.deleteById(id)

    suspend fun recordRuleUse(id: Long) = snippetRuleDao.incrementUseCount(id)
}
