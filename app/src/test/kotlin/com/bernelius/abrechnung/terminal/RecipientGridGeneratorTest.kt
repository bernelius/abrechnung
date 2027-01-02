package com.bernelius.abrechnung.terminal

import com.bernelius.abrechnung.ExitSignal
import com.bernelius.abrechnung.models.RecipientDTO
import com.github.ajalt.mordant.rendering.AnsiLevel
import com.github.ajalt.mordant.terminal.Terminal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import com.bernelius.abrechnung.theme.Theme as th

class RecipientGridGeneratorTest {
    private val terminal = Terminal(ansiLevel = AnsiLevel.NONE, width = 80)

    private fun recipients(vararg names: String): List<RecipientDTO> =
        names.mapIndexed { index, name ->
            RecipientDTO(id = index + 1, companyName = name)
        }

    private fun grid(
        vararg names: String,
        maxHeight: Int = 3,
    ): RecipientGridGenerator = RecipientGridGenerator(recipients(*names), maxHeight)

    @Test
    fun `moving down at the bottom of a chunk selects the first recipient in the next chunk`() {
        val grid = grid("Alpha", "Beta", "Gamma", maxHeight = 2)

        grid.handleKey("j")
        assertEquals(1, grid.selectedIndex)
        assertEquals(0, grid.tableIndex)

        grid.handleKey("ArrowDown")
        assertEquals(2, grid.selectedIndex)
        assertEquals(1, grid.tableIndex)
        assertEquals("Gamma", grid.selectedRecipient()?.companyName)

        grid.handleKey("j")
        assertEquals(2, grid.selectedIndex)
        assertEquals(1, grid.tableIndex)
    }

    @Test
    fun `last partial chunk keeps its height without selectable placeholders`() {
        val grid = grid("Alpha", "Beta", "Gamma", maxHeight = 2)
        val firstPage = terminal.render(grid.widget)
        val firstHeight = grid.table.height

        grid.handleKey("j")
        grid.handleKey("j")
        val lastPage = terminal.render(grid.widget)

        assertEquals(firstHeight, grid.table.height)
        assertEquals(firstPage.lines().size, lastPage.lines().size, lastPage)
        assertEquals(3, grid.content.size)

        grid.handleKey("j")
        assertEquals(2, grid.selectedIndex)
        assertEquals("Gamma", grid.handleKey("Enter")?.companyName)
    }

    @Test
    fun `moving up at the top of a chunk selects the last recipient in the previous chunk`() {
        val grid = grid("Alpha", "Beta", "Gamma", maxHeight = 2)

        grid.handleKey("ArrowDown")
        grid.handleKey("ArrowDown")
        grid.handleKey("k")

        assertEquals(1, grid.selectedIndex)
        assertEquals(0, grid.tableIndex)
        assertEquals("Beta", grid.selectedRecipient()?.companyName)

        grid.handleKey("ArrowUp")
        grid.handleKey("ArrowUp")
        assertEquals(0, grid.selectedIndex)
        assertEquals(0, grid.tableIndex)
    }

    @Test
    fun `selected recipient name is highlighted across chunks`() {
        val grid = grid("Alpha", "Beta", "Gamma", "Delta", maxHeight = 2)

        grid.handleKey("j")
        grid.handleKey("j")
        val rendered = Terminal(ansiLevel = AnsiLevel.TRUECOLOR, width = 80).render(grid.widget)

        assertTrue(rendered.contains(th.primary("Gamma").substringBefore("Gamma") + "Gamma"))
        assertFalse(rendered.contains(th.primary("Delta")))
        assertTrue(rendered.contains("Delta"))
    }

    @Test
    fun `search filters case insensitively and recalculates chunks on every keystroke`() {
        val grid = grid("Alice", "Alfred", "Bob", "ALINA", maxHeight = 2)
        assertEquals(2, grid.tables.size)

        grid.handleKey("/")
        assertTrue(grid.isSearching)

        grid.handleKey("a")
        assertEquals(listOf("Alice", "Alfred", "ALINA"), grid.content.map { it.companyName })
        assertEquals(2, grid.tables.size)

        grid.handleKey("l")
        grid.handleKey("f")
        assertEquals(listOf("Alfred"), grid.content.map { it.companyName })
        assertEquals(1, grid.tables.size)

        grid.handleKey("Backspace")
        assertEquals(listOf("Alice", "Alfred", "ALINA"), grid.content.map { it.companyName })
        assertEquals(2, grid.tables.size)
        assertEquals(0, grid.selectedIndex)
        assertEquals(0, grid.tableIndex)
    }

    @Test
    fun `enter in search mode keeps the filter and returns to navigation`() {
        val grid = grid("Alice", "Bob")

        grid.handleKey("/")
        grid.handleKey("b")
        assertNull(grid.handleKey("Enter"))

        assertFalse(grid.isSearching)
        assertEquals("b", grid.searchTerm)
        assertEquals(listOf("Bob"), grid.content.map { it.companyName })
        assertEquals("Bob", grid.handleKey("Enter")?.companyName)
    }

