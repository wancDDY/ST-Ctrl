package com.tavern.app.console

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * A second tap on the tab that is already open.
 *
 * The tab pages own their scroll state, so the bar cannot move them directly. It leaves the route
 * here instead and the visible tab consumes the one that names it; the alternative — hoisting four
 * scroll states into the bar — makes every page's state part of the chrome.
 */
object TabScrollRequest {

    private val _route = MutableStateFlow<String?>(null)
    val route: StateFlow<String?> = _route

    fun request(route: String) {
        _route.value = route
    }

    fun consume() {
        _route.value = null
    }
}
