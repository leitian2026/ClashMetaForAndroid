package com.github.kr328.clash.service.custom

/**
 * Tracks whether the background-process Clash core has successfully loaded a configuration.
 * This is intentionally independent of StatusProvider.currentProfile and its UI semantics.
 */
object CoreLoadedState {
    @Volatile
    var isLoaded: Boolean = false
        private set

    fun markLoaded() {
        isLoaded = true
    }

    fun clear() {
        isLoaded = false
    }
}
