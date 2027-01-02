package com.bernelius.abrechnung.terminal

import com.bernelius.abrechnung.ExitSignal
import com.bernelius.abrechnung.PDF.invoiceToPDF
import com.bernelius.abrechnung.config.ConfigManager
import com.bernelius.abrechnung.config.InvoiceConfig
import com.bernelius.abrechnung.config.loadLanguage
import com.bernelius.abrechnung.dateprovider.DateProvider
import com.bernelius.abrechnung.dateprovider.ofPattern
import com.bernelius.abrechnung.mail.sendMail
import com.bernelius.abrechnung.models.DatePattern
import com.bernelius.abrechnung.models.EmailUserDTO
import com.bernelius.abrechnung.models.InvoiceInputDTO
import com.bernelius.abrechnung.models.InvoiceItemDTO
import com.bernelius.abrechnung.models.RecipientDTO
import com.bernelius.abrechnung.models.VatDateConfigDTO
import com.bernelius.abrechnung.repository.Repository
import com.bernelius.abrechnung.terminalConfig
import com.bernelius.abrechnung.utils.Outcome
import com.bernelius.abrechnung.utils.getOutputDir
import com.bernelius.abrechnung.utils.renderLogo
import com.github.ajalt.mordant.rendering.BorderType
import com.github.ajalt.mordant.rendering.TextAlign
import com.github.ajalt.mordant.rendering.TextStyle
import com.github.ajalt.mordant.rendering.Whitespace
import com.github.ajalt.mordant.rendering.Widget
import com.github.ajalt.mordant.table.Borders
import com.github.ajalt.mordant.table.ColumnWidth
import com.github.ajalt.mordant.table.grid
import com.github.ajalt.mordant.table.table
import com.github.ajalt.mordant.widgets.Padding
import com.github.ajalt.mordant.widgets.Panel
import com.github.ajalt.mordant.widgets.Text
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.time.LocalDate
import kotlin.math.max
import kotlin.math.min
import com.bernelius.abrechnung.theme.Theme as th

