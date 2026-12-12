package com.swd.callerid

import android.telecom.Call
import android.telecom.CallScreeningService
import android.content.Context
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Notification
import android.os.Build
import android.app.role.RoleManager
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

class IncomingCallService : CallScreeningService() {
    override fun onScreenCall(details: Call.Details) {
        val number = details.handle?.schemeSpecificPart.orEmpty()
        val response = CallResponse.Builder().setDisallowCall(false).setRejectCall(false).setSkipCallLog(false).setSkipNotification(false).build()
        respondToCall(details, response)
        if (number.isBlank()) return
        if (Build.VERSION.SDK_INT >= 29) {
            val roles = getSystemService(RoleManager::class.java)
            if (roles != null && roles.isRoleHeld(RoleManager.ROLE_DIALER)) return
        }

        val prefs = getSharedPreferences("swd", Context.MODE_PRIVATE)
        val customers = prefs.getString("customers_json", "[]") ?: "[]"
        val matches = ContactCustomerMatcher.findMatches(this, number, customers)
        if (matches.isEmpty()) return

        val channelId = "swd_calls"
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(NotificationChannel(channelId, "SWD wicitaannada", NotificationManager.IMPORTANCE_HIGH))

        val title: String
        val text: String
        if (matches.size == 1) {
            val customer = matches.first()
            val data = customer.optJSONObject("customer_data") ?: JSONObject()
            val sqn = customer.optString("sqn").ifBlank { data.optString("SQN", data.optString("sqn")) }
            val name = data.optString("name", data.optString("Name", "Macmiil")).ifBlank { "Macmiil" }
            val ownerId = customer.optString("owner_id")
            // "billed" is the real charged amount in customer_data.
            // invoiceAmount is only a calculated/import reference and may differ.
            val charge = data.optDouble("billed", data.optDouble("invoiceAmount", data.optDouble("charge", 0.0)))
            val ledgerPaid = sumActivePayments(prefs.getString("payments_json", "[]") ?: "[]", ownerId, sqn)
            val paid = if (ledgerPaid != null) ledgerPaid else data.optDouble("paid", 0.0)
            val zone = data.optString("zone", data.optString("Zone", data.optString("ZONE")))
            val reading = sequenceOf("ad", "lastReading", "last_reading", "reading")
                .map { key -> data.optString(key).trim() }
                .firstOrNull { it.isNotBlank() }.orEmpty()
            title = name
            val details = mutableListOf("Tel: $number", "SQN: $sqn")
            if (zone.isNotBlank()) details.add("Zone: $zone")
            if (reading.isNotBlank()) details.add("Akhris: $reading")
            details.add("La dalacay: $ ${money(charge)}")
            details.add("La bixiyey: $ ${money(paid)}")
            text = details.joinToString(" • ")
        } else {
            val sqns = matches.map { row ->
                val data = row.optJSONObject("customer_data") ?: JSONObject()
                row.optString("sqn").ifBlank { data.optString("SQN", data.optString("sqn")) }
            }.filter { it.isNotBlank() }.distinct().joinToString(" / ")
            val names = matches.map { row ->
                val data = row.optJSONObject("customer_data") ?: JSONObject()
                data.optString("name", data.optString("Name", "Macmiil")).ifBlank { "Macmiil" }
            }.distinct().take(3).joinToString(" / ")
            title = if (names.isBlank()) "Macmiil (lambar wadaag ah)" else names
            text = "Tel: $number • SQN: $sqns • Diiwaanno badan ayaa lambarkan wadaaga; hubi Zone-ka."
        }

        val detailIntent = android.content.Intent(this, IncomingCallActivity::class.java).apply {
            flags = android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("caller_title", title)
            putExtra("caller_details", text)
        }
        val fullScreen = android.app.PendingIntent.getActivity(this, number.hashCode(), detailIntent,
            android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE)
        val notification = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, channelId) else Notification.Builder(this)
        notification.setSmallIcon(android.R.drawable.sym_call_incoming)
            .setCategory(Notification.CATEGORY_CALL)
            .setPriority(Notification.PRIORITY_MAX)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(fullScreen)
            .setFullScreenIntent(fullScreen, true)
            .setAutoCancel(true)
        manager.notify(number.hashCode(), notification.build())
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
