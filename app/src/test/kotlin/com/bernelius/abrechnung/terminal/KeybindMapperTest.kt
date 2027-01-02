package com.bernelius.abrechnung.terminal

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

class KeybindMapperTest {
    @Test
    fun `assigns sequential keybinds in item order`() {
        val result = getKeybinds(listOf("first", "second", "third"), disabledKeys = emptySet())

        assertEquals(listOf("a", "b", "c"), result.keys.toList())
        assertEquals(listOf("first", "second", "third"), result.values.toList())
    }

    @Test
    fun `skips every disabled key without changing earlier bindings`() {
        val items = (1..16).map { "theme$it" }
        val result =
            getKeybinds(
                items,
                disabledKeys = setOf("ArrowDown", "ArrowUp", "j", "k", "q"),
            )

        assertEquals(
            listOf("a", "b", "c", "d", "e", "f", "g", "h", "i", "l", "m", "n", "o", "p", "r", "s"),
            result.keys.toList(),
        )
        assertEquals("theme10", result["l"])
        assertEquals("theme15", result["r"])
        assertFalse("j" in result)
        assertFalse("k" in result)
        assertFalse("q" in result)
    }

    @Test
    fun `rejects more items than available keybinds`() {
        assertFailsWith<IllegalArgumentException> {
            getKeybinds((1..34).toList(), disabledKeys = setOf("j", "k", "q"))
        }
    }
}
