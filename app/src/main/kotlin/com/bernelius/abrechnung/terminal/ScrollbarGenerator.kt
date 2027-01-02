package com.bernelius.abrechnung.terminal

import com.github.ajalt.mordant.rendering.Widget
import com.github.ajalt.mordant.widgets.Text
import kotlin.math.max
import com.bernelius.abrechnung.theme.Theme as th

class ScrollbarGenerator<T>(
    private val gridGenerator: GridGenerator<T>,
    private val renderEmptySpace: Boolean = true,
) {
    val scrollbar: Widget
        get() {
            val tables = gridGenerator.tables
            val tableIndex = gridGenerator.tableIndex
            if (tables.size <= 1) {
                return Text(if (renderEmptySpace) " " else "")
            }
            val trackHeight = tables[tableIndex].height
            val totalPages = tables.size
            val upTheme =
                if (tableIndex > 0) {
                    th.secondary
                } else {
                    th.dim
                }
            val downTheme =
                if (tableIndex < totalPages - 1) {
                    th.secondary
                } else {
                    th.dim
                }
            val scrollbar = StringBuilder()

            scrollbar.append(upTheme("↑\n"))
            val thumbSize = max(1, trackHeight / totalPages)
            val thumbPosition = (tableIndex * (trackHeight - thumbSize)) / (totalPages - 1)
            for (i in 0 until trackHeight) {
                if (i in thumbPosition until (thumbPosition + thumbSize)) {
                    scrollbar.append(th.dim(th.secondary("█")))
                } else {
                    scrollbar.append(th.dim("│"))
                }
                scrollbar.append("\n")
            }
            scrollbar.append(downTheme("↓"))
            return Text(scrollbar.toString())
        }
}
