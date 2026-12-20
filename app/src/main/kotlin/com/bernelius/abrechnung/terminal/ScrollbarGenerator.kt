package com.bernelius.abrechnung.terminal

import com.github.ajalt.mordant.rendering.Widget
import com.github.ajalt.mordant.widgets.Text
import kotlin.math.max
import com.bernelius.abrechnung.theme.Theme as th

class ScrollbarGenerator<T>(
    gridGenerator: GridGenerator<T>,
) {
    private val _scrollbar = StringBuilder()
    val scrollbar: Widget
        get() = Text(_scrollbar.toString())

    init {
        val table = gridGenerator.table
        val trackHeight = table.height
        val totalPages = gridGenerator.tables.size
        val upTheme = if (gridGenerator.hasPrevious)
            th.secondary else th.dim
        val downTheme = if (gridGenerator.hasNext)
            th.secondary else th.dim

        _scrollbar.append(upTheme("↑\n"))
        if (totalPages > 0) {
            val thumbSize = max(1, trackHeight / totalPages)
            val thumbPosition =
                if (totalPages <= 1) 0 else (gridGenerator.tableIndex * (trackHeight - thumbSize)) / (totalPages - 1)
            for (i in 0 until trackHeight) {
                if (i in thumbPosition until (thumbPosition + thumbSize)) {
                    _scrollbar.append(th.dim(th.secondary("█")))
                } else {
                    _scrollbar.append(th.dim("│"))
                }
                _scrollbar.append("\n")
            }
        }
        _scrollbar.append(downTheme("↓"))
    }
}
