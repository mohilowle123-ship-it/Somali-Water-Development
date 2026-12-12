package com.swd.callerid

import android.telecom.Call
import android.app.role.RoleManager
import android.telecom.CallScreeningService
import android.content.Context
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Notification
import android.os.Build
import android.net.Uri
import android.provider.ContactsContract
import android.content.pm.PackageManager
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

class IncomingCallService : CallScreeningService() {
    private data class ContactIdentity(val name: String?, val sqn: String?, val zone: String?, val ambiguous: Boolean = false)

    override fun onScreenCall(details: Call.Details) {
        val number = details.handle?.schemeSpecificPart.orEmpty()
        val incoming = details.callDirection == Call.Details.DIRECTION_INCOMING
        // Caller ID is strictly for incoming calls. Never show a screen or balance
        // when this app's user is placing an outgoing call.
        if (!incoming) return
        respondToCall(details, CallResponse.Builder().setDisallowCall(false).setRejectCall(false)
            .setSkipCallLog(false).setSkipNotification(false).build())
        if (number.isBlank()) return
        // When selected as the system dialer, the InCallService owns the call UI.
        // Suppress the older full-screen Caller ID notification to avoid duplicate screens.
        if (getSystemService(RoleManager::class.java)?.isRoleHeld(RoleManager.ROLE_DIALER) == true) return

        val prefs = getSharedPreferences("swd", Context.MODE_PRIVATE)
        val customers = prefs.getString("customers_json", "[]") ?: "[]"
        val identity = findContactIdentity(number)
        val hasExactContactIdentity = !identity?.sqn.isNullOrBlank() &&
            !identity?.zone.isNullOrBlank() && identity?.ambiguous != true
        // Primary match: the exact SQN + Zone saved in the contact label/custom fields.
        // Phone fallback is used only when the contact has no usable SQN + Zone.
        // Conflicting contact identifiers are never bypassed with a phone-number guess.
        val matches = when {
            identity?.ambiguous == true -> emptyList()
            hasExactContactIdentity -> findCustomersBySqnZone(customers, identity!!.sqn!!, identity!!.zone!!)
            else -> findCustomersByPhone(customers, number)
        }
        // Stay silent for unknown, ambiguous, or non-unique customers.
        if (matches.size != 1) return

        val channelId = "swd_calls"
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(
            NotificationChannel(channelId, "SWD wicitaannada", NotificationManager.IMPORTANCE_HIGH))

        val direction = if (incoming) "MACMIILKA AYAA KU SOO WACAYA" else "ADIGA AYAAD MACMIILKA WACAYSAA"
        var balanceDisplay: String? = null
        val title: String
        val body: String
        when {
            identity?.ambiguous == true -> {
                title = identity.name ?: "Contact-yo is khilaafsan"
                body = "Tel: " + number + "\nSQN/Zone kala duwan ayaa laga helay Contacts-ka. Xogta lacagta lama muujinayo."
            }
            identity?.sqn.isNullOrBlank() || identity?.zone.isNullOrBlank() -> {
                title = identity?.name ?: "Macmiil lama aqoonsan"
                body = "Macmiilka ayaa ku soo wacaya\nTel: " + number + "\nSQN ama Zone lagama helin Contact-ka. Magaca iyo lambarka app-ka looma adeegsan aqoonsi ahaan. Xogta lacagta lama muujinayo."
            }
            matches.size == 1 -> {
                val customer = matches.first()
                val data = customer.optJSONObject("customer_data") ?: JSONObject()
                val sqn = customer.optString("sqn").ifBlank { firstText(data, "SQN", "sqn") ?: identity!!.sqn!! }
                val zone = firstText(data, "zone", "Zone", "zone_name", "Zone Name") ?: identity!!.zone!!
                val ownerId = customer.optString("owner_id")
                title = firstText(data, "name", "Name") ?: identity.name ?: "Macmiil"
                val latestBillHistory = data.optJSONArray("billHistory")
                var latestBill: JSONObject? = null
                if (latestBillHistory != null) {
                    for (i in latestBillHistory.length() - 1 downTo 0) {
                        val candidate = latestBillHistory.optJSONObject(i) ?: continue
                        if (!candidate.optBoolean("cancelled", false)) {
                            latestBill = candidate
                            break
                        }
                    }
                }
                val generationStart = (latestBill?.optString("date") ?: "")
                    .ifBlank { data.optString("adTime") }.take(10)
                val oldReading = firstText(data, "ah", "AH")
                val newReading = firstText(data, "ad", "AD")
                val difference = firstText(data, "difference", "Difference")
                    ?.toDoubleOrNull()
                    ?: ((newReading?.toDoubleOrNull() ?: 0.0) - (oldReading?.toDoubleOrNull() ?: 0.0))
                        .coerceAtLeast(0.0)
                val latestCharge = firstText(data, "lastGenerationCharge")
                    ?.toDoubleOrNull()
                    ?: firstText(latestBill ?: JSONObject(), "billed", "amount")?.toDoubleOrNull()
                    ?: moneyNumber(difference * 1.70)
                val paidLedger = sumActivePayments(
                    prefs.getString("payments_json", "[]") ?: "[]", ownerId, sqn, generationStart
                ) ?: 0.0
                val legacyPayments = data.optJSONArray("payments")
                var legacyPaid = 0.0
                if (legacyPayments != null) {
                    for (i in 0 until legacyPayments.length()) {
                        val payment = legacyPayments.optJSONObject(i) ?: continue
                        if (payment.optBoolean("cancelled", false) || payment.optString("ledgerId").isNotBlank()) continue
                        val paymentDate = firstText(payment, "date", "payment_date", "createdAt")?.take(10) ?: ""
                        if (generationStart.isNotBlank() && paymentDate.isNotBlank() && paymentDate < generationStart) continue
                        legacyPaid += payment.optDouble("amount", 0.0)
                    }
                }
                val paid = paidLedger + legacyPaid
                val previousBalance = firstText(data, "HH", "hhAdjustment", "hh")
                    ?.toDoubleOrNull()
                    ?: firstText(data, "lastGenerationPreviousBalance")?.toDoubleOrNull()
                    ?: ((firstText(data, "balance", "WG", "Balance")?.toDoubleOrNull() ?: 0.0)
                        - latestCharge + paid)
                val totalDue = moneyNumber(previousBalance + latestCharge)
                val remaining = moneyNumber(totalDue - paid)
                val billed = String.format(Locale.US, "%.2f", latestCharge)
                val paidText = String.format(Locale.US, "%.2f", paid)
                val previousText = String.format(Locale.US, "%.2f", previousBalance)
                val totalText = String.format(Locale.US, "%.2f", totalDue)
                val remainingText = String.format(Locale.US, "%.2f", remaining)
                balanceDisplay = "$ " + remainingText
                body = buildString {
                    append("Tel: " + number + "\nSQN: " + sqn + " • Zone: " + zone + "\n")
                    if (oldReading != null) append("Akhris hore (AH): " + oldReading + "\n")
                    if (newReading != null) append("Akhris dambe (AD): " + newReading + "\n")
                    append("Lacag cusub: $ " + billed + " • La bixiyey: $ " + paidText + "\n")
                    append("Haraa hore (HH): $ " + previousText + "\n")
                    append("Wadarta (HH + Lacag cusub): $ " + totalText + "\n")
                    append("Haraaga hadda: $ " + remainingText)
                }
            }
            matches.size > 1 -> {
                title = identity?.name ?: "Aqoonsi aan gaar ahayn"
                body = "Tel: " + number + "\nSQN: " + identity?.sqn + " • Zone: " + identity?.zone +
                    "\nDiiwaanno badan ayaa leh SQN iyo Zone-kan. Lacagaha lama muujinayo."
            }
            else -> {
                title = identity?.name ?: "Macmiil lama helin"
                body = "Tel: " + number + "\nSQN: " + (identity?.sqn ?: "—") + " • Zone: " + (identity?.zone ?: "—") +
                    "\nSQN iyo Zone-kan lagama helin SOM WATER APP. Lacagaha lama muujinayo."
            }
        }

        val detailIntent = android.content.Intent(this, IncomingCallActivity::class.java).apply {
            flags = android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("caller_title", title)
            putExtra("caller_details", body)
            putExtra("caller_balance", balanceDisplay)
            putExtra("caller_direction", direction)
        }
        val requestCode = (number + direction).hashCode()
        val pending = android.app.PendingIntent.getActivity(this, requestCode, detailIntent,
            android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE)
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, channelId) else Notification.Builder(this)
        builder.setSmallIcon(android.R.drawable.sym_call_incoming)
            .setCategory(Notification.CATEGORY_CALL).setPriority(Notification.PRIORITY_MAX)
            .setContentTitle(title).setContentText(direction + " • " + body.replace('\n', ' '))
            .setStyle(Notification.BigTextStyle().bigText(direction + "\n" + body))
            .setContentIntent(pending).setFullScreenIntent(pending, true).setAutoCancel(true)
        manager.notify(requestCode, builder.build())
    }

    // Google/Gmail-synced contacts are exposed through Android's Contacts provider.
    // Read all contact data fields because SQN/Zone may be in name, company, notes, or custom fields.
    private fun findContactIdentity(number: String): ContactIdentity? = runCatching {
        if (checkSelfPermission(android.Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED)
            return@runCatching null

        val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
        val contacts = linkedMapOf<Long, String?>()
        contentResolver.query(uri,
            arrayOf(ContactsContract.PhoneLookup.CONTACT_ID, ContactsContract.PhoneLookup.DISPLAY_NAME),
            null, null, null)?.use { cursor ->
            val idColumn = cursor.getColumnIndex(ContactsContract.PhoneLookup.CONTACT_ID)
            val nameColumn = cursor.getColumnIndex(ContactsContract.PhoneLookup.DISPLAY_NAME)
            while (cursor.moveToNext()) {
                if (idColumn >= 0) {
                    contacts[cursor.getLong(idColumn)] =
                        if (nameColumn >= 0) cursor.getString(nameColumn) else null
                }
            }
        }
        if (contacts.isEmpty()) return@runCatching null

        val pairs = linkedSetOf<Pair<String, String>>()
        var displayName: String? = contacts.values.firstOrNull { !it.isNullOrBlank() }
        val sqnPattern = Regex("(?i)\\bSQN\\s*[:#=\\-]?\\s*([A-Z0-9][A-Z0-9._/\\-]*)")
        val zonePattern = Regex("(?i)\\b(?:ZONE|ZN)\\s*[:#=\\-]?\\s*([A-Z0-9][A-Z0-9._/\\-]*)")
        val labelNames = setOf("SQN", "ZONE", "ZN")
        val phoneDigits = number.filter(Char::isDigit)

        for ((contactId, name) in contacts) {
            val contactSqns = linkedSetOf<String>()
            val contactZones = linkedSetOf<String>()

            fun parseText(value: String) {
                sqnPattern.findAll(value).forEach { contactSqns.add(it.groupValues[1].trim()) }
                zonePattern.findAll(value).forEach { contactZones.add(it.groupValues[1].trim()) }
            }

            if (!name.isNullOrBlank()) {
                parseText(name)
                // SWD Contacts convention used for all customers:
                // "ZONE ~ SQN Customer Name" (example: "L32 ~ 29488 Milkille").
                // Read the two identifiers from the contact title, never from the
                // app's saved phone number or the person's display name.
                val titleIdentity = parseSwContactTitle(name)
                if (titleIdentity != null) {
                    contactZones.add(titleIdentity.first)
                    contactSqns.add(titleIdentity.second)
                }
            }

            val columns = arrayOf(
                ContactsContract.Data.MIMETYPE,
                ContactsContract.Data.DATA1, ContactsContract.Data.DATA2, ContactsContract.Data.DATA3,
                ContactsContract.Data.DATA4, ContactsContract.Data.DATA5, ContactsContract.Data.DATA6,
                ContactsContract.Data.DATA7, ContactsContract.Data.DATA8, ContactsContract.Data.DATA9,
                ContactsContract.Data.DATA10, ContactsContract.Data.DATA11, ContactsContract.Data.DATA12,
                ContactsContract.Data.DATA13, ContactsContract.Data.DATA14, ContactsContract.Data.DATA15
            )
            contentResolver.query(ContactsContract.Data.CONTENT_URI, columns,
                ContactsContract.Data.CONTACT_ID + "=?", arrayOf(contactId.toString()), null)?.use { cursor ->
                while (cursor.moveToNext()) {
                    val values = (1 until cursor.columnCount).mapNotNull { index ->
                        cursor.getString(index)?.trim()?.takeIf { it.isNotBlank() }
                    }
                    // Parse explicit text such as "SQN: 29488" or "Zone L32" field by field.
                    // Do not flatten unrelated contact rows: that can pair a label with the
                    // wrong value from the next row.
                    values.forEach(::parseText)

                    // Google Contacts custom fields commonly store the value in DATA1 and
                    // the custom label (for example SQN or Zone) in DATA3. Support either
                    // ordering and other DATA columns without assuming the contact's name.
                    val labels = values.mapIndexedNotNull { index, value ->
                        val label = value.uppercase(Locale.ROOT).trim().trimEnd(':', '#', '=')
                        if (label in labelNames) index to label else null
                    }
                    for ((labelIndex, label) in labels) {
                        val candidates = values.withIndex()
                            .filter { (index, value) ->
                                index != labelIndex &&
                                    value.uppercase(Locale.ROOT).trim().trimEnd(':', '#', '=') !in labelNames &&
                                    value.filter(Char::isDigit) != phoneDigits &&
                                    value.any(Char::isLetterOrDigit)
                            }
                            .sortedBy { (index, _) -> if (index == 0) 0 else index + 1 }
                        val candidate = candidates.firstOrNull()?.value?.trim()
                        if (!candidate.isNullOrBlank()) {
                            if (label == "SQN") contactSqns.add(candidate)
                            else contactZones.add(candidate)
                        }
                    }
                }
            }

            if (contactSqns.size > 1 || contactZones.size > 1)
                return@runCatching ContactIdentity(displayName, null, null, true)
            if (contactSqns.size == 1 && contactZones.size == 1)
                pairs.add(Pair(contactSqns.first(), contactZones.first()))
        }

        if (pairs.size > 1) return@runCatching ContactIdentity(displayName, null, null, true)
        val pair = pairs.firstOrNull()
        ContactIdentity(displayName, pair?.first, pair?.second)
    }.getOrNull()

    // Parse common customer-title conventions used in Android/Google Contacts:
    // "L32 ~ 29488 Milkille", "D2/9288", "D2 - 9288 Xasan", "D2 9288",
    // and reverse orders "10536/G36" (SQN/Zone) and "9270 L30" (SQN Zone).
    // The patterns are anchored so arbitrary names or phone digits cannot become IDs.
    // The customer name after the identifiers is optional; Zone + SQN are the only identifiers.
    private fun parseSwContactTitle(value: String): Pair<String, String>? {
        // Some collectors save contacts as SQN/Zone rather than Zone/SQN.
        // Convert that form to the same (zone, sqn) pair used by the matcher.
        val sqnZonePattern = Regex(
            "^\\s*(\\d+)\\s*/\\s*([A-Z][A-Z0-9._-]*)(?:\\s+.+?)?\\s*$",
            RegexOption.IGNORE_CASE
        )
        val sqnZoneMatch = sqnZonePattern.matchEntire(value)
        if (sqnZoneMatch != null) {
            val sqn = sqnZoneMatch.groupValues[1].trim()
            val zone = sqnZoneMatch.groupValues[2].trim()
            if (zone.isNotBlank() && sqn.isNotBlank()) return zone to sqn
        }

        // Also accept SQN followed by a space and Zone, e.g. "9270 L30".
        val sqnZoneSpacePattern = Regex(
            """^\s*(\d+)\s+([A-Z][A-Z0-9._-]*)(?:\s+.+?)?\s*$""",
            RegexOption.IGNORE_CASE
        )
        val sqnZoneSpaceMatch = sqnZoneSpacePattern.matchEntire(value)
        if (sqnZoneSpaceMatch != null) {
            val sqn = sqnZoneSpaceMatch.groupValues[1].trim()
            val zone = sqnZoneSpaceMatch.groupValues[2].trim()
            if (zone.isNotBlank() && sqn.isNotBlank()) return zone to sqn
        }

        val patterns = listOf(
            Regex("^\\s*([A-Z][A-Z0-9._-]*)\\s*~\\s*(\\d+)(?:\\s+.+?)?\\s*$", RegexOption.IGNORE_CASE),
            Regex("^\\s*([A-Z][A-Z0-9._]*)\\s*/\\s*(\\d+)(?:\\s+.+?)?\\s*$", RegexOption.IGNORE_CASE),
            Regex("^\\s*([A-Z][A-Z0-9._]*)\\s+-\\s+(\\d+)(?:\\s+.+?)?\\s*$", RegexOption.IGNORE_CASE),
            Regex("^\\s*([A-Z][A-Z0-9._-]*)\\s+(\\d+)(?:\\s+.+?)?\\s*$", RegexOption.IGNORE_CASE)
        )
        val match = patterns.firstNotNullOfOrNull { it.matchEntire(value) } ?: return null
        val zone = match.groupValues[1].trim()
        val sqn = match.groupValues[2].trim()
        if (zone.isBlank() || sqn.isBlank()) return null
        return zone to sqn
    }

    private fun parseMoney(value: String): Double? {
        val normalized = value.replace("$", "").replace(",", "").trim()
        return normalized.toDoubleOrNull()
    }

    private fun firstText(data: JSONObject, vararg keys: String): String? {
        for (key in keys) {
            if (data.isNull(key)) continue
            val value = data.optString(key).trim()
            if (value.isNotEmpty() && value != "null") return value
        }
        return null
    }

    // Use the app's authenticated, RLS-filtered customer cache only.
    // Normalize Somalia local (0...) and international (+252...) formats before matching.
    private fun normalizePhone(value: String): String {
        val digits = value.filter(Char::isDigit)
        return when {
            digits.startsWith("252") -> digits.drop(3).trimStart('0')
            digits.startsWith("0") -> digits.drop(1)
            else -> digits
        }
    }

    // Phone fallback is deliberately unique-only. If two customers (including customers
    // visible to an Admin across collectors) share a number, return both and stay silent.
    private fun findCustomersByPhone(json: String, phone: String): List<JSONObject> = runCatching {
        val wanted = normalizePhone(phone)
        if (wanted.isBlank()) return@runCatching emptyList()
        val arr = JSONArray(json)
        val result = mutableListOf<JSONObject>()
        for (i in 0 until arr.length()) {
            val row = arr.optJSONObject(i) ?: continue
            val data = row.optJSONObject("customer_data") ?: JSONObject()
            val candidates = listOf("tel", "phone", "mobile", "phoneNumber", "telephone")
                .mapNotNull { key -> firstText(data, key) }
            if (candidates.any { normalizePhone(it) == wanted }) result.add(row)
        }
        result
    }.getOrElse { emptyList() }

    // SQN + Zone from the phone contact are the primary customer matching keys.
    private fun findCustomersBySqnZone(json: String, contactSqn: String, contactZone: String): List<JSONObject> = runCatching {
        val arr = JSONArray(json)
        val result = mutableListOf<JSONObject>()
        for (i in 0 until arr.length()) {
            val row = arr.optJSONObject(i) ?: continue
            val data = row.optJSONObject("customer_data") ?: JSONObject()
            val sqn = row.optString("sqn").ifBlank { firstText(data, "SQN", "sqn") ?: "" }
            val zone = firstText(data, "zone", "Zone", "zone_name", "Zone Name") ?: ""
            if (normalizeSqn(sqn) == normalizeSqn(contactSqn) && normalizeZone(zone) == normalizeZone(contactZone)) result.add(row)
        }
        result
    }.getOrElse { emptyList() }

    private fun hasUniqueOwnerSqn(json: String, ownerId: String, sqn: String): Boolean = runCatching {
        if (ownerId.isBlank()) return@runCatching false
        val arr = JSONArray(json)
        var count = 0
        for (i in 0 until arr.length()) {
            val row = arr.optJSONObject(i) ?: continue
            val data = row.optJSONObject("customer_data") ?: JSONObject()
            val rowSqn = row.optString("sqn").ifBlank { firstText(data, "SQN", "sqn") ?: "" }
            if (row.optString("owner_id") == ownerId && normalizeSqn(rowSqn) == normalizeSqn(sqn)) count++
        }
        count == 1
    }.getOrDefault(false)

    private fun sumActivePayments(json: String, ownerId: String, sqn: String, generationStart: String): Double? = runCatching {
        if (ownerId.isBlank()) return@runCatching null
        val arr = JSONArray(json)
        var total = 0.0
        var found = false
        for (i in 0 until arr.length()) {
            val row = arr.optJSONObject(i) ?: continue
            if (row.optString("customer_owner_id") != ownerId ||
                normalizeSqn(row.optString("customer_sqn")) != normalizeSqn(sqn) ||
                row.optBoolean("cancelled", false)) continue
            val paymentDate = firstText(row, "payment_date", "created_at")?.take(10) ?: ""
            if (generationStart.isNotBlank() && paymentDate.isNotBlank() && paymentDate < generationStart) continue
            total += row.optDouble("amount", 0.0)
            found = true
        }
        if (found) total else null
    }.getOrNull()

    private fun moneyNumber(value: Double): Double =
        kotlin.math.round((value + 1e-9) * 100.0) / 100.0

    private fun normalizeSqn(value: String): String = value.uppercase(Locale.ROOT).filter(Char::isLetterOrDigit).trimStart('0')
    private fun normalizeZone(value: String): String = value.uppercase(Locale.ROOT).filter(Char::isLetterOrDigit)
    private fun money(value: Double): String = String.format(Locale.US, "%.2f", value)
}