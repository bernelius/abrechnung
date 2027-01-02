package com.bernelius.abrechnung.terminal

import com.bernelius.abrechnung.models.Validator
import com.bernelius.abrechnung.terminalConfig
import com.bernelius.abrechnung.utils.Outcome
import com.bernelius.abrechnung.utils.renderLogo
import com.bernelius.abrechnung.utils.validateInput
import com.github.ajalt.mordant.rendering.TextAlign
import com.github.ajalt.mordant.rendering.TextStyle
import com.github.ajalt.mordant.rendering.Widget
import com.github.ajalt.mordant.table.GridBuilder
import com.github.ajalt.mordant.widgets.Text
import com.bernelius.abrechnung.theme.Theme as th

data class StyledMenuOption(
    val key: String,
    val style: TextStyle,
    val value: String,
)

data class UnstyledMenuOption(
    val key: String,
    val value: String,
)

inline fun navigationLoop(block: LoopScope.() -> Unit) {
    val scope = LoopScope()
    while (scope.running) {
        block(scope)
    }
}

class LoopScope(
    var running: Boolean = true,
) {
    fun exit() {
        running = false
    }
}

internal fun highlightKeyInText(
    style: TextStyle?,
    key: String,
    text: String,
    ignoreCase: Boolean = true,
): String {
    val comparisonKey = key.uppercase()
    val s = style ?: th.norm
    val out = StringBuilder()
    for (i in text.indices) {
        val l = text[i]
        if (l.toString().equals(comparisonKey, ignoreCase = ignoreCase)) {
            val styledChar = s(l.toString().uppercase())
            out.append(styledChar + text.substring(i + 1))
            break
        } else {
            out.append(l)
        }
    }
    return out.toString()
}

fun gridNavigationHelp(includeFilter: Boolean = false): String =
    buildString {
        append(th.primary("↑/↓ "))
        append("or ")
        append(th.primary("j/k "))
        append("to navigate; ")
        append(th.success("Enter "))
        append("to choose; ")
        if (includeFilter) {
            append(th.secondary("/ "))
            append("to filter; ")
        }
        append(th.error("q/Esc "))
        append("to exit to previous menu.")
    }

fun GridBuilder.stdMenuRow(
    key: String,
    text: String,
    style: TextStyle = th.primary,
    overrideCapitalization: Boolean = false,
) {
    val highlightStyle = if (terminalConfig.outerHotkeys) null else style
    val styledText =
        highlightKeyInText(highlightStyle, key, text, !overrideCapitalization)
    return row {
        // fallback: if styledText is unchanged from text the key does not exist in the text.
        if (terminalConfig.outerHotkeys || styledText == text) {
            cell(style("$key)")) { align = TextAlign.RIGHT }
        }
        cell(styledText)
    }
}

fun exitToMainMenu(
    writer: Writer,
    reader: InputReader,
    message: String,
    logoText: String? = null,
    logoFont: String? = null,
) = exitToMainMenu(writer, reader, Text(message), logoText, logoFont)

fun exitToMainMenu(
    writer: Writer,
    reader: InputReader,
    message: Widget?,
    logoText: String? = null,
    logoFont: String? = null,
) {
    val scene = MordantScene(writer)
    if (logoText != null) {
        scene.addRow(renderLogo(logoText, fontName = logoFont ?: th.secondaryFont))
    }
    if (message != null) {
        scene.addRow(message)
    }
    scene.addRow(PRESS_ENTER_MAIN_MENU)
    scene.display()
    reader.waitForEnter()
    return
}

fun validationLoop(
    message: String,
    prefill: String,
    reader: InputReader,
    scene: Scene,
    onSuccess: (String) -> Unit = {},
    vararg validators: Validator,
    maskInput: Boolean = false,
    inputModifier: ((String) -> String)? = null,
): String =
    validationLoop(
        message = Text(th.dim(message)),
        prefill = prefill,
        reader = reader,
        scene = scene,
        onSuccess = onSuccess,
        *validators,
        maskInput = maskInput,
        inputModifier = inputModifier,
    )

fun validationLoop(
    message: Widget,
    prefill: String,
    reader: InputReader,
    scene: Scene,
    onSuccess: (String) -> Unit = {},
    vararg validators: Validator,
    maskInput: Boolean = false,
    inputModifier: ((String) -> String)? = null,
): String {
    scene.addRow(message)
    var pos = scene.display()
    var result: Outcome? = null
    do {
        if (result is Outcome.Error) {
            scene.addRow(th.error(result.message))
            pos = scene.display()
            scene.removeLast()
        }
        var input = reader.readAndCenter(prefill = prefill, pos = pos, mask = maskInput)
        if (inputModifier != null) {
            input = inputModifier(input)
        }
        result = validateInput(input, *validators)
    } while (result is Outcome.Error)
    val value = (result as Outcome.Success).value
    // Remove the prompt
    scene.removeLast()
    // usually, we replace the grid with a new one
    onSuccess(value)
    scene.display()
    return value
}
