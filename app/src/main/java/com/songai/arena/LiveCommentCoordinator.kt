package com.songai.arena

/**
 * Normalized event received from a LIVE transport adapter.
 *
 * The transport is intentionally kept outside the arena logic: a future
 * Android-native or embedded-runtime adapter can forward every public chat
 * event here without changing the question screen or winner presentation.
 */
data class LiveCommentEvent(
    val username: String,
    val text: String,
    val receivedAtEpochMillis: Long = System.currentTimeMillis()
)

enum class LiveConnectionState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    RECONNECTING,
    FAILED
}

data class LiveWinner(
    val username: String,
    val answer: String,
    val comment: String,
    val receivedAtEpochMillis: Long
)

/**
 * Thread-safe bridge between LIVE comment events and the first-winner judge.
 *
 * Exactly one winner can be emitted for each active question. Calling
 * startQuestion resets the judge for the next round. Events received while
 * no question is active or after a winner has been selected are ignored.
 */
class LiveCommentCoordinator(
    private val onWinner: (LiveWinner) -> Unit
) {
    private val lock = Any()
    private var judge: CorrectAnswerJudge? = null
    private var expectedAnswer: String = ""
    private var active = false
    private var connectionState: LiveConnectionState = LiveConnectionState.DISCONNECTED

    fun setConnectionState(state: LiveConnectionState) {
        synchronized(lock) { connectionState = state }
    }

    fun connectionState(): LiveConnectionState =
        synchronized(lock) { connectionState }

    fun startQuestion(answer: String) {
        synchronized(lock) {
            expectedAnswer = answer
            judge = CorrectAnswerJudge(answer)
            active = answer.isNotBlank()
        }
    }

    fun stopQuestion() {
        synchronized(lock) {
            active = false
            judge = null
        }
    }

    /** Returns true only when this event selected the round's first winner. */
    fun onComment(event: LiveCommentEvent): Boolean {
        val winner = synchronized(lock) {
            if (!active) return false
            val selected = judge?.acceptComment(event.username, event.text) ?: return false
            active = false
            LiveWinner(
                username = selected,
                answer = expectedAnswer,
                comment = event.text,
                receivedAtEpochMillis = event.receivedAtEpochMillis
            )
        }
        onWinner(winner)
        return true
    }
}