class InvoiceCreator(
    private val writer: Writer,
    private val reader: InputReader,
    private val dateProvider: DateProvider,
    private val appScope: CoroutineScope,
    private val mainScene: Scene = MordantScene(writer),
    private val config: InvoiceConfig = ConfigManager.loadConfig().invoiceConfig,
    private val datePattern: DatePattern = ConfigManager.loadLanguage(config.language).datePattern,
    private val today: LocalDate = dateProvider.today(),
) {
    var invoiceItem = InvoiceItemDTO()
    val invoiceItemList = mutableListOf(invoiceItem)

    fun createVatGrid(
        vatDateConfig: VatDateConfigDTO,
        padding: Boolean = true,
    ): Widget {
        val resolved = vatDateConfig.resolve(today)
        return grid {
            column(0) {
                width = ColumnWidth(priority = 2, width = 15)
                align = TextAlign.RIGHT
            }
            column(1) {
                width = ColumnWidth(priority = 1, width = 15)
                align = TextAlign.LEFT
            }
            if (padding) row()
            row {
                cell("VAT rate:")
                cell("${resolved.vatRate}%")
            }
            row {
                cell("Invoice date:")
                cell("${resolved.invoiceDate.format(ofPattern(datePattern))}")
            }
            row {
                cell("Due date:")
                cell("${resolved.dueDate.format(ofPattern(datePattern))}")
            }
            if (padding) row()
        }
    }

    fun changeDueDateOffset(
        vatDateConfig: VatDateConfigDTO,
        idx: Int,
    ) {
        validationLoop(
            message = "What is the due date offset? (in days)",
            prefill = "",
            reader = reader,
            scene = mainScene,
            onSuccess = { newValue ->
                vatDateConfig.dueDateOffset =
                    if (newValue.isBlank()) {
                        config.dueDateOffset.toLong()
                    } else {
                        newValue.toLong()
                    }

                mainScene.replaceRow(
                    idx,
                    createVatGrid(
                        vatDateConfig,
                    ),
                )
            },
            *VatDateConfigDTO.dueDateOffsetValidators,
        )
    }

    fun changeInvoiceDateOffset(
        vatDateConfig: VatDateConfigDTO,
        idx: Int,
    ) {
        validationLoop(
            message = "What is the invoice date offset? (in days)",
            prefill = "",
            reader = reader,
            scene = mainScene,
            onSuccess = { newValue ->
                vatDateConfig.invoiceDateOffset =
                    if (newValue.isBlank()) {
                        0
                    } else {
                        newValue.toLong()
                    }
                mainScene.replaceRow(
                    idx,
                    createVatGrid(
                        vatDateConfig,
                    ),
                )
            },
            *VatDateConfigDTO.invoiceDateOffsetValidators,
        )
    }

    fun changeVatRate(
        vatDateConfig: VatDateConfigDTO,
        idx: Int,
    ) {
        validationLoop(
            message = "What is the VAT rate? (in percent)",
            prefill = "",
            reader = reader,
            scene = mainScene,
            onSuccess = { newValue ->
                vatDateConfig.vatRate =
                    if (newValue.isBlank()) {
                        0
                    } else {
                        newValue.toInt()
                    }
                mainScene.replaceRow(
                    idx,
                    createVatGrid(
                        vatDateConfig,
                    ),
                )
            },
            *VatDateConfigDTO.vatRateValidators,
            inputModifier = { it.removeSuffix("%") },
        )
    }

    fun editDefaults(vatDateConfig: VatDateConfigDTO): VatDateConfigDTO {
        val idx =
            mainScene.addRow(
                createVatGrid(
                    vatDateConfig,
                ),
            )

        navigationLoop {
            changeVatRate(vatDateConfig, idx)
            changeInvoiceDateOffset(vatDateConfig, idx)
            changeDueDateOffset(vatDateConfig, idx)

            mainScene.replaceRow(
                idx,
                Panel(
                    createVatGrid(
                        vatDateConfig,
                        padding = false,
                    ),
                    bottomTitle = isCorrectYesNo,
                    bottomTitleAlign = TextAlign.RIGHT,
                    borderStyle = th.secondary,
                ),
            )
            mainScene.display()
            val choice = reader.getKeyIn("y", "n")
            when (choice) {
                "y" -> {
                    mainScene.removeLast()
                    exit()
                }

                "n" -> {
                    mainScene.replaceRow(
                        idx,
                        createVatGrid(
                            vatDateConfig,
                        ),
                    )
                }
            }
        }
        return vatDateConfig
    }

    fun changeQuantity(
        idx: Int,
        gridGenerator: InvoiceGridGenerator,
        invoiceItem: InvoiceItemDTO,
    ) {
        gridGenerator.selectedField = InvoiceItemDTO.InvoiceItemField.QUANTITY
        mainScene.replaceRow(idx, gridGenerator.table.widget)
        validationLoop(
            message = "What is the quantity of units?",
            prefill = "",
            reader = reader,
            scene = mainScene,
            onSuccess = { newValue ->
                invoiceItem.quantity = newValue.toInt()
                mainScene.replaceRow(
                    idx,
                    gridGenerator.table.widget,
                )
            },
            *InvoiceItemDTO.quantityValidators,
        )
    }

    fun changeUnitPrice(
        idx: Int,
        gridGenerator: InvoiceGridGenerator,
        invoiceItem: InvoiceItemDTO,
    ) {
        gridGenerator.selectedField = InvoiceItemDTO.InvoiceItemField.UNIT_PRICE
        mainScene.replaceRow(idx, gridGenerator.table.widget)
        validationLoop(
            message = "What is the unit price of the invoice item? In ${config.currency}",
            prefill = "",
            reader = reader,
            scene = mainScene,
            onSuccess = { newValue ->
                invoiceItem.unitPrice = newValue.toDouble()
                mainScene.replaceRow(
                    idx,
                    gridGenerator.table.widget,
                )
            },
            *InvoiceItemDTO.unitPriceValidators,
        )
    }

    fun changeDescription(
        idx: Int,
        gridGenerator: InvoiceGridGenerator,
        invoiceItem: InvoiceItemDTO,
    ) {
        gridGenerator.selectedField = InvoiceItemDTO.InvoiceItemField.DESCRIPTION
        mainScene.replaceRow(idx, gridGenerator.table.widget)
        validationLoop(
            message = "Description of invoice item:",
            prefill = invoiceItem.description,
            reader = reader,
            scene = mainScene,
            onSuccess = { newValue ->
                invoiceItem.description = newValue
                mainScene.replaceRow(
                    idx,
                    gridGenerator.table.widget,
                )
            },
            *InvoiceItemDTO.descriptionValidators,
        )
    }

    fun addDiscount(
        idx: Int,
        gridGenerator: InvoiceGridGenerator,
        invoiceItem: InvoiceItemDTO,
    ) {
        gridGenerator.selectedField = InvoiceItemDTO.InvoiceItemField.DISCOUNT
        mainScene.replaceRow(idx, gridGenerator.table.widget)
        validationLoop(
            message = "What is the discount? (in percent)",
            prefill = "",
            reader = reader,
            scene = mainScene,
            onSuccess = { newValue ->
                invoiceItem.discount = newValue.toInt()
                mainScene.replaceRow(
                    idx,
                    gridGenerator.table.widget,
                )
            },
            *InvoiceItemDTO.discountValidators,
        )
    }

    suspend fun generateInvoice() {
        val allRecipients =
            writer.withLoading({ Repository.findAllRecipientsSortFrequency() }, message = "fetching details")
        if (allRecipients.isEmpty()) {
            return exitToMainMenu(writer, reader, "No recipients registered yet.")
        }
        val logo = renderLogo("Abrechnung!", th.tertiary, th.primaryFont)
        mainScene.addRow(logo)
        val recipient = chooseRecipient(allRecipients, writer, reader, mainScene)

        val vatDateConfig = VatDateConfigDTO(config.vatRate, 0, config.dueDateOffset.toLong())
        val invoice =
            InvoiceInputDTO(
                invoiceDate = today.plusDays(vatDateConfig.invoiceDateOffset),
                dueDate = today.plusDays(vatDateConfig.dueDateOffset),
                vatRate = config.vatRate,
                currency = config.currency,
                invoiceItems = invoiceItemList,
                recipient = recipient,
            )

        val recipientLine = "To: ${recipient.companyName}"
        mainScene.addRow(recipientLine)

        mainScene.addRow(
            Panel(
                createVatGrid(
                    vatDateConfig,
                    padding = false,
                ),
                bottomTitle = isCorrectYesNo,
                bottomTitleAlign = TextAlign.RIGHT,
                borderStyle = th.secondary,
            ),
        )

        mainScene.display()

        val choice = reader.getKeyIn("y", "n")
        mainScene.removeLast(2)
        when (choice) {
            "y" -> {}

            "n" -> {
                editDefaults(vatDateConfig)
                invoice.vatRate = vatDateConfig.vatRate
                invoice.invoiceDate = today.plusDays(vatDateConfig.invoiceDateOffset)
                invoice.dueDate = invoice.invoiceDate.plusDays(vatDateConfig.dueDateOffset)
            }
        }
        mainScene.addRow(recipientLine)
        val gridGen =
            InvoiceGridGenerator(invoice, invoiceItemList, maxHeight = writer.t.size.height, currency = config.currency)
        val gridRowIdx = mainScene.addRow(gridGen.table.widget)

        changeDescription(gridRowIdx, gridGen, invoiceItem)
        changeUnitPrice(gridRowIdx, gridGen, invoiceItem)
        changeQuantity(gridRowIdx, gridGen, invoiceItem)

        navigationLoop {
            invoiceItem = invoiceItemList[invoice.currentInvoiceIdx]
            val actions: Map<String, suspend () -> Unit> =
                mapOf(
                    "s" to {
                        exit()
                    },
                    "a" to {
                        invoiceItemList.add(++invoice.currentInvoiceIdx, InvoiceItemDTO())
                        invoiceItem = invoice.invoiceItems[invoice.currentInvoiceIdx]
                        mainScene.replaceRow(gridRowIdx, gridGen.table.widget)
                        changeDescription(gridRowIdx, gridGen, invoiceItem)
                        changeUnitPrice(gridRowIdx, gridGen, invoiceItem)
                        changeQuantity(gridRowIdx, gridGen, invoiceItem)
                    },
                    "d" to {
                        addDiscount(gridRowIdx, gridGen, invoiceItem)
                    },
                    "x" to {
                        writer.printOverlay(
                            Panel(
                                areYouSureYesNo,
                                padding = Padding(1, 2, 1, 2),
                                borderStyle = th.error,
                            ),
                        )
                        val ans = reader.getKeyIn("y", "n", "Escape")
                        if (ans == "y") {
                            invoiceItemList.removeAt(invoice.currentInvoiceIdx)
                            if (invoice.invoiceItems.isEmpty()) {
                                exitToMainMenu(
                                    writer,
                                    reader,
                                    logoText = "INHALTSLOS",
                                    message = "You have deleted your last invoice item.",
                                )
                                exit()
                            }
                            if (invoice.currentInvoiceIdx > invoice.invoiceItems.lastIndex) {
                                invoice.currentInvoiceIdx = invoice.invoiceItems.lastIndex
                            } else {
                                invoice.currentInvoiceIdx = max(invoice.currentInvoiceIdx - 1, 0)
                            }
                        }
                        mainScene.replaceRow(gridRowIdx, gridGen.table.widget)
                    },
                    "e" to {
                        changeDescription(gridRowIdx, gridGen, invoiceItem)
                        changeUnitPrice(gridRowIdx, gridGen, invoiceItem)
                        changeQuantity(gridRowIdx, gridGen, invoiceItem)
                    },
                    "ArrowDown" to {
                        invoice.currentInvoiceIdx = min(invoice.currentInvoiceIdx + 1, invoice.invoiceItems.lastIndex)
                        mainScene.replaceRow(gridRowIdx, gridGen.table.widget)
                    },
                    "j" to {
                        invoice.currentInvoiceIdx = min(invoice.currentInvoiceIdx + 1, invoice.invoiceItems.lastIndex)
                        mainScene.replaceRow(gridRowIdx, gridGen.table.widget)
                    },
                    "ArrowUp" to {
                        invoice.currentInvoiceIdx = max(invoice.currentInvoiceIdx - 1, 0)
                        mainScene.replaceRow(gridRowIdx, gridGen.table.widget)
                    },
                    "k" to {
                        invoice.currentInvoiceIdx = max(invoice.currentInvoiceIdx - 1, 0)
                        mainScene.replaceRow(gridRowIdx, gridGen.table.widget)
                    },
                    "q" to { throw ExitSignal() },
                )

            val explanations =
                grid {
                    stdMenuRow("s", "Save/send the invoice.")
                    stdMenuRow("a", "add another item.")
                    stdMenuRow("e", "edit item.", th.secondary)
                    stdMenuRow("d", "add/change Discount.", th.secondary, overrideCapitalization = true)
                    if (invoice.invoiceItems.size > 1) stdMenuRow("x", "delete item.", th.error)
                    stdMenuRow("q", "quit to main menu", th.error)
                }

            gridGen.apply {
                borderTheme = th.secondary
                selectedField = InvoiceItemDTO.InvoiceItemField.NONE
            }
            mainScene.replaceRow(gridRowIdx, gridGen.table.widget)
            mainScene.addRow()
            mainScene.addRow(explanations)
            mainScene.display()
            val choice = reader.getKeyIn(actions.keys)
            gridGen.borderTheme = th.dim
            mainScene.removeLast(2)
            if (invoiceItem !in invoice.invoiceItems) {
                invoice.invoiceItems = invoice.invoiceItems.plus(invoiceItem)
                invoice.currentInvoiceIdx++
            }

            actions[choice]!!.invoke()
        }
        if (invoice.invoiceItems.isEmpty()) return
        mainScene.clear()
        mainScene.display()
        val completeInvoice =
            try {
                writer.withLoading({
                    Repository.saveInvoice(invoice).let { Repository.findInvoiceById(it) }
                }, message = "saving invoice", scene = mainScene)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                return exitToMainMenu(writer, reader, Text(th.error("${e.message}")))
            }
        if (completeInvoice == null) {
            return exitToMainMenu(
                writer,
                reader,
                Text(th.error("FATAL: Could not save invoice. Aborting creation.")),
            )
        }

        val safeName =
            "invoice_${completeInvoice.id}_${completeInvoice.recipient.companyName}"
                .lowercase()
                .replace(Regex("""[^a-z0-9._-]+"""), "_")

        val outputPath =
            getOutputDir()
                .resolve("$safeName.pdf")
                .toString()

        val me = writer.withLoading({ Repository.getUserConfig() }, message = "resolving identity")
        val result = invoiceToPDF(outputPath, me, completeInvoice)
        if (result is Outcome.Error) {
            appScope.launch { Repository.deleteInvoice(completeInvoice.id) }
            return exitToMainMenu(writer, reader, th.error("ERROR: ${result.message}\nInvoice deleted from db."))
        } else {
            val port = me.smtpPort // compiler complaining about var smart cast
            val smtpUser = if (me.smtpUser.isNullOrBlank()) me.email else me.smtpUser!!
            if (me.smtpHost != null && port != null && me.emailPassword != null) {
                val emailUser =
                    EmailUserDTO(smtpUser, me.emailPassword.toString(), me.smtpHost.toString(), port.toInt())
                mainScene.display()
                val result =
                    writer.withLoading({
                        sendMail(
                            emailUser,
                            outputPath,
                            recipient,
                            "Invoice for ${completeInvoice.recipient.companyName}",
                            "",
                        )
                    }, "sending invoice to ${recipient.email}")
                if (result is Outcome.Error) {
                    return exitToMainMenu(
                        writer,
                        reader,
                        th.error("ERROR: ${result.message}\nPlease send invoice manually."),
                    )
                }
                return exitToMainMenu(
                    writer,
                    reader,
                    th.success("Invoice successfully sent to ${recipient.email}."),
                )
            }
            return exitToMainMenu(writer, reader, th.success("Invoice output to $outputPath."))
        }
    }

    class InvoiceGridGenerator(
        val invoice: InvoiceInputDTO,
        content: MutableList<InvoiceItemDTO>,
        maxHeight: Int,
        val currency: String,
    ) : GridGenerator<InvoiceItemDTO>(content = content, maxHeight = maxHeight) {
        var selectedField: InvoiceItemDTO.InvoiceItemField = InvoiceItemDTO.InvoiceItemField.DESCRIPTION

        fun selectedInvoiceItem(): InvoiceItemDTO = content[invoice.currentInvoiceIdx]

        var borderTheme: TextStyle = th.dim

        fun discountExists(): Boolean {
            for (item in content) {
                if (item.discount > 0) return true
            }
            return false
        }

        fun addItem(item: InvoiceItemDTO) {
            content.add(item)
        }

        fun String.withSelectionDot(selected: Boolean): String = (this + if (selected) " " + th.primary("•") else "").trim()

        fun String.withArrow(
            now: Boolean,
            selectedIdx: Int,
            currentIdx: Int,
            size: Int,
        ): String {
            // leaving this here as a no-op if it turns out users need some hints to understand how to navigate
            // it feels too noisy with this on
            // if (!now) return this
            // if (selectedIdx == currentIdx) return this
            // if (currentIdx == 0) return this + th.dim(th.secondary("↑"))
            // if (currentIdx == size - 1) return this + th.dim(th.secondary("↓"))
            return this
        }

        override fun createTables(chunks: List<List<InvoiceItemDTO>>): List<Table> {
            val tables = mutableListOf<Table>()

            for ((chunkIndex, chunk) in chunks.withIndex()) {
                val items = chunk.map { it }
                val placeholderRows = placeholderCount(chunks, chunkIndex)

                val discount = discountExists() || selectedField == InvoiceItemDTO.InvoiceItemField.DISCOUNT
                val pageTitle = if (chunks.size > 1) Text("Page [${tables.size + 1}/${chunks.size}]") else Text("")
                var length = 0
                var cellCount = 0
                val t =
                    table {
                        borderStyle = borderTheme
                        borderType = BorderType.ROUNDED
                        cellBorders = Borders.ALL
                        // Row Selector
                        column(cellCount++) {
                            width = ColumnWidth(1)
                            align = TextAlign.LEFT
                            cellBorders = Borders.NONE
                        }
                        // Description
                        column(cellCount++) {
                            width = ColumnWidth(1)
                            align = TextAlign.LEFT
                        }
                        // Price
                        column(cellCount++) {
                            width = ColumnWidth(1)
                            align = TextAlign.LEFT
                        }
                        // Quantity
                        column(cellCount++) {
                            width = ColumnWidth(1)
                            align = TextAlign.LEFT
                        }
                        // Discount
                        if (discount) {
                            column(cellCount++) {
                                width = ColumnWidth(1)
                                align = TextAlign.LEFT
                            }
                        }
                        // Total
                        column(cellCount++) {
                            width = ColumnWidth(1)
                            align = TextAlign.LEFT
                        }
                        // Extra invisible column to compensate for the selector column offset
                        column(cellCount++) {
                            width = ColumnWidth(1)
                            align = TextAlign.LEFT
                            cellBorders = Borders.NONE
                        }
                        header {
                            row {
                                length++
                                cell("")
                                cell(th.dim("Description"))
                                cell(th.dim("Price ($currency)"))
                                cell(th.dim("Qty"))
                                if (discount) {
                                    cell(th.dim("Discount"))
                                }
                                cell(th.dim("Total"))
                                cell("")
                            }
                        }

                        body {
                            items.forEachIndexed { idx, item ->
                                val last = item == items.last()
                                row {
                                    length++
                                    val borders = if (last) Borders.RIGHT else Borders.BOTTOM_RIGHT
                                    val descriptionCellContent = item.description
                                    val unitPriceCellContent = if (item.unitPrice > 0) item.unitPrice.toString() else ""
                                    val quantityCellContent = if (item.quantity > 0) item.quantity.toString() else ""
                                    val discountCellContent = if (item.discount > 0) "${item.discount}%" else ""
                                    val totalCellContent = if (item.total > 0) item.total.toString() else ""
                                    cell(
                                        ""
                                            .withSelectionDot(
                                                selectedField == InvoiceItemDTO.InvoiceItemField.NONE &&
                                                    invoice.currentInvoiceIdx == idx,
                                            ).withArrow(
                                                selectedField == InvoiceItemDTO.InvoiceItemField.NONE,
                                                invoice.currentInvoiceIdx,
                                                idx,
                                                invoice.invoiceItems.size,
                                            ),
                                    )
                                    cell(
                                        descriptionCellContent.withSelectionDot(
                                            selectedField == InvoiceItemDTO.InvoiceItemField.DESCRIPTION &&
                                                invoice.currentInvoiceIdx == idx,
                                        ),
                                    )
                                    cell(
                                        unitPriceCellContent.withSelectionDot(
                                            selectedField == InvoiceItemDTO.InvoiceItemField.UNIT_PRICE &&
                                                invoice.currentInvoiceIdx == idx,
                                        ),
                                    )
                                    cell(
                                        quantityCellContent.withSelectionDot(
                                            selectedField == InvoiceItemDTO.InvoiceItemField.QUANTITY &&
                                                invoice.currentInvoiceIdx == idx,
                                        ),
                                    )
                                    if (discount) {
                                        cell(
                                            discountCellContent.withSelectionDot(
                                                selectedField == InvoiceItemDTO.InvoiceItemField.DISCOUNT &&
                                                    invoice.currentInvoiceIdx == idx,
                                            ),
                                        )
                                    }
                                    cell(totalCellContent)
                                    cell("")
                                }
                            }
                            repeat(placeholderRows) {
                                row {
                                    length++
                                    cell("")
                                    cell("")
                                    cell("")
                                    cell("")
                                    if (discount) {
                                        cell("")
                                    }
                                    cell("")
                                    cell("")
                                }
                            }
                        }
                    }
                length *= ROW_HEIGHT
                tables.add(Table(widget = t, length))
            }
            return tables
        }

        companion object {
            private const val ROW_HEIGHT = 2
        }
    }
}
