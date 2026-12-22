package com.retrocam.logic

import kotlinx.coroutines.Job
import kotlinx.coroutines.withTimeoutOrNull

/** Lets the screen wait for the exposure in progress: leaving the viewfinder releases the camera, which would abort it. */
class CaptureWait(private val timeoutMs: Long = 6_000) {
    private var current: Job? = null

    fun track(capture: Job) {
        current = capture
    }

    /** Returns at once when nothing is being captured, and after [timeoutMs] at the latest so a stuck camera blocks nobody. */
    suspend fun untilIdle() {
        withTimeoutOrNull(timeoutMs) {
            while (true) (current?.takeIf { it.isActive } ?: break).join()
        }
    }
}
