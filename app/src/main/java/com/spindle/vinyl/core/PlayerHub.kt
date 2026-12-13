package com.spindle.vinyl.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 *  The single source of truth for "what is playing", process-wide.
 *  The media layer publishes into it and installs [commands]; everything else observes [state]
 *  and sends commands through [commands].
 */
object PlayerHub {
    private val _state = MutableStateFlow(PlayerState())
    val state: StateFlow<PlayerState> = _state.asStateFlow()

    /** Only the media layer calls this. */
    fun publish(state: PlayerState) {
        _state.value = state
    }

    /** Only the media layer calls this. */
    fun update(transform: (PlayerState) -> PlayerState) {
        while (true) {
            val prev = _state.value
            if (_state.compareAndSet(prev, transform(prev))) return
        }
    }

    /**
     *  Replaced by the media layer once the listener connects. Before that (or without access)
     *  it falls back to system media key events, which still reach the most recent player.
     */
    @Volatile
    var commands: PlayerCommands = PlayerCommands.NoOp
}

interface PlayerCommands {
    fun play()
    fun pause()
    fun playPause()
    fun next()
    fun previous()
    fun seekTo(positionMs: Long)
    fun customAction(actionId: String)
    /** Play this item of the shown player's queue ([PlayQueue.items]) */
    fun skipToQueueItem(id: Long)
    /** Show and control this session instead of the automatic choice */
    fun selectSession(sessionId: String)
    /** Bring the current player's own UI to the front; false if it could not be launched */
    fun openSourceApp(): Boolean

    object NoOp : PlayerCommands {
        override fun play() {}
        override fun pause() {}
        override fun playPause() {}
        override fun next() {}
        override fun previous() {}
        override fun seekTo(positionMs: Long) {}
        override fun customAction(actionId: String) {}
        override fun skipToQueueItem(id: Long) {}
        override fun selectSession(sessionId: String) {}
        override fun openSourceApp() = false
    }
}
