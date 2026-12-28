package com.mdfpva.asl.presentation

import org.junit.Assert.assertEquals
import org.junit.Test

class TerminalNavigationActionTest {

    @Test
    fun `opens terminal from a non-terminal screen`() {
        assertEquals(
            TerminalNavigationAction.OPEN,
            terminalNavigationAction(
                currentRoute = Routes.EXPLORER,
                currentDistroId = null,
                requestedDistroId = "ubuntu",
            ),
        )
    }

    @Test
    fun `stays on the same distro terminal`() {
        assertEquals(
            TerminalNavigationAction.STAY,
            terminalNavigationAction(
                currentRoute = Routes.TERMINAL,
                currentDistroId = "debian",
                requestedDistroId = "debian",
            ),
        )
    }

    @Test
    fun `replaces the current terminal for another distro`() {
        assertEquals(
            TerminalNavigationAction.REPLACE,
            terminalNavigationAction(
                currentRoute = Routes.TERMINAL,
                currentDistroId = "debian",
                requestedDistroId = "ubuntu",
            ),
        )
    }
}
