package dev.fraggelabs.smail.core.security

import android.util.Log

/**
 * Release-safe logger.
 *
 * Debug/info/warn calls are no-ops in release builds and are also stripped via R8
 * `-assumenosideeffects` rules. Never pass credentials, tokens, or raw email bodies
 * to any method on this logger.
 */
object SmailLogger {
    fun d(tag: String, message: String) {
        if (BuildConfig.DEBUG) {
            runCatching { Log.d(tag, message) }
        }
    }

    fun i(tag: String, message: String) {
        if (BuildConfig.DEBUG) {
            runCatching { Log.i(tag, message) }
        }
    }

    fun w(tag: String, message: String, throwable: Throwable? = null) {
        if (BuildConfig.DEBUG) {
            runCatching {
                if (throwable != null) {
                    Log.w(tag, message, throwable)
                } else {
                    Log.w(tag, message)
                }
            }
        }
    }

    fun e(tag: String, message: String, throwable: Throwable? = null) {
        if (BuildConfig.DEBUG) {
            runCatching {
                if (throwable != null) {
                    Log.e(tag, message, throwable)
                } else {
                    Log.e(tag, message)
                }
            }
        }
    }
}
