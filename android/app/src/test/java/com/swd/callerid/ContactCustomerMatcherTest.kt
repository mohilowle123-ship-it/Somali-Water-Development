package com.swd.callerid

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ContactCustomerMatcherTest {
    @Test
    fun acceptsZoneFirstLabels() {
        val labels = listOf("UJ 45246", "UJ-45246", "UJ_45246", "UJ/45246", "UJ45246")
        labels.forEach { label ->
            assertEquals(label, "45246" to "UJ", ContactCustomerMatcher.parseSqnZone(label))
        }
    }

    @Test
    fun acceptsSqnFirstLabelsAndLegacyZones() {
        val cases = mapOf(
            "45246 UJ" to ("45246" to "UJ"),
            "45246/UJ" to ("45246" to "UJ"),
            "10536/G36" to ("10536" to "G36"),
            "G36/10536" to ("10536" to "G36"),
            "D2/9288" to ("9288" to "D2"),
            "9288/D2" to ("9288" to "D2")
        )
        cases.forEach { (label, expected) ->
            assertEquals(label, expected, ContactCustomerMatcher.parseSqnZone(label))
        }
    }

    @Test
    fun acceptsExplicitZoneAndSqnFields() {
        assertEquals(
            "Zone UJ SQN 45246",
            "45246" to "UJ",
            ContactCustomerMatcher.parseSqnZone("Zone UJ SQN 45246")
        )
        assertEquals(
            "SQN:45246 Zone:UJ",
            "45246" to "UJ",
            ContactCustomerMatcher.parseSqnZone("SQN:45246 Zone:UJ")
        )
    }

    @Test
    fun ignoresLabelsWithoutAnExactZoneAndSqnPair() {
        assertNull(ContactCustomerMatcher.parseSqnZone("Xasan Macmiil"))
        assertNull(ContactCustomerMatcher.parseSqnZone("45246"))
        assertNull(ContactCustomerMatcher.parseSqnZone("UJ"))
    }
}
