package com.bernelius.abrechnung.terminal

import com.bernelius.abrechnung.models.InvoiceDTO
import com.bernelius.abrechnung.models.InvoiceItemDTO
import com.bernelius.abrechnung.models.RecipientDTO
import com.github.ajalt.mordant.rendering.AnsiLevel
import com.github.ajalt.mordant.terminal.Terminal
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

class ReportGridGeneratorTest {
    private fun invoice(
        id: Int,
        date: LocalDate,
        amount: Double,
    ) = InvoiceDTO(
        id = id,
        invoiceDate = date,
        dueDate = date.plusDays(14),
        vatRate = 0,
        invoiceItems = listOf(InvoiceItemDTO(quantity = 1, unitPrice = amount)),
        currency = "EUR",
        status = "paid",
        recipient = RecipientDTO(),
    )

    @Test
    fun `last partial chunk is padded to the first chunk height`() {
        val terminal = Terminal(ansiLevel = AnsiLevel.NONE, width = 120)
        val date = LocalDate.of(2026, 1, 1)
        val grid =
            ReportGridGenerator(
                invoices =
                    listOf(
                        invoice(1, date, 10.0),
                        invoice(2, date.plusDays(1), 20.0),
                        invoice(3, date.plusDays(2), 30.0),
                    ),
                maxHeight = 14,
            )
        val firstPage = terminal.render(grid.table.widget)
        val firstHeight = grid.table.height

        grid.scrollDown()
        val lastPage = terminal.render(grid.table.widget)

        assertEquals(firstHeight, grid.table.height)
        assertEquals(firstPage.lines().size, lastPage.lines().size, lastPage)
        assertEquals(3, grid.content.size)
    }

    @Test
    fun `changing period derives new tables and totals and resets the page`() {
        val grid =
            ReportGridGenerator(
                invoices =
                    listOf(
                        invoice(1, LocalDate.of(2025, 12, 1), 5.0),
                        invoice(2, LocalDate.of(2026, 1, 1), 10.0),
                        invoice(3, LocalDate.of(2026, 1, 15), 20.0),
                    ),
                maxHeight = 12,
            )

        grid.zoomToMonth()
        assertEquals(2, grid.tables.size)
        assertEquals(30.0, grid.sumTotal)

        grid.scrollDown()
        assertEquals(1, grid.tableIndex)

        grid.prevPeriod()
        assertEquals(0, grid.tableIndex)
        assertEquals(1, grid.tables.size)
        assertEquals(5.0, grid.sumTotal)
    }
}
