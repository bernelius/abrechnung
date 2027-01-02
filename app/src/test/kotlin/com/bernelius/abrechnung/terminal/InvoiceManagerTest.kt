package com.bernelius.abrechnung.terminal

import com.bernelius.abrechnung.ExitSignal
import com.bernelius.abrechnung.dateprovider.DateProvider
import com.bernelius.abrechnung.models.InvoiceDTO
import com.bernelius.abrechnung.models.InvoiceItemDTO
import com.bernelius.abrechnung.models.RecipientDTO
import com.github.ajalt.mordant.rendering.AnsiLevel
import com.github.ajalt.mordant.terminal.Terminal
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import com.bernelius.abrechnung.theme.Theme as th

class InvoiceManagerTest {
    private val terminal = Terminal(ansiLevel = AnsiLevel.NONE, width = 100)

    private fun rows(count: Int): List<InvoiceManager.InvoiceDisplayRow> =
        List(count) { index ->
            InvoiceManager.InvoiceDisplayRow(
                invoiceId = index + 1,
                recipientName = "Recipient ${index + 1}",
                dueDate = "January 0${index + 1} 2027",
                remainingDays = if (index == 1) -2 else index + 1,
                amount = (index + 1) * 10.0,
                currency = "SEK",
            )
        }

    private fun grid(
        rowCount: Int,
        maxHeight: Int = 4,
    ): InvoiceManager.InvoiceGridGenerator = InvoiceManager.InvoiceGridGenerator(rows(rowCount), maxHeight)

    @Test
    fun `navigation moves one invoice and crosses chunks in both directions`() {
        val grid = grid(rowCount = 5)

        grid.handleKey("j")
        assertEquals(1, grid.selectedIndex)
        assertEquals(0, grid.tableIndex)

        grid.handleKey("ArrowDown")
        assertEquals(2, grid.selectedIndex)
        assertEquals(1, grid.tableIndex)
        assertEquals(3, grid.selectedInvoice()?.invoiceId)

        grid.handleKey("ArrowUp")
        assertEquals(1, grid.selectedIndex)
        assertEquals(0, grid.tableIndex)

        grid.handleKey("k")
        grid.handleKey("ArrowUp")
        assertEquals(0, grid.selectedIndex)
    }

    @Test
    fun `navigation clamps at the last invoice and enter returns the selection`() {
        val grid = grid(rowCount = 3)

        repeat(5) { grid.handleKey("j") }

        assertEquals(2, grid.selectedIndex)
        assertEquals(1, grid.tableIndex)
        assertEquals(3, grid.handleKey("Enter")?.invoiceId)
    }

    @Test
    fun `last partial chunk keeps its height without selectable placeholders`() {
        val grid = grid(rowCount = 3)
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
        assertEquals(3, grid.handleKey("Enter")?.invoiceId)
    }

    @Test
    fun `q and escape exit normal mode`() {
        assertFailsWith<ExitSignal> { grid(rowCount = 1).handleKey("q") }
        assertFailsWith<ExitSignal> { grid(rowCount = 1).handleKey("Escape") }
    }

    @Test
    fun `selected dot is outside the panel and aligned with the selected invoice`() {
        val grid = grid(rowCount = 2)
        val rendered = terminal.render(grid.widget)

        val selectedLine = rendered.lines().single { it.contains("•") }
        assertTrue(selectedLine.contains(" 1 "), selectedLine)
        assertFalse(selectedLine.contains("│ Id │"), selectedLine)
        assertTrue(selectedLine.indexOf("•") < selectedLine.indexOf("│"), selectedLine)

        assertTrue(rendered.contains("Id"))
        assertTrue(rendered.contains("Recipient"))
        assertTrue(rendered.contains("Due"))
        assertTrue(rendered.contains("Amount"))
        assertTrue(rendered.contains("1 day"))
        assertTrue(rendered.contains("-2 days"))
        assertTrue(rendered.contains("10.00 SEK"))
        assertTrue(rendered.contains("┼"))
        assertEquals(1, rendered.lines().count { it.contains("╭") })
        assertEquals(1, rendered.lines().count { it.contains("╰") })
    }

    @Test
    fun `selection styling uses a primary dot without highlighting the row`() {
        val grid = grid(rowCount = 2)
        val rendered = Terminal(ansiLevel = AnsiLevel.TRUECOLOR, width = 100).render(grid.widget)

        assertTrue(rendered.contains(th.primary("•")))
        assertTrue(rendered.contains(th.dim("Recipient").substringBefore("Recipient") + "Recipient"))
        assertTrue(rendered.contains(th.error("-2 days").substringBefore("-2 days") + "-2 days"))
        assertFalse(rendered.contains(th.primary("Recipient 1")))
    }

    @Test
    fun `selected dot follows the global invoice index on later chunks`() {
        val grid = grid(rowCount = 3)
        grid.handleKey("j")
        grid.handleKey("j")

        val selectedLine = terminal.render(grid.widget).lines().single { it.contains("•") }

        assertTrue(selectedLine.contains(" 3 "), selectedLine)
        assertFalse(selectedLine.contains("│ Id │"), selectedLine)
    }

