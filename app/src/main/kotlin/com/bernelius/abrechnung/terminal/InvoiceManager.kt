package com.bernelius.abrechnung.terminal

import com.bernelius.abrechnung.ExitSignal
import com.bernelius.abrechnung.cache.InvoiceCache
import com.bernelius.abrechnung.dateprovider.DateProvider
import com.bernelius.abrechnung.dateprovider.ofPattern
import com.bernelius.abrechnung.models.DatePattern
import com.bernelius.abrechnung.models.InvoiceDTO
import com.bernelius.abrechnung.repository.Repository
import com.bernelius.abrechnung.utils.renderLogo
import com.github.ajalt.mordant.rendering.BorderType
import com.github.ajalt.mordant.rendering.TextAlign
import com.github.ajalt.mordant.rendering.Widget
import com.github.ajalt.mordant.table.Borders
import com.github.ajalt.mordant.table.ColumnWidth
import com.github.ajalt.mordant.table.grid
import com.github.ajalt.mordant.table.horizontalLayout
import com.github.ajalt.mordant.table.table
import com.github.ajalt.mordant.widgets.Padding
import com.github.ajalt.mordant.widgets.Panel
import com.github.ajalt.mordant.widgets.Text
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import com.bernelius.abrechnung.theme.Theme as th

private const val INVOICE_GRID_RESERVED_HEIGHT = 8