    @Test
    fun `escape in search mode clears the filter and returns to navigation`() {
        val grid = grid("Alice", "Bob")

        grid.handleKey("/")
        grid.handleKey("b")
        grid.handleKey("Escape")

        assertFalse(grid.isSearching)
        assertEquals("", grid.searchTerm)
        assertEquals(listOf("Alice", "Bob"), grid.content.map { it.companyName })
        assertEquals(0, grid.selectedIndex)
    }

    @Test
    fun `empty search results render without a selectable recipient`() {
        val grid = grid("Alice", "Bob")

        grid.handleKey("/")
        grid.handleKey("z")
        grid.handleKey("Enter")

        assertTrue(grid.content.isEmpty())
        assertEquals(1, grid.tables.size)
        assertNull(grid.selectedRecipient())
        assertNull(grid.handleKey("Enter"))
        assertTrue(terminal.render(grid.widget).isNotBlank())
        assertTrue(terminal.render(grid.prompt).contains("No matching recipients"))
    }

    @Test
    fun `q and escape exit normal mode`() {
        assertFailsWith<ExitSignal> { grid("Alice").handleKey("q") }
        assertFailsWith<ExitSignal> { grid("Alice").handleKey("Escape") }
    }

    @Test
    fun `table has an outer border and one recipient name per line without hotkeys`() {
        val rendered = terminal.render(grid("Alpha", "Beta").widget)

        assertTrue(rendered.contains("╭"))
        assertTrue(rendered.contains("╰"))
        assertFalse(rendered.contains("┼"))
        assertFalse(rendered.contains("├"))
        assertFalse(rendered.contains("a)"))
        assertFalse(rendered.contains("•"))
        assertTrue(rendered.lines().any { it.contains("Alpha") })
        assertTrue(rendered.lines().any { it.contains("Beta") })
        assertFalse(rendered.lines().any { it.contains("Alpha") && it.contains("Beta") })
    }

    @Test
    fun `bordered table remains centered with optional scrollbar`() {
        val renderedGrids =
            listOf(
                terminal.render(grid("Alpha", "Beta", maxHeight = 2).widget),
                terminal.render(grid("Alpha", "Beta", maxHeight = 1).widget),
            )

        renderedGrids.forEach { rendered ->
            val topBorder = rendered.lines().first { it.contains("╭") }
            val leftWidth = topBorder.indexOf("╭")
            val rightWidth = topBorder.length - topBorder.indexOf("╮") - 1
            assertEquals(leftWidth, rightWidth, topBorder)
        }
    }

    @Test
    fun `scrollbar is only rendered when there are multiple chunks`() {
        val singleChunk = terminal.render(grid("Alpha", "Beta", maxHeight = 2).widget)
        val multipleChunks = terminal.render(grid("Alpha", "Beta", maxHeight = 1).widget)

        assertFalse(singleChunk.contains("↑"))
        assertFalse(singleChunk.contains("↓"))
        assertTrue(multipleChunks.contains("↑"))
        assertTrue(multipleChunks.contains("↓"))
    }

    @Test
    fun `shared chooser supports live search and returns the selected recipient`() {
        val reader = MockReader(inputs = emptyList(), rawChars = listOf("/", "b", "Enter", "Enter"))
        val scene = MockScene()

        val selected = chooseRecipient(recipients("Alice", "Bob"), MockWriter(), reader, scene)

        assertEquals("Bob", selected.companyName)
    }

    @Test
    fun `shared chooser raises exit signal for q`() {
        val reader = MockReader(inputs = emptyList(), rawChars = listOf("q"))

        assertFailsWith<ExitSignal> {
            chooseRecipient(recipients("Alice"), MockWriter(), reader, MockScene())
        }
    }

    @Test
    fun `page title only appears for multiple chunks and follows the selection`() {
        val singleChunk = terminal.render(grid("Alpha", "Beta", maxHeight = 2).widget)
        assertFalse(singleChunk.contains("Page ["))

        val pagedGrid = grid("Alpha", "Beta", maxHeight = 1)
        val firstPage = terminal.render(pagedGrid.widget)
        assertTrue(firstPage.contains("Page [1/2]"))
        assertTrue(firstPage.lines().first { it.contains("╭") }.contains("╮"))

        pagedGrid.handleKey("j")
        assertTrue(terminal.render(pagedGrid.widget).contains("Page [2/2]"))
    }

    @Test
    fun `normal prompt uses shared navigation wording and retains filtering`() {
        assertEquals(
            "↑/↓ or j/k to navigate; Enter to choose; / to filter; q/Esc to exit to previous menu.",
            terminal.render(grid("Alpha").prompt).trim(),
        )
    }
}