    @Test
    fun `page title and scrollbar only appear for multiple chunks`() {
        val singleChunk = terminal.render(grid(rowCount = 2).widget)
        assertFalse(singleChunk.contains("Page ["))
        assertFalse(singleChunk.contains("↑"))
        assertFalse(singleChunk.contains("↓"))
        val topBorder = singleChunk.lines().first { it.contains("╭") }
        assertEquals(2, topBorder.length - topBorder.indexOf("╮") - 1, topBorder)

        val pagedGrid = grid(rowCount = 3)
        val firstPage = terminal.render(pagedGrid.widget)
        assertTrue(firstPage.contains("Page [1/2]"))
        assertTrue(firstPage.contains("↑"))
        assertTrue(firstPage.contains("↓"))

        pagedGrid.handleKey("j")
        pagedGrid.handleKey("j")
        assertTrue(terminal.render(pagedGrid.widget).contains("Page [2/2]"))
    }

    @Test
    fun `selector and panel keep their balance with the optional scrollbar`() {
        val renderedGrids =
            listOf(
                terminal.render(grid(rowCount = 2).widget),
                terminal.render(grid(rowCount = 3).widget),
            )

        val selectorOffsets =
            renderedGrids.map { rendered ->
                val topBorder = rendered.lines().first { it.contains("╭") }
                val leftWidth = topBorder.indexOf("╭")
                val rightWidth = topBorder.length - topBorder.indexOf("╮") - 1
                leftWidth - rightWidth
            }
        assertEquals(selectorOffsets.first(), selectorOffsets.last(), renderedGrids.joinToString("\n"))
    }

    @Test
    fun `removing an invoice selects the next invoice at the same index`() {
        val grid = grid(rowCount = 5)
        grid.handleKey("j")
        grid.handleKey("j")

        grid.removeSelected()

        assertEquals(listOf(1, 2, 4, 5), grid.content.map { it.invoiceId })
        assertEquals(2, grid.selectedIndex)
        assertEquals(4, grid.selectedInvoice()?.invoiceId)
        assertEquals(1, grid.tableIndex)
    }

    @Test
    fun `removing the last invoice selects the new last invoice`() {
        val grid = grid(rowCount = 3)
        grid.handleKey("j")
        grid.handleKey("j")

        grid.removeSelected()

        assertEquals(listOf(1, 2), grid.content.map { it.invoiceId })
        assertEquals(1, grid.selectedIndex)
        assertEquals(2, grid.selectedInvoice()?.invoiceId)
        assertEquals(0, grid.tableIndex)
        assertEquals(1, grid.tables.size)
    }

    @Test
    fun `removing the only invoice leaves an empty safe grid`() {
        val grid = grid(rowCount = 1)

        grid.removeSelected()

        assertTrue(grid.content.isEmpty())
        assertEquals(0, grid.selectedIndex)
        assertEquals(0, grid.tableIndex)
        assertNull(grid.selectedInvoice())
        assertNull(grid.handleKey("Enter"))
        assertTrue(terminal.render(grid.widget).isNotBlank())
    }

    @Test
    fun `prompt uses shared navigation wording without recipient filtering`() {
        assertEquals(
            "↑/↓ or j/k to navigate; Enter to choose; q/Esc to exit to previous menu.",
            terminal.render(grid(rowCount = 1).prompt),
        )
    }

    @Test
    fun `invoice formatting preserves sorting relative due days and totals`() {
        val today = LocalDate.of(2027, 1, 1)
        val dateProvider =
            object : DateProvider {
                override fun today(): LocalDate = today
            }
        val manager =
            InvoiceManager(
                writer = MockWriter(),
                reader = MockReader(inputs = emptyList()),
                dateProvider = dateProvider,
                appScope = CoroutineScope(Dispatchers.Unconfined),
            )
        val invoices =
            listOf(
                invoice(id = 2, dueDate = today.plusDays(2), unitPrice = 20.0),
                invoice(id = 1, dueDate = today.minusDays(1), unitPrice = 10.0),
            )

        val formatted = manager.formatInvoiceData(invoices, today)

        assertEquals(listOf(1, 2), formatted.map { it.invoiceId })
        assertEquals(listOf(-1, 2), formatted.map { it.remainingDays })
        assertEquals(listOf(10.0, 20.0), formatted.map { it.amount })
        assertEquals("December 31 2026", formatted.first().dueDate)
    }

    private fun invoice(
        id: Int,
        dueDate: LocalDate,
        unitPrice: Double,
    ): InvoiceDTO =
        InvoiceDTO(
            id = id,
            invoiceDate = dueDate.minusDays(14),
            dueDate = dueDate,
            vatRate = 0,
            invoiceItems = listOf(InvoiceItemDTO(description = "Item", quantity = 1, unitPrice = unitPrice)),
            currency = "SEK",
            status = "pending",
            recipient = RecipientDTO(id = id, companyName = "Recipient $id"),
        )
}
