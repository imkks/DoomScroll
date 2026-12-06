package com.evertrail.doomscroll.counter

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import javax.inject.Inject
import javax.inject.Singleton

enum class AccessibilityAction {
    PERFORM_BACK,
    EXIT_TO_HOME,
    PAUSE_MEDIA,
    PLAY_MEDIA
}

/**
 * Local in-process bus replacing BRAINROT_ACCESSIBILITY_ACTION LocalBroadcasts.
 */
@Singleton
class AccessibilityActionBus @Inject constructor() {
    private val _actions = MutableSharedFlow<AccessibilityAction>(extraBufferCapacity = 8)
    val actions: SharedFlow<AccessibilityAction> = _actions.asSharedFlow()

    fun emit(action: AccessibilityAction) {
        _actions.tryEmit(action)
    }
}
