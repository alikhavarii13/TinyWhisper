package com.example.core.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters

class RuleCategoryConverters {
    @TypeConverter
    fun fromCategory(value: RuleCategory): String = value.name

    @TypeConverter
    fun toCategory(value: String): RuleCategory =
        runCatching { RuleCategory.valueOf(value) }.getOrDefault(RuleCategory.SNIPPET)
}

@Database(
    entities = [TranscriptEntity::class, SnippetRuleEntity::class],
    version = 1,
    exportSchema = false
)
@TypeConverters(RuleCategoryConverters::class)
abstract class WhisperKeyDatabase : RoomDatabase() {
    abstract fun transcriptDao(): TranscriptDao
    abstract fun snippetRuleDao(): SnippetRuleDao

    companion object {
        @Volatile
        private var INSTANCE: WhisperKeyDatabase? = null

        fun getInstance(context: Context): WhisperKeyDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    WhisperKeyDatabase::class.java,
                    "whisperkey_offline.db"
                )
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