class InvoiceManager(
    private val writer: Writer,
    private val reader: InputReader,
    private val dateProvider: DateProvider,
    private val appScope: CoroutineScope,
) {
    suspend fun mainMenu() {
        val scene = MordantScene(writer)

        val menu =
            Panel(
                grid {
                    stdMenuRow("m", "manage unpaid invoices")
                    stdMenuRow("s", "send receipt of paid invoice")
                    stdMenuRow("q", "quit to main menu", th.error)
                },
                title = Text(th.secondary("What do you want to do?")),
                padding = Padding(1, 3, 1, 3),
            )

        scene.addRow(renderLogo("Abrechnung", fontName = th.primaryFont))
        scene.addRow(menu)
        navigationLoop {
            scene.display()
            when (val char = reader.getKeyIn("m", "s", "q")) {
                "m" -> {
                    listUnpaidInvoices()
                }

                "s" -> { // listPaidInvoices()
                }

                "q" -> {
                    exit()
                }
            }
        }
    }

    fun formatInvoiceData(
        raw: Collection<InvoiceDTO>,
        today: LocalDate,
    ): List<InvoiceDisplayRow> =
        raw.sortedBy { it.dueDate }.map {
            InvoiceDisplayRow(
                it.id,
                it.recipient.companyName,
                it.dueDate.format(ofPattern(DatePattern("MMMM dd yyyy"))),
                today.until(it.dueDate, ChronoUnit.DAYS).toInt(),
                it.total,
                it.currency,
            )
        }

    suspend fun listUnpaidInvoices() {
        var pendingInvoices =
            writer.withLoading({ Repository.findAllInvoices("pending") }, message = "finding invoices")
        if (pendingInvoices.isEmpty()) {
            return exitToMainMenu(
                writer,
                reader,
                message = "No unpaid invoices found. The papierarbeit is complete.",
                logoText = "Inhaltslos",
            )
        }
        val gridGenerator =
            InvoiceGridGenerator(
                rows = formatInvoiceData(pendingInvoices, dateProvider.today()),
                maxHeight = writer.t.size.height - INVOICE_GRID_RESERVED_HEIGHT,
            )
        val scene = MordantScene(writer)
        scene.addRow(Text("Pending Invoices"))
        val gridRow = scene.addRow()
        val promptRow = scene.addRow()
        navigationLoop {
            scene.replaceRow(gridRow, gridGenerator.widget)
            scene.replaceRow(promptRow, gridGenerator.prompt)
            scene.display()
            val selection = gridGenerator.handleKey(reader.getKey())
            if (selection != null) {
                val invoice = pendingInvoices.find { selection.invoiceId == it.id }
                if (invoice != null) {
                    val invoiceCopy = invoice.copy()
                    val modification = invoiceStatusModificationView(invoiceCopy, selection.remainingDays < 0)
                    if (modification && invoiceCopy.status != invoice.status) {
                        pendingInvoices = pendingInvoices - invoice
                        gridGenerator.removeSelected()
                        updateInvoice(invoiceCopy)
                        InvoiceCache.invalidateAll()
                        if (pendingInvoices.isEmpty()) exit()
                    }
                }
            }
        }
    }

    fun invoiceStatusModificationView(
        invoice: InvoiceDTO,
        isOverdue: Boolean,
    ): Boolean {
        val style = if (isOverdue) th.error else th.secondary
        val scene = MordantScene(writer)

        val anchor = scene.addRow()
        var modification = false
        navigationLoop {
            val pOption =
                when (invoice.status) {
                    "pending" -> StyledMenuOption("p", th.primary, "Mark as paid")
                    else -> StyledMenuOption("p", th.primary, "Pendify")
                }
            val options =
                listOf(
                    pOption,
                    StyledMenuOption("i", th.error, "Invalidate"),
                    StyledMenuOption("w", th.success, "Write (save changes)"),
                    StyledMenuOption("c", th.norm, "Cancel"),
                )

            scene.replaceRow(anchor, invoiceDetailsTable(invoice, isOverdue, options))
            scene.display()
            when (val char = reader.getKeyIn(*options.map { it.key }.toTypedArray())) {
                "p" -> {
                    togglePaidStatus(invoice)
                }

                "i" -> {
                    invalidateInvoice(invoice)
                }

                "w" -> {
                    modification = true
                    exit()
                }

                "c" -> {
                    exit()
                }
            }
        }
        return modification
    }

    private fun togglePaidStatus(invoice: InvoiceDTO) {
        if (invoice.status == "pending") {
            invoice.status = "paid"
        } else {
            invoice.status = "pending"
        }
    }

    private fun invalidateInvoice(invoice: InvoiceDTO) {
        invoice.status = "invalid"
    }

    private fun updateInvoice(invoice: InvoiceDTO) {
        when (invoice.status) {
            "paid" -> appScope.launch { Repository.markInvoiceAsPaid(invoice.id) }
            "pending" -> appScope.launch { Repository.markInvoiceAsPending(invoice.id) }
            "invalid" -> appScope.launch { Repository.markInvoiceAsInvalid(invoice.id) }
        }
    }

    private fun invoiceDetailsTable(
        invoice: InvoiceDTO,
        isOverdue: Boolean,
        options: List<StyledMenuOption>,
    ): Widget {
        val styleWrapper =
            when (invoice.status) {
                "paid" -> th.success
                "pending" -> if (isOverdue) th.error else th.norm
                "invalid" -> th.norm + th.strikethrough
                else -> th.norm
            }
        return table {
            body {
                cellBorders = Borders.NONE
                row {
                    cellBorders = Borders.BOTTOM
                    cell("To: " + invoice.recipient.companyName) {
                        columnSpan = 3
                        align = TextAlign.LEFT
                    }
                    cell("Due date:") {
                        align = TextAlign.RIGHT
                    }
                    cell(invoice.dueDate.format(ofPattern(DatePattern("MMMM dd yyyy")))) {
                        style = styleWrapper
                    }
                }
                row {
                    style = th.norm + th.dim
                    cellBorders = Borders.ALL
                    cell("Description")
                    cell("Price")
                    cell("Qty")
                    cell("Discount")
                    cell("Subtotal")
                }
                for (item in invoice.invoiceItems) {
                    cellBorders = Borders.ALL
                    row {
                        cell(item.description)
                        cell(item.unitPrice.toString())
                        cell(item.quantity.toString())
                        cell(item.discount.toString() + "%")
                        cell(item.total.toString())
                    }
                }
                row {
                    cellBorders = Borders.NONE
                    cell("Total Price:") {
                        columnSpan = 4
                        align = TextAlign.RIGHT
                    }
                    cell(invoice.total.toString() + " " + invoice.currency)
                }
                row {
                    cellBorders = Borders.NONE
                    cell("Status:") {
                        columnSpan = 4
                        align = TextAlign.RIGHT
                    }
                    cell(styleWrapper(invoice.status))
                }
                row {
                    cellBorders = Borders.NONE
                    padding = Padding(1, 1, 1, 1)
                }
                for (option in options) {
                    row {
                        cellBorders = Borders.NONE
                        cell(option.style(option.key + ") ") + option.value) {
                            columnSpan = 5
                            align = TextAlign.LEFT
                        }
                    }
                }
            }
        }
    }

    class InvoiceGridGenerator(
        rows: List<InvoiceDisplayRow>,
        maxHeight: Int,
    ) : GridGenerator<InvoiceDisplayRow>(
            content = rows.toMutableList(),
            maxHeight = maxHeight.coerceAtLeast(ROW_HEIGHT),
        ) {
        var selectedIndex = 0
            private set

        val widget: Widget
            get() {
                val currentTable = tables[tableIndex].widget
                return horizontalLayout {
                    cell(Text(" "))
                    cell(currentTable)
                    cell(scrollbar)
                }
            }

        val prompt: Widget
            get() = Text(gridNavigationHelp())

        fun selectedInvoice(): InvoiceDisplayRow? = content.getOrNull(selectedIndex)

        fun handleKey(key: String): InvoiceDisplayRow? {
            when (key) {
                "ArrowDown", "j" -> moveSelectionDown()
                "ArrowUp", "k" -> moveSelectionUp()
                "Enter" -> return selectedInvoice()
                "Escape", "q" -> throw ExitSignal()
            }
            return null
        }

        fun removeSelected() {
            if (selectedIndex !in content.indices) return

            content.removeAt(selectedIndex)
            if (content.isEmpty()) {
                selectedIndex = 0
                tableIndex = 0
                return
            }

            selectedIndex = selectedIndex.coerceAtMost(content.lastIndex)
            syncTableIndex()
        }

        override fun buildTables(): List<Table> {
            val chunks = createChunks(content, rowHeight = ROW_HEIGHT).ifEmpty { listOf(emptyList()) }
            return createTables(chunks)
        }

        override fun createTables(chunks: List<List<InvoiceDisplayRow>>): List<Table> {
            val tables = mutableListOf<Table>()
            var chunkOffset = 0

            for ((chunkIndex, chunk) in chunks.withIndex()) {
                val placeholderRows = placeholderCount(chunks, chunkIndex)
                val selectorTable = createSelectorTable(chunk, chunkOffset, placeholderRows)
                val dataTable = createDataTable(chunk, placeholderRows)
                val pageTitle =
                    if (chunks.size > 1) {
                        Text("Page [${tables.size + 1}/${chunks.size}]")
                    } else {
                        null
                    }
                val panel =
                    Panel(
                        content = dataTable,
                        title = pageTitle,
                        titleAlign = TextAlign.RIGHT,
                        borderType = BorderType.ROUNDED,
                        borderStyle = th.secondary,
                    )
                val grid =
                    horizontalLayout {
                        cell(selectorTable)
                        cell(panel)
                    }
                tables.add(Table(widget = grid, height = (chunk.size + placeholderRows + 1) * ROW_HEIGHT))
                chunkOffset += chunk.size
            }
            return tables
        }

        private fun createSelectorTable(
            chunk: List<InvoiceDisplayRow>,
            chunkOffset: Int,
            placeholderRows: Int,
        ): Widget {
            // Reserve the Panel border, data header, and header border before the first invoice row.
            val selectors =
                List(chunk.size + placeholderRows) { index ->
                    if (index < chunk.size && selectedIndex == chunkOffset + index) th.primary("•") else ""
                }.joinToString(
                    separator = "\n".repeat(ROW_HEIGHT),
                    prefix = "\n".repeat(SELECTOR_HEADER_HEIGHT),
                )
            return table {
                tableBorders = Borders.NONE
                cellBorders = Borders.NONE
                column(0) {
                    width = ColumnWidth(1)
                    align = TextAlign.LEFT
                }
                body {
                    row {
                        cell(selectors)
                    }
                }
            }
        }

        private fun createDataTable(
            chunk: List<InvoiceDisplayRow>,
            placeholderRows: Int,
        ): Widget =
            table {
                borderStyle = th.secondary
                tableBorders = Borders.NONE
                cellBorders = Borders.ALL
                column(0) {
                    width = ColumnWidth(1)
                    align = TextAlign.LEFT
                }
                column(1) {
                    width = ColumnWidth(1)
                    align = TextAlign.LEFT
                }
                column(2) {
                    width = ColumnWidth(1)
                    align = TextAlign.LEFT
                }
                column(3) {
                    width = ColumnWidth(1)
                    align = TextAlign.LEFT
                }
                header {
                    row {
                        cell(th.dim("Id"))
                        cell(th.dim("Recipient"))
                        cell(th.dim("Due"))
                        cell(th.dim("Amount"))
                    }
                }
                body {
                    align = TextAlign.LEFT
                    for (item in chunk) {
                        row {
                            cell(item.invoiceId.toString())
                            cell(item.recipientName)
                            val tint = if (item.remainingDays < 0) th.error else th.norm
                            val dayOrDays = if (abs(item.remainingDays) == 1) "day" else "days"
                            cell(tint("${item.remainingDays} $dayOrDays"))
                            cell("${"%.2f".format(item.amount)} ${item.currency}")
                        }
                    }
                    repeat(placeholderRows) {
                        row {
                            cell("")
                            cell("")
                            cell("")
                            cell("")
                        }
                    }
                }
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
            tableIndex = selectedIndex / (maxHeight / ROW_HEIGHT)
        }

        companion object {
            private const val ROW_HEIGHT = 2
            private const val SELECTOR_HEADER_HEIGHT = 3
        }
    }

    class InvoiceDisplayRow(
        val invoiceId: Int,
        val recipientName: String,
        val dueDate: String,
        val remainingDays: Int,
        val amount: Double,
        val currency: String,
    )
}
