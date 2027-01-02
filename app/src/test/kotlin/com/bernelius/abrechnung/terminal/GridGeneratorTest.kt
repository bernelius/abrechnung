package com.bernelius.abrechnung.terminal

import com.github.ajalt.mordant.rendering.AnsiLevel
import com.github.ajalt.mordant.terminal.Terminal
import com.github.ajalt.mordant.widgets.Text
import kotlin.test.Test
import kotlin.test.assertEquals

class GridGeneratorTest {
    private val terminal = Terminal(ansiLevel = AnsiLevel.NONE, width = 20)

    private class TestGridGenerator(
        content: MutableList<String>,
        maxHeight: Int = 4,
        renderEmptySpace: Boolean = true,
    ) : GridGenerator<String>(content, maxHeight, renderEmptySpace) {
        var buildCount = 0
            private set

        override fun createTables(chunks: List<List<String>>): List<Table> {
            buildCount++
            return chunks.map { chunk ->
                Table(Text(chunk.joinToString()), height = 4)
            }
        }
    }

    @Test
    fun `table reflects content changes without an explicit refresh`() {
        val grid = TestGridGenerator(mutableListOf("before"), maxHeight = 2)

        assertEquals("before", terminal.render(grid.table.widget))

        grid.content[0] = "after"
        assertEquals("after", terminal.render(grid.table.widget))

        grid.content.add("second page")
        assertEquals(2, grid.tables.size)
    }

    @Test
    fun `scrollbar reflects the current page`() {
        val grid = TestGridGenerator(mutableListOf("first", "second"), maxHeight = 2)

        fun track(): List<String> =
            terminal
                .render(grid.scrollbar)
                .lines()
                .drop(1)
                .dropLast(1)

        assertEquals(listOf("█", "█", "│", "│"), track())

        grid.scrollDown()
        assertEquals(listOf("│", "│", "█", "█"), track())
    }

    @Test
    fun `single chunk renders empty scrollbar space by default`() {
        val grid = TestGridGenerator(mutableListOf("item"))

        assertEquals(" ", terminal.render(grid.scrollbar))
    }

    @Test
    fun `single chunk empty scrollbar space can be disabled`() {
        val grid = TestGridGenerator(mutableListOf("item"), renderEmptySpace = false)

        assertEquals("", terminal.render(grid.scrollbar))
    }

    @Test
    fun `each widget access builds the tables once`() {
        val grid = TestGridGenerator(mutableListOf("item"))

        grid.table
        assertEquals(1, grid.buildCount)

        grid.scrollbar
        assertEquals(2, grid.buildCount)
    }
}
