package com.swd.callerid

import android.content.Context
import android.provider.ContactsContract
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject

object ContactCustomerMatcher {
    private const val ADMIN_OWNER = "5aac4c2e-666a-4e57-b055-0e0529186480"
    private const val IMPORT_SOURCE = "Generation Details (13).xlsx"
    private const val IMPORTED_AT = "2026-12-12 10:52:03"

    fun findMatches(context: Context, number: String, customerJson: String): List<JSONObject> {
        val pairs = contactLabels(context, number).mapNotNull(::parseSqnZone).distinct()
        // Conflicting saved Zone/SQN labels are unsafe: never guess or fall
        // back to phone matching when the contact cards disagree.
        if (pairs.size > 1) return emptyList()
        // If no contact label contains a usable Zone + SQN pair, use the
        // customer's saved phone field as a conservative fallback. A single
        // exact phone match is required; duplicates remain silent.
        if (pairs.isEmpty()) return findPhoneMatches(customerJson, number)
        val pair = pairs.single()
        return runCatching {
            val rows = JSONArray(customerJson)
            val matches = mutableListOf<JSONObject>()
            for (i in 0 until rows.length()) {
                val row = rows.optJSONObject(i) ?: continue
                if (isAdminDuplicateImport(row)) continue
                val data = row.optJSONObject("customer_data") ?: JSONObject()
                val sqn = firstNonBlank(
                    row.optString("sqn"), row.optString("SQN"),
                    data.optString("SQN"), data.optString("sqn")
                )
                val zone = firstNonBlank(
                    row.optString("zone"), row.optString("Zone"), row.optString("ZONE"),
                    row.optString("zoneName"), row.optString("zone_name"), row.optString("Zone Name"),
                    data.optString("zone"), data.optString("Zone"), data.optString("ZONE"),
                    data.optString("zoneName"), data.optString("zone_name"), data.optString("Zone Name")
                )
                if (normalizeDigits(sqn) == pair.first && normalizeZone(zone) == pair.second) {
                    matches.add(row)
                }
            }
            // Do not choose arbitrarily when the same Zone + SQN belongs to
            // multiple customer rows/owners. This prevents financial-data mixing.
            if (matches.size == 1) matches else emptyList()
        }.getOrElse { emptyList() }
    }

    internal fun findPhoneMatches(customerJson: String, incomingNumber: String): List<JSONObject> {
        val target = normalizePhone(incomingNumber)
        if (target.length < 7) return emptyList()
        return runCatching {
            val rows = JSONArray(customerJson)
            val matches = mutableListOf<JSONObject>()
            for (i in 0 until rows.length()) {
                val row = rows.optJSONObject(i) ?: continue
                if (isAdminDuplicateImport(row)) continue
                val data = row.optJSONObject("customer_data") ?: JSONObject()
                val savedPhone = firstNonBlank(
                    data.optString("tel"), data.optString("phone"), data.optString("mobile"),
                    data.optString("telephone"), data.optString("Tel"), data.optString("Phone"),
                    data.optString("Mobile"), data.optString("Telephone")
                )
                val saved = normalizePhone(savedPhone)
                val same = if (target.length >= 9 && saved.length >= 9) {
                    target.takeLast(9) == saved.takeLast(9)
                } else {
                    target == saved
                }
                if (same) matches.add(row)
            }
            // Never select one arbitrarily when a phone is shared by records.
            if (matches.size == 1) matches else emptyList()
        }.getOrElse { emptyList() }
    }

    // Normalize Somali local (0XXXXXXXXX / XXXXXXXXX) and international
    // (+252XXXXXXXXX) numbers to the same national significant number.
    private fun normalizePhone(value: String): String {
        val digits = value.filter(Char::isDigit).trimStart('0')
        return if (digits.startsWith("252") && digits.length > 9) {
            digits.removePrefix("252")
        } else {
            digits
        }
    }

