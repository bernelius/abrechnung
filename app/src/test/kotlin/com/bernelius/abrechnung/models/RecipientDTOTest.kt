package com.bernelius.abrechnung.models

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class RecipientDTOTest {
    @Test
    fun `blank orgNumber is normalized during construction`() {
        assertNull(RecipientDTO(_orgNumber = "").orgNumber)
        assertNull(RecipientDTO(_orgNumber = " \t\n").orgNumber)
    }

    @Test
    fun `blank orgNumber is normalized on assignment`() {
        val recipient = RecipientDTO(_orgNumber = "123456789")

        recipient.orgNumber = " \t\n"

        assertNull(recipient.orgNumber)
    }

    @Test
    fun `copy retains assigned orgNumber`() {
        val recipient = RecipientDTO()
        recipient.orgNumber = "123456789"

        assertEquals("123456789", recipient.copy().orgNumber)
    }
}
