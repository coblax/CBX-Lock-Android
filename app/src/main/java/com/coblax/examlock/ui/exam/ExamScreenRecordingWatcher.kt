package com.coblax.examlock.ui.exam

import android.app.Activity
import android.os.Build
import android.view.WindowManager
import androidx.annotation.RequiresApi
import java.util.function.Consumer

/**
 * Android 15+ (API 35) tells an app when its own windows appear in a screen recording
 * (`WindowManager.addScreenRecordingCallback`, permission DETECT_SCREEN_RECORDING). This is a
 * real "being recorded" signal, unlike an installed recorder app. Older Android has no such API,
 * so [register] does nothing there.
 */
internal object ExamScreenRecordingWatcher {

    /**
     * Calls [onStateChanged] with the current state and then on every change, on the main
     * thread. Returns the unregister action, or null when the API is missing or refused.
     */
    fun register(activity: Activity, onStateChanged: (visible: Boolean) -> Unit): (() -> Unit)? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            return null
        }
        return Api35.register(activity, onStateChanged)
    }

    @RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
    private object Api35 {
        fun register(activity: Activity, onStateChanged: (Boolean) -> Unit): (() -> Unit)? {
            val windowManager = activity.windowManager
            val callback = Consumer<Int> { state ->
                onStateChanged(state == WindowManager.SCREEN_RECORDING_STATE_VISIBLE)
            }
            val initialState = runCatching {
                windowManager.addScreenRecordingCallback(activity.mainExecutor, callback)
            }.getOrElse { return null }
            onStateChanged(initialState == WindowManager.SCREEN_RECORDING_STATE_VISIBLE)
            return {
                runCatching { windowManager.removeScreenRecordingCallback(callback) }
            }
        }
    }
}