    // Read every phone-contact label. Duplicate cards are safe only when they
    // agree on the same normalized Zone + SQN pair.
    private fun contactLabels(context: Context, number: String): List<String> = runCatching {
        if (number.isBlank()) return@runCatching emptyList()
        val uri = Uri.withAppendedPath(
            ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
            Uri.encode(number)
        )
        val labels = linkedSetOf<String>()
        context.contentResolver.query(
            uri,
            arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME),
            null,
            null,
            null
        )?.use { cursor ->
            val column = cursor.getColumnIndex(ContactsContract.PhoneLookup.DISPLAY_NAME)
            if (column >= 0) {
                while (cursor.moveToNext()) {
                    cursor.getString(column)?.trim()?.takeIf { it.isNotBlank() }?.let(labels::add)
                }
            }
        }
        labels.toList()
    }.getOrElse { emptyList() }

    internal fun parseSqnZone(label: String): Pair<String, String>? {
        val normalized = normalizeLabelDigits(label)

        // Explicit labels: Zone UJ SQN 45246; SQN:45246 Zone:UJ.
        val explicitZone = Regex("(?i)\\bzone\\s*[:=#-]?\\s*([A-Z]{1,10}(?:-[A-Z]{1,10})?\\d{0,3})\\b")
            .find(normalized)?.groupValues?.get(1)
        val explicitSqn = Regex("(?i)\\b(?:sqn|id)\\s*[:=#-]?\\s*(\\d{4,8})\\b")
            .find(normalized)?.groupValues?.get(1)
        if (explicitZone != null && explicitSqn != null) {
            return Pair(normalizeDigits(explicitSqn), normalizeZone(explicitZone))
        }

        // Legacy contact format: G22 ID 43429 (Zone first, ID is the SQN).
        val zoneId = Regex("(?i)(?<![A-Z0-9])([A-Z]{1,10}(?:-[A-Z]{1,10})?\\d{0,3})\\s+ID\\s*[:=#-]?\\s*(\\d{4,8})(?!\\d)")
            .find(normalized)
        if (zoneId != null) {
            return Pair(normalizeDigits(zoneId.groupValues[2]), normalizeZone(zoneId.groupValues[1]))
        }

        // Compact format UJ45246: the zone is letters and the trailing digits are SQN.
        val compactZoneFirst = Regex("(?i)(?<![A-Z0-9])([A-Z]{1,10}(?:-[A-Z]{1,10})?)(\\d{4,8})(?!\\d)")
            .find(normalized)
        if (compactZoneFirst != null) {
            return Pair(
                normalizeDigits(compactZoneFirst.groupValues[2]),
                normalizeZone(compactZoneFirst.groupValues[1])
            )
        }

        // SQN first: 10536/G36, 9288-D2, 45246 UJ.
        val sqnFirst = Regex("(?i)(?<!\\d)(\\d{4,8})[\\s/_\\\\|,:;#-]+([A-Z]{1,10}(?:-[A-Z]{1,10})?\\d{0,3})(?![A-Z0-9])")
            .find(normalized)
        if (sqnFirst != null) {
            return Pair(
                normalizeDigits(sqnFirst.groupValues[1]),
                normalizeZone(sqnFirst.groupValues[2])
            )
        }

        // Zone first: UJ 45246, D2/9288, g34 10549. A lowercase token is
        // accepted with whitespace only when it contains digits (e.g. g34),
        // avoiding ordinary names such as "Ali 10536/G36".
        val zoneFirst = Regex("(?i)(?<![A-Z0-9])([A-Z]{1,10}(?:-[A-Z]{1,10})?\\d{0,3})([\\s/_\\\\|,:;#-]+)(\\d{4,8})(?!\\d)")
            .find(normalized)
        if (zoneFirst != null) {
            val separator = zoneFirst.groupValues[2]
            val zoneToken = zoneFirst.groupValues[1]
            if (separator.any { !it.isWhitespace() } || zoneToken.isNotBlank()) {
                return Pair(
                    normalizeDigits(zoneFirst.groupValues[3]),
                    normalizeZone(zoneToken)
                )
            }
        }
        return null
    }

    private fun firstNonBlank(vararg values: String): String =
        values.firstOrNull { it.isNotBlank() && !it.equals("null", ignoreCase = true) }?.trim().orEmpty()

    private fun normalizeLabelDigits(value: String): String = buildString {
        value.forEach { ch ->
            val digit = Character.digit(ch, 10)
            append(if (digit >= 0) ('0'.code + digit).toChar() else ch)
        }
    }

    private fun isAdminDuplicateImport(row: JSONObject): Boolean {
        if (row.optString("owner_id") != ADMIN_OWNER) return false
        val data = row.optJSONObject("customer_data") ?: return false
        return data.optString("generationImportSource") == IMPORT_SOURCE &&
            data.optString("generationImportedAt") == IMPORTED_AT
    }

    private fun normalizeDigits(value: String): String = normalizeLabelDigits(value)
        .filter(Char::isDigit).trimStart('0')
    private fun normalizeZone(value: String): String = value.uppercase().filter(Char::isLetterOrDigit)
}
