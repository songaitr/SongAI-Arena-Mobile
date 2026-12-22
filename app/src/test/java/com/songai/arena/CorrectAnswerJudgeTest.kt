package com.songai.arena

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CorrectAnswerJudgeTest {
    @Test fun acceptsTurkishCaseAndPunctuation() {
        val judge = CorrectAnswerJudge("Şanlıurfa")
        assertEquals("viewer_1", judge.acceptComment("@viewer_1", " ŞANLIURFA! "))
    }

    @Test fun ignoresRepeatedWhitespaceAndPunctuation() {
        val judge = CorrectAnswerJudge("Ankara")
        assertEquals("viewer", judge.acceptComment("viewer", "...ANKARA!!!"))
    }

    @Test fun doesNotAcceptSubstringOrExtraWords() {
        val judge = CorrectAnswerJudge("Ankara")
        assertNull(judge.acceptComment("viewer", "Cevap Ankara"))
        assertNull(judge.acceptComment("viewer", "Ankar"))
    }

    @Test fun firstCorrectCommentWinsOnlyOnce() {
        val judge = CorrectAnswerJudge("42")
        assertEquals("first", judge.acceptComment("first", "42"))
        assertNull(judge.acceptComment("second", "42"))
        assertEquals("first", judge.winner())
    }

    @Test fun resetAllowsNextQuestionWinner() {
        val judge = CorrectAnswerJudge("İstanbul")
        assertEquals("first", judge.acceptComment("first", "istanbul"))
        judge.reset()
        assertEquals("second", judge.acceptComment("second", "İSTANBUL"))
    }

    @Test fun blankUsernameCannotWin() {
        val judge = CorrectAnswerJudge("Evet")
        assertNull(judge.acceptComment("  ", "Evet"))
        assertNull(judge.winner())
    }
}
