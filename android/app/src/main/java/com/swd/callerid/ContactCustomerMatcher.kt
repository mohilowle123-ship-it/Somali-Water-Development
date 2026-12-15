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
        val pairs = contactLabels(context, number)
            .mapNotNull(::parseSqnZone)
            .distinct()
        if (pairs.isEmpty()) return emptyList()
        return runCatching {
            val rows = JSONArray(customerJson)
            val matches = linkedMapOf<String, JSONObject>()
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
                val normalizedSqn = normalizeDigits(sqn)
                val normalizedZone = normalizeZone(zone)
                if (pairs.any { it.first == normalizedSqn && it.second == normalizedZone }) {
                    val identity = row.optString("owner_id") + "|" + normalizedSqn + "|" + normalizedZone
                    matches[identity] = row
                }
            }
            matches.values.toList()
        }.getOrElse { emptyList() }
    }

    // A number may be saved more than once in Google/phone contacts. Read every
    // matching contact label instead of trusting only the first PhoneLookup row.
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
        // Normalize Arabic/other decimal digits before applying ASCII digit patterns.
        val normalized = normalizeLabelDigits(label)
        val zone = Regex("(?i)\\bzone\\s*[:=#-]?\\s*([A-Z]{1,3}\\d{0,3})\\b")
            .find(normalized)?.groupValues?.get(1)
        val sqn = Regex("(?i)\\bsqn\\s*[:=#-]?\\s*(\\d{4,8})\\b")
            .find(normalized)?.groupValues?.get(1)
        if (zone != null && sqn != null) {
            return Pair(normalizeDigits(sqn), normalizeZone(zone))
        }

        // Prefer a SQN-first pair where the zone follows a clear separator:
        // 10536/G36, 9288-D2, 45246\\UJ.
        val sqnFirst = Regex("(?i)(?<!\\d)(\\d{4,8})[\\s/_\\\\|,:;#-]+([A-Z]{1,3}\\d{0,3})(?![A-Z0-9])")
            .find(normalized)
        if (sqnFirst != null) {
            return Pair(
                normalizeDigits(sqnFirst.groupValues[1]),
                normalizeZone(sqnFirst.groupValues[2])
            )
        }

        // Zone-first examples: D2/9288 and UJ 45246. Require an uppercase
        // zone token for whitespace-only separation so a person's name such
        // as "Ali 10536/G36" cannot be mistaken for a zone.
        val zoneFirst = Regex("(?<![A-Z0-9])([A-Z]{1,3}\\d{0,3})([\\s/_\\\\|,:;#-]+)(\\d{4,8})(?!\\d)")
            .find(normalized)
        if (zoneFirst != null) {
            val separator = zoneFirst.groupValues[2]
            val zoneToken = zoneFirst.groupValues[1]
            if (separator.any { !it.isWhitespace() } || zoneToken == zoneToken.uppercase()) {
                return Pair(
                    normalizeDigits(zoneFirst.groupValues[3]),
                    normalizeZone(zoneToken)
                )
            }
        }
        return null
    }

    private fun firstNonBlank(vararg values: String): String =
        values.firstOrNull { it.isNotBlank() }?.trim().orEmpty()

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
