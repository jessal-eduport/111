package com.eduport.storyloom.ai

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/**
 * What StoryLoom is using the internet for right now (downloads, update check). Shown as a strip
 * at the top of the app; when it's empty the app is fully offline.
 */
object NetUse {
    private val _active = MutableStateFlow<List<String>>(emptyList())
    val active: StateFlow<List<String>> = _active

    fun start(what: String) = _active.update { it + what }
    fun end(what: String) = _active.update { list -> list.toMutableList().also { it.remove(what) } }

    inline fun <T> during(what: String, block: () -> T): T {
        start(what)
        try { return block() } finally { end(what) }
    }
}
