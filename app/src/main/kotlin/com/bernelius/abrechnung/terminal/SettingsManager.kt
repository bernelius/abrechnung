package com.bernelius.abrechnung.terminal

import com.bernelius.abrechnung.ExitSignal
import com.bernelius.abrechnung.config.ConfigManager
import com.bernelius.abrechnung.theme.reloadTheme
import com.bernelius.abrechnung.utils.renderLogo
import com.github.ajalt.mordant.rendering.TextAlign
import com.github.ajalt.mordant.rendering.Widget
import com.github.ajalt.mordant.table.grid
import com.github.ajalt.mordant.table.horizontalLayout
import com.github.ajalt.mordant.widgets.Panel
import com.github.ajalt.mordant.widgets.Text
import com.bernelius.abrechnung.theme.Theme as th

class ThemeGridGenerator(
    themes: Map<String, String>,
    currentTheme: String,
    maxHeight: Int,
) : GridGenerator<Map.Entry<String, String>>(
        content = themes.entries.toMutableList(),
        maxHeight = maxHeight.coerceAtLeast(1),
    ) {
    var selectedIndex = content.indexOfFirst { it.value == currentTheme }.coerceAtLeast(0)
        private set

    init {
        syncTableIndex()
    }

    val widget: Widget
        get() {
            val currentTables = tables
            val currentTable = currentTables[tableIndex].widget
            if (currentTables.size == 1) return currentTable

            return horizontalLayout {
                cell(Text(" "))
                cell(currentTable)
                cell(scrollbar)
            }
        }

    fun selectedTheme(): String? = content.getOrNull(selectedIndex)?.value

    fun selectTheme(theme: String) {
        selectIndex(content.indexOfFirst { it.value == theme })
    }

    fun moveSelectionDown() {
        selectIndex(selectedIndex + 1)
    }

    fun moveSelectionUp() {
        selectIndex(selectedIndex - 1)
    }

    override fun buildTables(): List<Table> {
        val chunks = createChunks(content, rowHeight = ROW_HEIGHT).ifEmpty { listOf(emptyList()) }
        return createTables(chunks)
    }

    override fun createTables(chunks: List<List<Map.Entry<String, String>>>): List<Table> {
        val tables = mutableListOf<Table>()
        var chunkOffset = 0

        for ((chunkIndex, chunk) in chunks.withIndex()) {
            val placeholderRows = placeholderCount(chunks, chunkIndex)
            val panel =
                Panel(
                    grid {
                        chunk.forEachIndexed { index, theme ->
                            val selected = selectedIndex == chunkOffset + index
                            val keyTheme = if (selected) th.success else th.primary
                            val themeNameTheme = if (selected) th.success else th.norm
                            val key = if (selected) " • " else " ${theme.key} "
                            row(keyTheme(key), themeNameTheme(theme.value))
                        }
                        repeat(placeholderRows) {
                            row("", "")
                        }
                    },
                    title = Text(th.secondary("Themes")),
                    bottomTitle = Text(th.error("q ") + "Quit"),
                    bottomTitleAlign = TextAlign.RIGHT,
                )
            tables.add(Table(widget = panel, height = (chunk.size + placeholderRows).coerceAtLeast(1)))
            chunkOffset += chunk.size
        }
        return tables
    }

    private fun selectIndex(index: Int) {
        if (index !in content.indices) return
        selectedIndex = index
        syncTableIndex()
    }

    private fun syncTableIndex() {
        tableIndex = selectedIndex / maxHeight
    }

    companion object {
        private const val ROW_HEIGHT = 1
    }
}

class SettingsManager(
    private val writer: Writer,
    private val reader: InputReader,
    private var configManager: ConfigManager,
) {
    private fun setTheme(theme: String) {
        val config = configManager.loadConfig()
        config.terminalConfig.theme = theme
        configManager.saveConfig(config)
        reloadTheme()
    }

    fun mainMenu() {
        val scene = MordantScene(writer)
        val logo = renderLogo("Systemzwang")
        val logoIdx = scene.addRow(logo)
        var currentTheme = ConfigManager.loadConfig().terminalConfig.theme
        lateinit var gridGenerator: ThemeGridGenerator
        val actions =
            mutableMapOf<String, () -> Unit>(
                "ArrowDown" to { gridGenerator.moveSelectionDown() },
                "j" to { gridGenerator.moveSelectionDown() },
                "ArrowUp" to { gridGenerator.moveSelectionUp() },
                "k" to { gridGenerator.moveSelectionUp() },
                "q" to { throw ExitSignal() },
            )
        val themesWithBinds = getKeybinds(ConfigManager.themes, actions.keys)
        gridGenerator =
            ThemeGridGenerator(
                themes = themesWithBinds,
                currentTheme = currentTheme,
                maxHeight = writer.t.size.height - logo.lines().size - PANEL_BORDER_HEIGHT,
            )
        themesWithBinds.forEach { (key, theme) ->
            actions[key] = { gridGenerator.selectTheme(theme) }
        }
        val panelIdx = scene.addRow()

        navigationLoop {
            scene.replaceRow(logoIdx, renderLogo("Systemzwang"))
            scene.replaceRow(panelIdx, gridGenerator.widget)
            scene.display()
            try {
                val choice = reader.getKeyIn(actions.keys)
                actions.getValue(choice).invoke()
                val newTheme = gridGenerator.selectedTheme()
                if (newTheme != null && newTheme != currentTheme) {
                    try {
                        setTheme(newTheme)
                        currentTheme = newTheme
                    } catch (e: Exception) {
                        gridGenerator.selectTheme(currentTheme)
                        // log.logError(e)
                    }
                }
            } catch (_: ExitSignal) {
                exit()
            }
        }
    }

    companion object {
        private const val PANEL_BORDER_HEIGHT = 2
    }
}
