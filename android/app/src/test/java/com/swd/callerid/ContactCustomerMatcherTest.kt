package com.swd.callerid

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ContactCustomerMatcherTest {
    @Test
    fun acceptsZoneFirstContactLabels() {
        val labels = listOf(
            "UJ 45246", "UJ-45246", "UJ_45246", "UJ/45246", "UJ45246",
            "D2 - 9288 Xasan", "g34 10549", "uj 45246", "aly-uj 45246"
        )
        labels.forEach { label ->
            val expected = when {
                label.startsWith("D2") -> "9288" to "D2"
                label.startsWith("g34") -> "10549" to "G34"
                label.equals("uj 45246", ignoreCase = true) -> "45246" to "UJ"
                label.equals("aly-uj 45246", ignoreCase = true) -> "45246" to "ALYUJ"
                else -> "45246" to "UJ"
            }
            assertEquals(label, expected, ContactCustomerMatcher.parseSqnZone(label))
        }
    }

    @Test
    fun acceptsSqnFirstAndLegacyLabels() {
        val cases = mapOf(
            "45246 UJ" to ("45246" to "UJ"),
            "45246/UJ" to ("45246" to "UJ"),
            "10536/G36" to ("10536" to "G36"),
            "Xasan 10536/G36" to ("10536" to "G36"),
            "G36/10536" to ("10536" to "G36"),
            "45246 ALY-UJ" to ("45246" to "ALYUJ"),
            "ALY-UJ ID 45246" to ("45246" to "ALYUJ"),
            "D2/9288" to ("9288" to "D2"),
            "9288/D2" to ("9288" to "D2"),
            "9270 L30" to ("9270" to "L30"),
            "10542 G14" to ("10542" to "G14"),
            "G22 ID 43429" to ("43429" to "G22")
        )
        cases.forEach { (label, expected) ->
            assertEquals(label, expected, ContactCustomerMatcher.parseSqnZone(label))
        }
    }

    @Test
    fun acceptsExplicitFieldsAndNonAsciiDigits() {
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
        assertEquals(
            "UJ with Arabic digits",
            "45246" to "UJ",
            ContactCustomerMatcher.parseSqnZone("UJ ٤٥٢٤٦")
        )
    }

    @Test
    fun fallsBackToOneUniqueSavedCustomerPhoneWhenContactHasNoZoneSqn() {
        val customers = """[
            {"owner_id":"collector-a","sqn":"45246","zone":"UJ","customer_data":{"name":"Customer A","phone":"+252 61 2345678"}},
            {"owner_id":"collector-b","sqn":"9288","zone":"D2","customer_data":{"name":"Customer B","phone":"0619999999"}}
        ]"""
        val matches = ContactCustomerMatcher.findPhoneMatches(customers, "0612345678")
        assertEquals(1, matches.size)
        assertEquals("45246", matches.single().optString("sqn"))
    }

    @Test
    fun doesNotGuessWhenPhoneMatchesMultipleCustomers() {
        val customers = """[
            {"owner_id":"collector-a","sqn":"45246","zone":"UJ","customer_data":{"phone":"+252 61 2345678"}},
            {"owner_id":"collector-b","sqn":"9288","zone":"D2","customer_data":{"phone":"0612345678"}}
        ]"""
        assertEquals(0, ContactCustomerMatcher.findPhoneMatches(customers, "0612345678").size)
    }

    @Test
    fun phoneFallbackIgnoresMalformedDataAndShortNumbers() {
        assertEquals(0, ContactCustomerMatcher.findPhoneMatches("not-json", "0612345678").size)
        assertEquals(0, ContactCustomerMatcher.findPhoneMatches("[]", "12345").size)
    }

    @Test
    fun ignoresLabelsWithoutAZoneAndSqnPair() {
        assertNull(ContactCustomerMatcher.parseSqnZone("Xasan Macmiil"))
        assertNull(ContactCustomerMatcher.parseSqnZone("45246"))
        assertNull(ContactCustomerMatcher.parseSqnZone("UJ"))
    }
}
