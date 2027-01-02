package com.bernelius.abrechnung.terminal

import com.github.ajalt.mordant.rendering.AnsiLevel
import com.github.ajalt.mordant.terminal.Terminal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ThemeGridGeneratorTest {
    private val terminal = Terminal(ansiLevel = AnsiLevel.NONE, width = 100)

    private fun grid(
        names: List<String>,
        currentTheme: String = names.first(),
        maxHeight: Int = 10,
    ): ThemeGridGenerator =
        ThemeGridGenerator(
            themes = getKeybinds(names, DISABLED_KEYS),
            currentTheme = currentTheme,
            maxHeight = maxHeight,
        )

    @Test
    fun `selected theme keeps the existing bullet and hides only its hotkey`() {
        val rendered = terminal.render(grid(listOf("Alpha", "Beta", "Gamma"), currentTheme = "Beta").widget)
        val alphaLine = rendered.lines().single { it.contains("Alpha") }
        val betaLine = rendered.lines().single { it.contains("Beta") }
        val gammaLine = rendered.lines().single { it.contains("Gamma") }

        assertTrue(alphaLine.contains(" a "))
        assertTrue(betaLine.contains(" • "))
        assertFalse(betaLine.contains(" b "))
        assertTrue(gammaLine.contains(" c "))
        assertTrue(rendered.contains("Themes"))
        assertTrue(rendered.contains("q Quit"))
        assertFalse(rendered.contains("q)"))
        assertFalse(rendered.contains("↑"))
        assertFalse(rendered.contains("↓"))
    }

    @Test
    fun `selection moves across pages and stops at both ends`() {
        val grid = grid(listOf("Alpha", "Beta", "Gamma"), maxHeight = 2)

        grid.moveSelectionDown()
        assertEquals(1, grid.selectedIndex)
        assertEquals(0, grid.tableIndex)
        assertEquals("Beta", grid.selectedTheme())

        grid.moveSelectionDown()
        assertEquals(2, grid.selectedIndex)
        assertEquals(1, grid.tableIndex)
        assertEquals("Gamma", grid.selectedTheme())

        grid.moveSelectionDown()
        assertEquals(2, grid.selectedIndex)
        grid.moveSelectionUp()
        grid.moveSelectionUp()
        grid.moveSelectionUp()
        assertEquals(0, grid.selectedIndex)
        assertEquals(0, grid.tableIndex)
        assertEquals("Alpha", grid.selectedTheme())
    }

    @Test
    fun `direct hotkey selection jumps to the themes page`() {
        val grid = grid(listOf("Alpha", "Beta", "Gamma"), maxHeight = 2)

        grid.selectTheme("Gamma")
        assertEquals(2, grid.selectedIndex)
        assertEquals(1, grid.tableIndex)

        grid.selectTheme("Alpha")
        assertEquals(0, grid.selectedIndex)
        assertEquals(0, grid.tableIndex)
    }

    @Test
    fun `partial last page retains its height and shows a scrollbar`() {
        val grid = grid(listOf("Alpha", "Beta", "Gamma"), maxHeight = 2)
        val firstHeight = grid.table.height
        val firstPageLines = terminal.render(grid.widget).lines().size

        grid.selectTheme("Gamma")

        assertEquals(firstHeight, grid.table.height)
        assertEquals(firstPageLines, terminal.render(grid.widget).lines().size)
        assertTrue(terminal.render(grid.widget).contains("↑"))
        assertTrue(terminal.render(grid.widget).contains("↓"))
    }

    companion object {
        private val DISABLED_KEYS = setOf("ArrowDown", "ArrowUp", "j", "k", "q")
    }
}
