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
import com.bernelius.abrechnung.theme.Theme as th

fun createKeybinds(allRecipients: List<RecipientDTO>): Array<String> {
    allRecipients.forEachIndexed { index, recipient ->
        recipient.keybind = mapIntToHotkey(index)
    }
    return allRecipients.map { it.keybind!! }.toTypedArray()
}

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
    private val gridGen =
        InvoiceGridGenerator(mutableListOf(invoiceItem), maxHeight = writer.t.size.height, currency = config.currency)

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
            inputModifier = { it.removeSuffix("%") }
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
        invoiceItem: InvoiceItemDTO,
    ) {
        validationLoop(
            message = "What is the quantity of units?",
            prefill = "",
            reader = reader,
            scene = mainScene,
            onSuccess = { newValue ->
                invoiceItem.quantity = newValue.toInt()
                gridGen.refresh()
                mainScene.replaceRow(
                    idx, gridGen.table.widget
                )
            },
            *InvoiceItemDTO.quantityValidators,
        )
    }

    fun changeUnitPrice(
        idx: Int,
        // invoice: InvoiceInputDTO,
        invoiceItem: InvoiceItemDTO,
    ) {
        validationLoop(
            message = "What is the unit price of the invoice item? In ${config.currency}",
            prefill = "",
            reader = reader,
            scene = mainScene,
            onSuccess = { newValue ->
                invoiceItem.unitPrice = newValue.toDouble()
                gridGen.refresh()
                mainScene.replaceRow(
                    idx, gridGen.table.widget
                )
            },
            *InvoiceItemDTO.unitPriceValidators,
        )
    }

    fun changeDescription(
        idx: Int,
        // invoice: InvoiceInputDTO,
        invoiceItem: InvoiceItemDTO,
    ) {
        validationLoop(
            message = "Description of invoice item:",
            prefill = invoiceItem.description,
            reader = reader,
            scene = mainScene,
            onSuccess = { newValue ->
                invoiceItem.description = newValue
                gridGen.refresh()
                mainScene.replaceRow(
                    idx, gridGen.table.widget
                )
            },
            *InvoiceItemDTO.descriptionValidators,
        )
    }

    fun addDiscount(
        idx: Int,
        // invoice: InvoiceInputDTO,
        invoiceItem: InvoiceItemDTO,
    ) {
        validationLoop(
            message = "What is the discount? (in percent)",
            prefill = "",
            reader = reader,
            scene = mainScene,
            onSuccess = { newValue ->
                invoiceItem.discount = newValue.toInt()
                gridGen.refresh()
                mainScene.replaceRow(
                    idx, gridGen.table.widget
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
        val allRecipientKeybinds = createKeybinds(allRecipients)

        val logo = renderLogo("Abrechnung!", th.tertiary, th.primaryFont)
        val logoHeight = logo.count { it == '\n' }
        mainScene.addRow(logo)
        mainScene.addRow(recipientChoiceGrid(allRecipients))
        mainScene.addRow()
        mainScene.addRow("Choose your target.")
        mainScene.display()
        mainScene.removeLast(3)
        var choice = reader.getKeyIn(*allRecipientKeybinds)
        val recipient = allRecipients.find { it.keybind == choice } ?: error("FATAL: Could not find recipient")

        val vatDateConfig = VatDateConfigDTO(config.vatRate, 0, config.dueDateOffset.toLong())
        val invoice =
            InvoiceInputDTO(
                invoiceDate = today.plusDays(vatDateConfig.invoiceDateOffset),
                dueDate = today.plusDays(vatDateConfig.dueDateOffset),
                vatRate = config.vatRate,
                currency = config.currency,
                invoiceItems = emptyList(),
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

        choice = reader.getKeyIn("y", "n")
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
        var discountRound = false
        var edit = true

        val idx = mainScene.addRow(gridGen.table.widget)

        navigationLoop {
            val actions: Map<String, suspend () -> Unit> =
                mapOf(
                    "y" to {
                        invoice.invoiceItems = invoice.invoiceItems.plus(invoiceItem)
                        exit()
                    },
                    "m" to {
                        invoice.invoiceItems = invoice.invoiceItems.plus(invoiceItem)
                        invoiceItem = InvoiceItemDTO()
                        gridGen.apply {
                            addItem(invoiceItem)
                            refresh()
                        }
                        mainScene.replaceRow(idx, gridGen.table.widget)
                    },
                    "d" to {
                        discountRound = true
                        edit = false
                    },
                    "n" to { },
                    "ArrowDown" to {
                        gridGen.scrollDown()
                        edit = false
                    },
                    "j" to {
                        gridGen.scrollDown()
                        edit = false
                    },
                    "ArrowUp" to {
                        gridGen.scrollUp()
                        edit = false
                    },
                    "k" to {
                        gridGen.scrollUp()
                        edit = false
                    },
                    "q" to { throw ExitSignal() }
                )

            if (discountRound) {
                addDiscount(idx, invoiceItem)
                discountRound = false
            }
            if (edit) {
                changeDescription(idx, invoiceItem)
                changeUnitPrice(idx, invoiceItem)
                changeQuantity(idx, invoiceItem)
            }
            edit = true


            val explanations =
                Text(
                    """
                    ${th.success("y) ")}Yes, and there are no more items.
                    ${th.success("m) ")}Yes, and add one more item.
                    ${th.info("d) ")}Add a discount.
                    ${th.error("n) ")}No, I made a mistake.
                    ${th.error("q) ")}Quit to main menu.
                    """.trimIndent(),
                    align = TextAlign.LEFT,
                )

            mainScene.addRow(th.secondary("↑"))
            mainScene.addRow(th.secondary("Is this correct?"))
            mainScene.addRow()
            mainScene.addRow(explanations)
            mainScene.display()
            val choice = reader.getKeyIn(actions.keys)
            mainScene.removeLast(4)

            actions[choice]!!.invoke()
        }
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
        content: MutableList<InvoiceItemDTO>,
        maxHeight: Int,
        val currency: String,
        private var borderTheme: TextStyle = th.dim
    ) :
        GridGenerator<InvoiceItemDTO>(content = content, maxHeight = maxHeight) {


        init {
            refresh()
        }

        fun setBorders(theme: TextStyle) {
            borderTheme = theme
        }

        fun discountExists(): Boolean {
            for (item in content) {
                if (item.discount > 0) return true
            }
            return false
        }

        fun addItem(item: InvoiceItemDTO) {
            content.add(item)
        }

        override fun refresh() {
            tableIndex = 0
            tables = createTables(
                createChunks(
                    content, rowHeight = ROW_HEIGHT
                )
            )
        }

        override fun createTables(chunks: List<List<InvoiceItemDTO>>): List<Table> {
            val tables = mutableListOf<Table>()

            for (chunk in chunks) {
                val items = chunk.map { it }

                val discount = discountExists()
                val pageTitle = if (chunks.size > 1) Text("Page [${tables.size + 1}/${chunks.size}]") else Text("")
                var length = 0
                var cellCount = 0
                val pan = Panel(
                    title = pageTitle,
                    titleAlign = TextAlign.RIGHT,
                    borderStyle = borderTheme,
                    content = table {
                        cellBorders = Borders.BOTTOM_RIGHT
                        borderType = BorderType.ROUNDED
                        borderStyle = borderTheme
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
                            cellBorders = Borders.BOTTOM
                        }
                        header {
                            row {
                                cellBorders = Borders.BOTTOM
                                length++
                                cell("Description")
                                cell("Price ($currency)")
                                cell("Qty")
                                if (discount) {
                                    cell("Discount")
                                }
                                cell("Total")
                            }
                        }

                        body {
                            items.forEach { item ->
                                val last = item == items.last()
                                row {
                                    if (last) cellBorders = Borders.RIGHT
                                    length++
                                    cell(item.description)
                                    cell(item.unitPrice)
                                    cell(item.quantity)
                                    if (discount) {
                                        if (item.discount > 0) cell("${item.discount}%")
                                        else cell("")
                                    }
                                    cell(item.total) { if (last) cellBorders = Borders.NONE }
                                }
                            }
                        }
                    }
                )
                length *= ROW_HEIGHT
                tables.add(Table(pan, length))

            }
            return tables
        }

        companion object {
            private const val ROW_HEIGHT = 2
        }
    }
}


// fun invoiceItemTable(
//     existingItems: List<InvoiceItemDTO>,
//     currentItem: InvoiceItemDTO,
//     currency: String,
//     pad: Boolean = true,
//     style: TextStyle? = null,
// ): Widget {
//     val invoiceItems = existingItems.toMutableList()
//     invoiceItems.add(currentItem)
//     var discountExists = false
//     for (item in invoiceItems) {
//         if (item.discount > 0) {
//             discountExists = true
//         }
//     }
//     val descWidth = 40
//
//     return table {
//         cellBorders = Borders.NONE
//         if (style != null) {
//             borderStyle = style
//         }
//         column(0) {
//             width = ColumnWidth.Fixed(descWidth)
//         }
//         column(1) {
//             width = ColumnWidth.Fixed(10)
//         }
//         column(3) {
//             width = ColumnWidth.Fixed(10)
//         }
//         header {
//             if (pad) {
//                 row()
//             }
//             row {
//                 cellBorders = Borders.BOTTOM
//                 cell("Description")
//                 cell("Price")
//                 cell("Qty")
//                 if (discountExists) {
//                     cell("Discount")
//                 }
//                 cell("Total")
//             }
//         }
//         body {
//             invoiceItems.forEach { invoiceItem ->
//                 row {
//                     cellBorders = Borders.RIGHT
//                     cell(Text(invoiceItem.description, whitespace = Whitespace.NORMAL, width = descWidth))
//                     if (invoiceItem.unitPrice > 0) {
//                         cell("$currency ${invoiceItem.unitPrice}")
//                     } else {
//                         cell("")
//                     }
//                     if (invoiceItem.quantity > 0) {
//                         cell("${invoiceItem.quantity}")
//                     } else {
//                         cell("")
//                     }
//                     if (discountExists) {
//                         if (invoiceItem.discount > 0) {
//                             cell("${invoiceItem.discount}%")
//                         } else {
//                             cell("")
//                         }
//                     }
//                     val subtotalContent = if (invoiceItem.subtotal > 0) "$currency ${invoiceItem.subtotal}" else ""
//                     cell(subtotalContent) { cellBorders = Borders.NONE }
//                 }
//             }
//             if (pad) {
//                 row {
//                     cellBorders = Borders.TOP
//                     cell("")
//                     cell("")
//                     cell("")
//                     cell("")
//                     if (discountExists) {
//                         cell("")
//                     }
//                 }
//             }
//         }
//     }
// }
