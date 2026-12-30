package com.example.core.asr

import com.example.core.data.RuleCategory
import com.example.core.data.SnippetRuleEntity
import java.util.Locale

data class PostProcessOptions(
    val autoCapitalize: Boolean = true,
    val removeFillerWords: Boolean = true,
    val spokenPunctuation: Boolean = true,
    val autoSpaceBetweenDictations: Boolean = true
)

sealed interface ProcessedOutput {
    data class Text(val value: String, val appliedRuleCount: Int = 0) : ProcessedOutput
    data object DeleteLastWord : ProcessedOutput
    data object ClearField : ProcessedOutput
}

/**
 * Zero-latency deterministic post-processor that runs completely offline on every partial and final
 * utterance. Handles spoken punctuation, editing commands, filler cleanup, and user dictionary rules.
 */
object TextPostProcessor {

    private val fillerRegex = Regex(
        pattern = """\b(um+|uh+|er+|ah+)\b[\s,]*""",
        option = RegexOption.IGNORE_CASE
    )

    private val punctuationReplacements: List<Pair<Regex, String>> = listOf(
        Regex("""\bnew paragraph\b""", RegexOption.IGNORE_CASE) to "\n\n",
        Regex("""\bnew line\b""", RegexOption.IGNORE_CASE) to "\n",
        Regex("""\bquestion mark\b""", RegexOption.IGNORE_CASE) to "?",
        Regex("""\bexclamation (mark|point)\b""", RegexOption.IGNORE_CASE) to "!",
        Regex("""\bsemicolon\b""", RegexOption.IGNORE_CASE) to ";",
        Regex("""\bsemi colon\b""", RegexOption.IGNORE_CASE) to ";",
        Regex("""\bcolon\b""", RegexOption.IGNORE_CASE) to ":",
        Regex("""\bcomma\b""", RegexOption.IGNORE_CASE) to ",",
        Regex("""\bperiod\b""", RegexOption.IGNORE_CASE) to ".",
        Regex("""\bfull stop\b""", RegexOption.IGNORE_CASE) to ".",
        Regex("""\bellipsis\b""", RegexOption.IGNORE_CASE) to "...",
        Regex("""\bopen parenthesis\b""", RegexOption.IGNORE_CASE) to "(",
        Regex("""\bclose parenthesis\b""", RegexOption.IGNORE_CASE) to ")",
        Regex("""\bopen quote\b""", RegexOption.IGNORE_CASE) to "\"",
        Regex("""\bclose quote\b""", RegexOption.IGNORE_CASE) to "\""
    )

    private val spaceBeforePunctuationRegex = Regex("""\s+([,.;:!?])""")
    private val spaceAfterOpenParenRegex = Regex("""\(\s+""")
    private val spaceBeforeCloseParenRegex = Regex("""\s+\)""")
    private val multipleSpacesRegex = Regex("""[ \t]{2,}""")
    private val sentenceCapRegex = Regex("""([.!?]\s+|\n)([a-z])""")

    fun process(
        rawText: String,
        options: PostProcessOptions,
        rules: List<SnippetRuleEntity>,
        isFinal: Boolean
    ): ProcessedOutput {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) return ProcessedOutput.Text("")

        // Voice editing commands (recognized cleanly on final utterances)
        if (isFinal) {
            val normalizedCmd = trimmed.lowercase(Locale.ROOT).trimEnd('.', '!', '?')
            when (normalizedCmd) {
                "delete last word", "scratch that", "undo last word" -> {
                    return ProcessedOutput.DeleteLastWord
                }
                "clear field", "clear all", "delete everything" -> {
                    return ProcessedOutput.ClearField
                }
            }
        }

        var output = trimmed
        var appliedCount = 0

        // 1. Apply enabled user COMMAND & SNIPPET rules (longest trigger first for precision)
        val activeRules = rules
            .filter { it.isEnabled && it.spokenTrigger.isNotBlank() }
            .sortedByDescending { it.spokenTrigger.length }

        for (rule in activeRules) {
            if (rule.category == RuleCategory.COMMAND || rule.category == RuleCategory.SNIPPET) {
                val pattern = Regex("""\b${Regex.escape(rule.spokenTrigger.trim())}\b""", RegexOption.IGNORE_CASE)
                if (pattern.containsMatchIn(output)) {
                    output = pattern.replace(output, Regex.escapeReplacement(rule.replacement))
                    appliedCount++
                }
            }
        }

        // 2. Remove filler words when enabled
        if (options.removeFillerWords) {
            output = fillerRegex.replace(output, "")
        }

        // 3. Spoken punctuation replacement
        if (options.spokenPunctuation) {
            for ((regex, symbol) in punctuationReplacements) {
                output = regex.replace(output, symbol)
            }
        }

        // 4. Apply custom vocabulary casing / spelling fixes
        for (rule in activeRules) {
            if (rule.category == RuleCategory.VOCABULARY) {
                val pattern = Regex("""\b${Regex.escape(rule.spokenTrigger.trim())}\b""", RegexOption.IGNORE_CASE)
                if (pattern.containsMatchIn(output)) {
                    output = pattern.replace(output, Regex.escapeReplacement(rule.replacement))
                    appliedCount++
                }
            }
        }

        // 5. Tidy spacing around punctuation and newlines
        output = spaceBeforePunctuationRegex.replace(output, "$1")
        output = spaceAfterOpenParenRegex.replace(output, "(")
        output = spaceBeforeCloseParenRegex.replace(output, ")")
        output = output.replace(Regex(""" *\n *"""), "\n")
        output = multipleSpacesRegex.replace(output, " ").trim()

        // 6. Auto-capitalize start and after sentence boundaries
        if (options.autoCapitalize && output.isNotEmpty()) {
            output = output.replaceFirstChar { ch ->
                if (ch.isLowerCase()) ch.titlecase(Locale.getDefault()) else ch.toString()
            }
            output = sentenceCapRegex.replace(output) { match ->
                match.groupValues[1] + match.groupValues[2].uppercase(Locale.getDefault())
            }
            // Standalone pronoun "i" -> "I"
            output = Regex("""\bi\b""").replace(output, "I")
        }

        return ProcessedOutput.Text(value = output, appliedRuleCount = appliedCount)
    }

    fun countWords(text: String): Int {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return 0
        return trimmed.split(Regex("""\s+""")).count { it.isNotBlank() }
    }

    fun shouldPrependSpace(charBeforeCursor: Char?): Boolean {
        if (charBeforeCursor == null) return false
        return !charBeforeCursor.isWhitespace() && charBeforeCursor != '(' && charBeforeCursor != '"'
    }
}
