package dev.fraggelabs.smail.ui.components

import android.view.HapticFeedbackConstants
import android.view.View

/**
 * Subtle, purposeful Android 14+ tactile haptics for key interactions (never overused).
 */
object SmailHaptics {

    fun swipeThresholdActivate(view: View) {
        view.performHapticFeedback(HapticFeedbackConstants.GESTURE_THRESHOLD_ACTIVATE)
    }

    fun swipeThresholdDeactivate(view: View) {
        view.performHapticFeedback(HapticFeedbackConstants.GESTURE_THRESHOLD_DEACTIVATE)
    }

    fun confirm(view: View) {
        view.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
    }

    fun subtleTick(view: View) {
        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }

    fun segmentTick(view: View) {
        view.performHapticFeedback(HapticFeedbackConstants.SEGMENT_TICK)
    }

    fun toggle(view: View, checked: Boolean) {
        val constant = if (checked) {
            HapticFeedbackConstants.TOGGLE_ON
        } else {
            HapticFeedbackConstants.TOGGLE_OFF
        }
        view.performHapticFeedback(constant)
    }

    fun refreshStart(view: View) {
        view.performHapticFeedback(HapticFeedbackConstants.GESTURE_START)
    }

    fun longPress(view: View) {
        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
    }
}
