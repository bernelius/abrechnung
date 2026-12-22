package com.bernelius.abrechnung.terminal

import com.bernelius.abrechnung.utils.Outcome
import com.github.ajalt.mordant.rendering.BorderType
import com.github.ajalt.mordant.rendering.TextAlign
import com.github.ajalt.mordant.rendering.Widget
import com.github.ajalt.mordant.table.Borders
import com.github.ajalt.mordant.table.ColumnWidth
import com.github.ajalt.mordant.table.table
import com.github.ajalt.mordant.widgets.Panel
import com.github.ajalt.mordant.widgets.Text
import com.sun.org.slf4j.internal.LoggerFactory
import kotlin.math.max
import kotlin.math.min

abstract class GridGenerator<T>(
    val content: MutableList<T>,
    val maxHeight: Int,
) {
    var tableIndex = 0
    lateinit var tables: List<Table>

    val table: Table
        get() = tables[tableIndex]

    val hasNext: Boolean
        get() = tableIndex < tables.size - 1

    val hasPrevious: Boolean
        get() = tableIndex > 0

    fun scrollUp() {
        tableIndex = max(tableIndex - 1, 0)
    }

    fun scrollDown() {
        tableIndex = min(tableIndex + 1, tables.size - 1)
    }

    open fun refresh() {
        tableIndex = 0
        tables = createTables(
            createChunks(
                content, rowHeight = ROW_HEIGHT
            )
        )
    }

    fun createChunks(
        source: List<T>,
        rowHeight: Int
    ): List<List<T>> {
        return source.chunked(maxHeight / rowHeight)
    }

    data class Table(val widget: Widget, val height: Int)

    abstract fun createTables(chunks: List<List<T>>): List<Table>

    companion object {
        private const val ROW_HEIGHT = 2
    }
}
