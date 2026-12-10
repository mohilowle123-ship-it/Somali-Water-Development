package com.swd.callerid

import android.telecom.Call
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
    override fun onScreenCall(details: Call.Details) {
        val number = details.handle?.schemeSpecificPart.orEmpty()
        val response = CallResponse.Builder().setDisallowCall(false).setRejectCall(false).setSkipCallLog(false).setSkipNotification(false).build()
        respondToCall(details, response)
        if (number.isBlank()) return

        val prefs = getSharedPreferences("swd", Context.MODE_PRIVATE)
        val customers = prefs.getString("customers_json", "[]") ?: "[]"
        val matches = findCustomersByPhone(customers, number)
        val contactName = findContactName(number)

        val channelId = "swd_calls"
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(NotificationChannel(channelId, "SWD wicitaannada", NotificationManager.IMPORTANCE_HIGH))

        val title: String
        val text: String
        var balanceDisplay: String? = null
        when {
            matches.size == 1 -> {
                val customer = matches.first()
                val data = customer.optJSONObject("customer_data") ?: JSONObject()
                val sqn = customer.optString("sqn").ifBlank { firstText(data, "SQN", "sqn") ?: "—" }
                val name = firstText(data, "name", "Name") ?: contactName ?: "Macmiil"
                val ownerId = customer.optString("owner_id")
                val due = data.optDouble("balance", data.optDouble("WG", 0.0))
                val charge = data.optDouble("invoiceAmount", data.optDouble("billed", 0.0))
                val ledgerPaid = sumActivePayments(prefs.getString("payments_json", "[]") ?: "[]", ownerId, sqn)
                val paid = ledgerPaid ?: data.optDouble("paid", 0.0)
                val zone = firstText(data, "zone", "Zone") ?: "—"
                val address = firstText(data, "address", "Address") ?: "—"
                val previousReading = firstText(data, "ah", "AH")
                val latestReading = firstText(data, "ad", "AD")
                val usage = firstText(data, "difference", "Difference", "m3", "M3")

                title = name
                balanceDisplay = "$ ${money(due)}"
                text = buildString {
                    append("Tel: $number\n")
                    append("SQN: $sqn • Zone: $zone\n")
                    append("Address: $address\n")
                    if (previousReading != null) append("Akhris hore (AH): $previousReading\n")
                    if (latestReading != null) append("Akhris dambe (AD): $latestReading\n")
                    if (usage != null) append("Farqiga akhriska: $usage\n")
                    append("Dalac: $ ${money(charge)} • La bixiyey: $ ${money(paid)}\n")
                    append("Haraaga lagu leeyahay: $ ${money(due)}")
                }
            }
            matches.size > 1 -> {
                val details = matches.take(4).map { row ->
                    val data = row.optJSONObject("customer_data") ?: JSONObject()
                    val sqn = row.optString("sqn").ifBlank { firstText(data, "SQN", "sqn") ?: "—" }
                    val name = firstText(data, "name", "Name") ?: "Macmiil"
                    val zone = firstText(data, "zone", "Zone") ?: "Zone lama hayo"
                    "$name • SQN $sqn • $zone"
                }
                title = contactName ?: "Lambar ay wadaagaan macaamiil"
                text = buildString {
                    append("Tel: $number\n")
                    append("Lambarkan waxaa ku xiran ${matches.size} diiwaan. Hubi SQN/Zone ka hor intaadan dooran macmiilka.\n")
                    append(details.joinToString("\n"))
                    if (matches.size > 4) append("\nIyo ${matches.size - 4} diiwaan oo kale.")
                    append("\nLacagaha si ula kac ah looma muujinayo ilaa macmiilka saxda ah la kala saaro.")
                }
            }
            else -> {
                title = contactName ?: "Macmiil lama aqoonsan"
                text = "Tel: $number\n${if (contactName != null) "Magaca laga helay Contacts-ka telefoonka. " else ""}Macmiilkan lagama helin xogta SOM WATER APP."
            }
        }

        val detailIntent = android.content.Intent(this, IncomingCallActivity::class.java).apply {
            flags = android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("caller_title", title)
            putExtra("caller_details", text)
            putExtra("caller_balance", balanceDisplay)
        }
        val fullScreen = android.app.PendingIntent.getActivity(this, number.hashCode(), detailIntent,
            android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE)
        val notification = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, channelId) else Notification.Builder(this)
        notification.setSmallIcon(android.R.drawable.sym_call_incoming)
            .setCategory(Notification.CATEGORY_CALL)
            .setPriority(Notification.PRIORITY_MAX)
            .setContentTitle(title)
            .setContentText(text.replace('\n', ' '))
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(fullScreen)
            .setFullScreenIntent(fullScreen, true)
            .setAutoCancel(true)
        manager.notify(number.hashCode(), notification.build())
    }

    // Google/Gmail contacts synced to Android are available through the system Contacts provider.
    private fun findContactName(number: String): String? = runCatching {
        if (checkSelfPermission(android.Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return@runCatching null
        val lookupUri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
        contentResolver.query(
            lookupUri,
            arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME),
            null,
            null,
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0)?.takeIf { it.isNotBlank() } else null
        }
    }.getOrNull()

    private fun firstText(data: JSONObject, vararg keys: String): String? {
        for (key in keys) {
            if (data.isNull(key)) continue
            val value = data.optString(key).trim()
            if (value.isNotEmpty() && value != "null") return value
        }
        return null
    }

    // Match incoming numbers against customer phone fields, including records
    // created by other collectors when the signed-in account is a superadmin.
    private fun findCustomersByPhone(json: String, incoming: String): List<JSONObject> = runCatching {
        val target = normalizePhone(incoming)
        if (target.length < 7) return@runCatching emptyList()
        val arr = JSONArray(json)
        val matches = mutableListOf<JSONObject>()
        for (i in 0 until arr.length()) {
            val row = arr.optJSONObject(i) ?: continue
            val data = row.optJSONObject("customer_data") ?: JSONObject()
            val rawPhone = sequenceOf("tel", "phone", "mobile", "telephone", "Tel", "Phone", "Mobile", "Telephone")
                .map { key -> data.optString(key).trim() }
                .firstOrNull { it.isNotBlank() } ?: continue
            val saved = normalizePhone(rawPhone)
            val same = if (target.length >= 9 && saved.length >= 9) target.takeLast(9) == saved.takeLast(9) else target == saved
            if (same) matches.add(row)
        }
        matches
    }.getOrElse { emptyList() }

    private fun normalizePhone(value: String): String = value.filter(Char::isDigit).trimStart('0')

    private fun sumActivePayments(json: String, ownerId: String, sqn: String): Double? = runCatching {
        // Never combine payments from different collectors when owner_id is unavailable.
        if (ownerId.isBlank()) return@runCatching null
        val arr = JSONArray(json)
        var total = 0.0
        var found = false
        for (i in 0 until arr.length()) {
            val row = arr.optJSONObject(i) ?: continue
            val sameOwner = row.optString("customer_owner_id") == ownerId
            if (sameOwner && normalizeSqn(row.optString("customer_sqn")) == normalizeSqn(sqn) && !row.optBoolean("cancelled", false)) {
                total += row.optDouble("amount", 0.0)
                found = true
            }
        }
        if (found) total else null
    }.getOrNull()

    private fun normalizeSqn(value: String): String = value.filter(Char::isDigit).trimStart('0')
    private fun money(value: Double): String = String.format(Locale.US, "%.2f", value)
}
