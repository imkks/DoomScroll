package com.evertrail.doomscroll.counter

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

enum class AccessibilityAction {
    PERFORM_BACK,
    EXIT_TO_HOME,
    PAUSE_MEDIA,
    PLAY_MEDIA
}

data class AccessibilityActionRequest(
    val action: AccessibilityAction,
    val completion: CompletableDeferred<Boolean>? = null
)

/**
 * Local in-process bus replacing BRAINROT_ACCESSIBILITY_ACTION + PAUSE_MEDIA_DONE LocalBroadcasts.
 */
@Singleton
class AccessibilityActionBus @Inject constructor() {
    private val _requests = MutableSharedFlow<AccessibilityActionRequest>(extraBufferCapacity = 8)
    val requests: SharedFlow<AccessibilityActionRequest> = _requests.asSharedFlow()

    fun emit(action: AccessibilityAction) {
        _requests.tryEmit(AccessibilityActionRequest(action))
    }

    /**
     * Requests the accessibility service to pause the foreground short-form video player
     * via center-screen gesture tap and awaits completion (mirrors BrainPal's PAUSE_MEDIA_DONE)
     * so the floating popover expands AFTER the tap lands on the video underneath.
     *
     * @return true if the underlying video was actually paused by a gesture/click.
     */
    suspend fun requestPauseMedia(timeoutMs: Long = 800L): Boolean {
        val ack = CompletableDeferred<Boolean>()
        if (!_requests.tryEmit(AccessibilityActionRequest(AccessibilityAction.PAUSE_MEDIA, ack))) {
            return false
        }
        return withTimeoutOrNull(timeoutMs) { ack.await() } ?: false
    }
}
