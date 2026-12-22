package com.songai.arena

import java.text.Normalizer
import java.util.Locale

/**
 * Compares a complete LIVE comment with the current answer and accepts only
 * the first correct username. It deliberately avoids substring matching so
 * comments such as "I think the answer is Ankara" cannot win accidentally.
 */
class CorrectAnswerJudge(answer: String) {
    private val normalizedAnswer = normalizeAnswer(answer)
    @Volatile private var winningUsername: String? = null

    /** Returns the winning username exactly once, or null for all other comments. */
    @Synchronized
    fun acceptComment(username: String, comment: String): String? {
        if (winningUsername != null) return null
        val safeUsername = username.trim().removePrefix("@")
        if (safeUsername.isBlank() || normalizedAnswer.isBlank()) return null
        if (normalizeAnswer(comment) != normalizedAnswer) return null
        winningUsername = safeUsername
        return safeUsername
    }

    @Synchronized
    fun winner(): String? = winningUsername

    @Synchronized
    fun reset() {
        winningUsername = null
    }

    companion object {
        /** Turkish-aware, punctuation-insensitive normalization. */
        fun normalizeAnswer(value: String): String {
            val compatible = Normalizer.normalize(value, Normalizer.Form.NFKC)
            val lowered = compatible.lowercase(Locale.forLanguageTag("tr-TR"))
            val words = buildString(lowered.length) {
                lowered.forEach { char ->
                    if (char.isLetterOrDigit()) append(char) else append(' ')
                }
            }
            return words.trim().replace(Regex("\\s+"), " ")
        }
    }
}
