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
        val label = contactLabel(context, number) ?: return emptyList()
        val pair = parseSqnZone(label) ?: return emptyList()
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
                val zone = data.optString("zone").ifBlank {
                    data.optString("Zone", data.optString("ZONE", data.optString("zoneName")))
                }
                if (normalizeDigits(sqn) == pair.first && normalizeZone(zone) == pair.second) {
                    matches.add(row)
                }
            }
            matches
        }.getOrElse { emptyList() }
    }

    private fun contactLabel(context: Context, number: String): String? = runCatching {
        if (number.isBlank()) return@runCatching null
        val uri = Uri.withAppendedPath(
            ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
            Uri.encode(number)
        )
        context.contentResolver.query(
            uri,
            arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME),
            null,
            null,
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0)?.trim()?.takeIf { it.isNotBlank() } else null
        }
    }.getOrNull()

    /**
     * Reads the SQN/Zone pair from the saved phone-contact label.
     *
     * Supported formats include:
     *   UJ 45246, UJ-45246, UJ_45246
     *   10536/G36 and G36/10536
     *   D2/9288 and 9288/D2
     *
     * The returned pair is always (normalized SQN, normalized Zone).
     */
    internal fun parseSqnZone(label: String): Pair<String, String>? {
        // New preferred format: zone first, followed by a space, hyphen, or underscore.
        // Requiring 4-8 SQN digits avoids mistaking short zone suffixes such as G36 for SQN.
        val zoneFirst = Regex("(?i)(?<![A-Z0-9])([A-Z]{1,3})[\\s_-]+(\\d{4,8})(?!\\d)")
            .find(label)
        if (zoneFirst != null) {
            return Pair(
                normalizeDigits(zoneFirst.groupValues[2]),
                normalizeZone(zoneFirst.groupValues[1])
            )
        }

        // Legacy format: SQN/Zone, e.g. 10536/G36 or 9288/D2.
        val sqnFirst = Regex("(?i)(?<!\\d)(\\d{4,8})\\s*[/\\\\|]\\s*([A-Z]{1,3}\\d{1,4})(?![A-Z0-9])")
            .find(label)
        if (sqnFirst != null) {
            return Pair(
                normalizeDigits(sqnFirst.groupValues[1]),
                normalizeZone(sqnFirst.groupValues[2])
            )
        }

        // Legacy format: Zone/SQN, e.g. G36/10536 or D2/9288.
        val zoneSlashSqn = Regex("(?i)(?<![A-Z0-9])([A-Z]{1,3}\\d{1,4})\\s*[/\\\\|]\\s*(\\d{4,8})(?!\\d)")
            .find(label)
        if (zoneSlashSqn != null) {
            return Pair(
                normalizeDigits(zoneSlashSqn.groupValues[2]),
                normalizeZone(zoneSlashSqn.groupValues[1])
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
