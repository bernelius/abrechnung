package com.bernelius.abrechnung.terminal

fun <T> getKeybinds(
    items: List<T>,
    disabledKeys: Set<String>,
): Map<String, T> {
    val keybinds = (('a'..'z') + ('1'..'9') + '0').map(Char::toString)
    val availableKeybinds = keybinds.filterNot { it in disabledKeys }
    require(items.size <= availableKeybinds.size) {
        "Cannot assign ${items.size} items to ${availableKeybinds.size} available keybinds."
    }

    return items.mapIndexed { index, item -> availableKeybinds[index] to item }.toMap()
}
