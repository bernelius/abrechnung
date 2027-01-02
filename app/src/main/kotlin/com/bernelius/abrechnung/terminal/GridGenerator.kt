package com.bernelius.abrechnung.terminal

import com.github.ajalt.mordant.rendering.Widget
import kotlin.math.max
import kotlin.math.min

abstract class GridGenerator<T>(
    val content: MutableList<T>,
    val maxHeight: Int,
    alwaysRenderScrollbarColumn: Boolean = true,
) {
    var tableIndex = 0

    private val scrollbarGenerator = ScrollbarGenerator(this, alwaysRenderScrollbarColumn)

    val tables: List<Table>
        get() = buildTables()

    val table: Table
        get() = tables[tableIndex]

    val scrollbar: Widget
        get() = scrollbarGenerator.scrollbar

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

    protected open fun buildTables(): List<Table> =
        createTables(
            createChunks(
                content,
                rowHeight = ROW_HEIGHT,
            ),
        )

    fun createChunks(
        source: List<T>,
        rowHeight: Int,
    ): List<List<T>> = source.chunked(maxHeight / rowHeight)

    /** Returns render-only blank rows needed to match the first chunk's height. */
    protected fun placeholderCount(
        chunks: List<List<T>>,
        chunkIndex: Int,
    ): Int {
        if (chunks.size <= 1 || chunkIndex != chunks.lastIndex) return 0
        return (chunks.first().size - chunks[chunkIndex].size).coerceAtLeast(0)
    }

    data class Table(
        val widget: Widget,
        val height: Int,
    )

    abstract fun createTables(chunks: List<List<T>>): List<Table>

    companion object {
        private const val ROW_HEIGHT = 2
    }
}
