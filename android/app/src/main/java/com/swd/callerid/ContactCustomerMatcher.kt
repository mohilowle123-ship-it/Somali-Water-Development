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
        val pair = contactPair(context, number) ?: return emptyList()
        return runCatching {
            val rows = JSONArray(customerJson)
            val matches = mutableListOf<JSONObject>()
            for (i in 0 until rows.length()) {
                val row = rows.optJSONObject(i) ?: continue
                if (isAdminDuplicateImport(row)) continue
                val data = row.optJSONObject("customer_data") ?: JSONObject()
                val sqn = row.optString("sqn").ifBlank {
                    data.optString("SQN", data.optString("sqn"))
                }
                // The normalized table column is authoritative; customer_data is
                // retained as a compatibility fallback for older cached records.
                val zone = row.optString("zone").trim().ifBlank {
                    sequenceOf("zone", "Zone", "ZONE", "zoneName")
                        .map { data.optString(it).trim() }
                        .firstOrNull { it.isNotBlank() }.orEmpty()
                }
                if (normalizeDigits(sqn) == pair.first && normalizeZone(zone) == pair.second) {
                    matches.add(row)
                }
            }
            // Do not expose financial details when the same SQN + Zone pair
            // resolves to multiple owners/records. Ambiguous identity is ignored.
            if (matches.size == 1) matches else emptyList()
        }.getOrElse { emptyList() }
    }

    private fun contactPair(context: Context, number: String): Pair<String, String>? = runCatching {
        if (number.isBlank()) return@runCatching null
        val uri = Uri.withAppendedPath(
            ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
            Uri.encode(number)
        )
        val labels = mutableSetOf<Pair<String, String>>()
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
                    val label = cursor.getString(column)?.trim().orEmpty()
                    parseSqnZone(label)?.let { labels.add(it) }
                }
            }
        }
        // Multiple contact cards for one number are acceptable only when they
        // agree on the exact same normalized Zone + SQN pair.
        labels.singleOrNull()
    }.getOrNull()

    /**
     * Extract (normalized SQN, normalized Zone) from a saved contact label.
     * Accepts UJ 45246, UJ-45246, UJ_45246, UJ/45246, UJ45246,
     * 45246 UJ, 45246/UJ, 10536/G36, 9288/D2 and explicit field labels.
     */
    internal fun parseSqnZone(label: String): Pair<String, String>? {
        val explicitZone = Regex("(?i)\\bzone\\s*[:=#-]?\\s*([A-Z]{1,3}\\d{0,3})\\b")
            .find(label)?.groupValues?.get(1)
        val explicitSqn = Regex("(?i)\\bsqn\\s*[:=#-]?\\s*(\\d{4,8})\\b")
            .find(label)?.groupValues?.get(1)
        if (explicitZone != null && explicitSqn != null) {
            return Pair(normalizeDigits(explicitSqn), normalizeZone(explicitZone))
        }

        // Compact UJ45246 has no separator: keep the zone letters separate
        // from the trailing SQN digits instead of greedily consuming digits
        // into a numeric zone suffix.
        val compactZoneFirst = Regex("(?i)(?<![A-Z0-9])([A-Z]{1,3})(\\d{4,8})(?!\\d)")
            .find(label)
        if (compactZoneFirst != null) {
            return Pair(
                normalizeDigits(compactZoneFirst.groupValues[2]),
                normalizeZone(compactZoneFirst.groupValues[1])
            )
        }

        val separators = "[\\s/_\\\\|,:;#-]*"
        val zoneFirst = Regex("(?i)(?<![A-Z0-9])([A-Z]{1,3}\\d{0,3})$separators(\\d{4,8})(?!\\d)")
            .find(label)
        if (zoneFirst != null) {
            return Pair(
                normalizeDigits(zoneFirst.groupValues[2]),
                normalizeZone(zoneFirst.groupValues[1])
            )
        }

        val sqnFirst = Regex("(?i)(?<!\\d)(\\d{4,8})$separators([A-Z]{1,3}\\d{0,3})(?![A-Z0-9])")
            .find(label)
        if (sqnFirst != null) {
            return Pair(
                normalizeDigits(sqnFirst.groupValues[1]),
                normalizeZone(sqnFirst.groupValues[2])
            )
        }
        return null
    }

    private fun isAdminDuplicateImport(row: JSONObject): Boolean {
        if (row.optString("owner_id") != ADMIN_OWNER) return false
        val data = row.optJSONObject("customer_data") ?: return false
        return data.optString("generationImportSource") == IMPORT_SOURCE &&
            data.optString("generationImportedAt") == IMPORTED_AT
    }

    private fun normalizeDigits(value: String): String = value.filter(Char::isDigit).trimStart('0')
    private fun normalizeZone(value: String): String = value.uppercase().filter(Char::isLetterOrDigit)
}
