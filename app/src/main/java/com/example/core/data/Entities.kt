package com.example.core.data

import androidx.room.Entity
import androidx.room.PrimaryKey

enum class RuleCategory(val label: String) {
    VOCABULARY("Vocabulary"),
    SNIPPET("Snippet"),
    COMMAND("Command")
}

@Entity(tableName = "transcripts")
data class TranscriptEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val rawText: String,
    val processedText: String,
    val durationMs: Long,
    val firstTokenMs: Long?,
    val engineMode: String,
    val languageTag: String,
    val wordCount: Int,
    val source: String = "PLAYGROUND", // "IME" or "PLAYGROUND"
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "snippet_rules")
data class SnippetRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val spokenTrigger: String,
    val replacement: String,
    val category: RuleCategory = RuleCategory.SNIPPET,
    val isEnabled: Boolean = true,
    val useCount: Int = 0,
    val createdAt: Long = System.currentTimeMillis()
)
