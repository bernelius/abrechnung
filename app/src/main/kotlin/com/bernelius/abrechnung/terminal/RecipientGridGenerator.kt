package com.bernelius.abrechnung.terminal

import com.bernelius.abrechnung.ExitSignal
import com.bernelius.abrechnung.models.RecipientDTO
import com.github.ajalt.mordant.rendering.BorderType
import com.github.ajalt.mordant.rendering.TextAlign
import com.github.ajalt.mordant.rendering.Widget
import com.github.ajalt.mordant.table.Borders
import com.github.ajalt.mordant.table.ColumnWidth
import com.github.ajalt.mordant.table.horizontalLayout
import com.github.ajalt.mordant.table.table
import com.github.ajalt.mordant.widgets.Panel
import com.github.ajalt.mordant.widgets.Text
import com.bernelius.abrechnung.theme.Theme as th

private const val RECIPIENT_CHOOSER_RESERVED_HEIGHT = 5

class RecipientGridGenerator(
    recipients: List<RecipientDTO>,
    maxHeight: Int,
) : GridGenerator<RecipientDTO>(recipients.toMutableList(), maxHeight.coerceAtLeast(1)) {
    private val allRecipients = recipients.toList()

    var selectedIndex = 0
        private set

    var searchTerm = ""
        private set

    var isSearching = false
        private set

    val widget: Widget
        get() {
            val currentTables = tables
            val currentTable = currentTables[tableIndex].widget
            if (currentTables.size == 1) return currentTable

            return horizontalLayout {
                // Balance the scrollbar so the bordered recipient Panel remains centered.
                cell(Text(" "))
                cell(currentTable)
                cell(scrollbar)
            }
        }

    val prompt: Widget
        get() {
            val filterLine =
                when {
                    isSearching -> "/$searchTerm"
                    searchTerm.isNotEmpty() -> "Filter: $searchTerm"
                    else -> ""
                }
            val navigationLine =
                when {
                    isSearching -> {
                        th.success("Enter ") + "to keep filter; " + th.error("Esc ") + "to clear"
                    }

                    content.isEmpty() -> {
                        listOf(
                            "No matching recipients.",
                            "Press " + th.secondary("/ ") + "to reset search " + "or " + th.error("Esc ") + "to exit.",
                        ).joinToString("\n")
                    }

                    else -> {
                        gridNavigationHelp(includeFilter = true)
                    }
                }
            return Text(listOf(filterLine, navigationLine).joinToString("\n"))
        }

    fun selectedRecipient(): RecipientDTO? = content.getOrNull(selectedIndex)

    fun handleKey(key: String): RecipientDTO? {
        if (isSearching) {
            handleSearchKey(key)
            return null
        }

        when (key) {
            "ArrowDown", "j" -> moveSelectionDown()
            "ArrowUp", "k" -> moveSelectionUp()
            "/" -> startSearch()
            "Enter" -> return selectedRecipient()
            "Escape", "q" -> throw ExitSignal()
        }
        return null
    }

    override fun buildTables(): List<Table> {
        val chunks = createChunks(content, rowHeight = ROW_HEIGHT).ifEmpty { listOf(emptyList()) }
        return createTables(chunks)
    }

    override fun createTables(chunks: List<List<RecipientDTO>>): List<Table> {
        val tables = mutableListOf<Table>()
        var chunkOffset = 0

        for ((chunkIndex, chunk) in chunks.withIndex()) {
            val placeholderRows = placeholderCount(chunks, chunkIndex)
            val pageTitle = if (chunks.size > 1) "Page [${tables.size + 1}/${chunks.size}]" else null
            val recipientTable =
                table {
                    tableBorders = Borders.NONE
                    cellBorders = Borders.NONE
                    column(0) {
                        width = ColumnWidth(1)
                        align = TextAlign.LEFT
                    }
                    body {
                        chunk.forEachIndexed { index, recipient ->
                            row {
                                val companyName = recipient.companyName
                                cell(if (selectedIndex == chunkOffset + index) th.primary(companyName) else companyName)
                            }
                        }
                        repeat(placeholderRows) {
                            row { cell("") }
                        }
                    }
                }
            val panel =
                Panel(
                    content = recipientTable,
                    title = pageTitle?.let { Text(it) },
                    titleAlign = TextAlign.RIGHT,
                    borderType = BorderType.ROUNDED,
                    borderStyle = th.secondary,
                )
            tables.add(Table(widget = panel, height = (chunk.size + placeholderRows).coerceAtLeast(1)))
            chunkOffset += chunk.size
        }
        return tables
    }

    private fun moveSelectionDown() {
        if (selectedIndex < content.lastIndex) {
            selectedIndex++
            syncTableIndex()
        }
    }

    private fun moveSelectionUp() {
        if (selectedIndex > 0) {
            selectedIndex--
            syncTableIndex()
        }
    }

    private fun syncTableIndex() {
        tableIndex = selectedIndex / maxHeight
    }

    private fun startSearch() {
        isSearching = true
        searchTerm = ""
        applyFilter()
    }

    private fun handleSearchKey(key: String) {
        when (key) {
            "Enter" -> {
                isSearching = false
            }

            "Escape" -> {
                isSearching = false
                searchTerm = ""
                applyFilter()
            }

            "Backspace" -> {
                if (searchTerm.isNotEmpty()) {
                    searchTerm = searchTerm.dropLast(1)
                    applyFilter()
                }
            }

            else -> {
                if (key.length == 1) {
                    searchTerm += key
                    applyFilter()
                }
            }
        }
    }

    private fun applyFilter() {
        val filteredRecipients =
            if (searchTerm.isEmpty()) {
                allRecipients
            } else {
                allRecipients.filter { it.companyName.contains(searchTerm, ignoreCase = true) }
            }
        content.clear()
        content.addAll(filteredRecipients)
        selectedIndex = 0
        tableIndex = 0
    }

    companion object {
        private const val ROW_HEIGHT = 1
    }
}

fun chooseRecipient(
    recipients: List<RecipientDTO>,
    writer: Writer,
    reader: InputReader,
    scene: Scene,
): RecipientDTO {
    val gridGenerator =
        RecipientGridGenerator(recipients, maxHeight = writer.t.size.height - RECIPIENT_CHOOSER_RESERVED_HEIGHT)
    val gridRow = scene.addRow(gridGenerator.widget)
    val promptRow = scene.addRow(gridGenerator.prompt)
    scene.display()

    while (true) {
        val recipient = gridGenerator.handleKey(reader.getKey())
        if (recipient != null) {
            scene.removeLast(2)
            return recipient
        }
        scene.replaceRow(gridRow, gridGenerator.widget)
        scene.replaceRow(promptRow, gridGenerator.prompt)
        scene.display()
    }
}
