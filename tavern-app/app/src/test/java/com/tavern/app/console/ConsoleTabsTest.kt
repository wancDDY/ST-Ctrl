package com.tavern.app.console

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The bottom bar's two decisions: what a press means, and which arrivals may restore a saved stack.
 *
 * The reported failure was "pressing home lands on extensions": the arrival at the start
 * destination asked Navigation to restore a state that only the tabs popped above it own. Both
 * rules are pure functions, so they can be pinned here.
 */
class ConsoleTabsTest {

    @Test
    fun pressingTheTabYouAreOnOnlyResetsItsPage() {
        assertEquals(TabPressKind.RESET, tabPressFor("home", "home", "home"))
        assertEquals(TabPressKind.RESET, tabPressFor("extensions", "extensions", "extensions"))
    }

    @Test
    fun pressingTheTabYouAreInsidePopsBackToItsRoot() {
        // A home sub-page: the bar highlights home while the route is status.
        assertEquals(TabPressKind.POP_TO_TAB, tabPressFor("home", "status", "home"))
        // A data sub-page.
        assertEquals(TabPressKind.POP_TO_TAB, tabPressFor("data", "files", "data"))
        // A route outside every tab's tree highlights nothing, and its press is still a switch.
        assertEquals(TabPressKind.SWITCH, tabPressFor("home", "memory_tasks", "memory_tasks"))
    }

    @Test
    fun pressingAnotherTabSwitchesToIt() {
        // The reported case: on the extensions tab, pressing home is a switch.
        assertEquals(TabPressKind.SWITCH, tabPressFor("home", "extensions", "extensions"))
        // From the data or settings tab the press is a switch as well, whatever came before.
        assertEquals(TabPressKind.SWITCH, tabPressFor("home", "data", "data"))
        assertEquals(TabPressKind.SWITCH, tabPressFor("home", "settings", "settings"))
        assertEquals(TabPressKind.SWITCH, tabPressFor("settings", "home", "home"))
    }

    @Test
    fun nothingIsEverRestoredIntoTheStartDestination() {
        assertFalse(restoresSavedStateOnArrive("home"))
        // Every other tab can be popped off the stack and therefore owns a saved state.
        assertTrue(restoresSavedStateOnArrive("data"))
        assertTrue(restoresSavedStateOnArrive("extensions"))
        assertTrue(restoresSavedStateOnArrive("settings"))
    }

    @Test
    fun theRuleFollowsWhateverTheGraphStartsAt() {
        assertFalse(restoresSavedStateOnArrive("data", startDestination = "data"))
        assertTrue(restoresSavedStateOnArrive("home", startDestination = "data"))
    }
}
