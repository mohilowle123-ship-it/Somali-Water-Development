package com.swd.callerid

import android.telecom.Call
import android.telecom.CallScreeningService
import android.content.Context
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Notification
import android.os.Build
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
        val customer = findCustomerByPhone(customers, number) ?: return
        val data = customer.optJSONObject("customer_data") ?: JSONObject()
        val sqn = customer.optString("sqn").ifBlank { data.optString("SQN", data.optString("sqn")) }
        val name = data.optString("name", data.optString("Name", "Macmiil")).ifBlank { "Macmiil" }
        val due = data.optDouble("balance", data.optDouble("WG", 0.0))
        val charge = data.optDouble("invoiceAmount", data.optDouble("billed", 0.0))
        val ledgerPaid = sumActivePayments(prefs.getString("payments_json", "[]") ?: "[]", sqn)
        val paid = if (ledgerPaid != null) ledgerPaid else data.optDouble("paid", 0.0)

        val channelId = "swd_calls"
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(NotificationChannel(channelId, "SWD wicitaannada", NotificationManager.IMPORTANCE_HIGH))
        val text = "SQN $sqn • Dalac: $ ${money(charge)} • La bixiyey: $ ${money(paid)} • Haraa: $ ${money(due)}"
        val notification = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, channelId) else Notification.Builder(this)
        notification.setSmallIcon(android.R.drawable.sym_call_incoming)
            .setContentTitle(name)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setAutoCancel(true)
        manager.notify(number.hashCode(), notification.build())
    }

    // Match the incoming caller directly against the phone number stored in each
    // customer's Excel/Supabase record. Do not depend on the phone's Contacts names
    // containing an SQN, which was the reason customer calls were not being found.
    private fun findCustomerByPhone(json: String, incoming: String): JSONObject? = runCatching {
        val target = normalizePhone(incoming)
        if (target.length < 7) return@runCatching null
        val arr = JSONArray(json)
        val matches = mutableListOf<JSONObject>()
        for (i in 0 until arr.length()) {
            val row = arr.optJSONObject(i) ?: continue
            val data = row.optJSONObject("customer_data") ?: JSONObject()
            val rawPhone = sequenceOf("tel", "phone", "mobile", "telephone", "Tel", "Phone", "Mobile")
                .map { key -> data.optString(key).trim() }
                .firstOrNull { it.isNotBlank() } ?: continue
            val saved = normalizePhone(rawPhone)
            val same = if (target.length >= 9 && saved.length >= 9) target.takeLast(9) == saved.takeLast(9) else target == saved
            if (same) matches.add(row)
        }
        // Avoid displaying the wrong customer's details if phone numbers are duplicated.
        if (matches.size == 1) matches.first() else null
    }.getOrNull()

    private fun normalizePhone(value: String): String = value.filter(Char::isDigit).trimStart('0')

    private fun sumActivePayments(json: String, sqn: String): Double? = runCatching {
        val arr = JSONArray(json)
        var total = 0.0
        var found = false
        for (i in 0 until arr.length()) {
            val row = arr.optJSONObject(i) ?: continue
            if (normalizeSqn(row.optString("customer_sqn")) == normalizeSqn(sqn) && !row.optBoolean("cancelled", false)) {
                total += row.optDouble("amount", 0.0)
                found = true
            }
        }
        if (found) total else null
    }.getOrNull()

    private fun normalizeSqn(value: String): String = value.filter(Char::isDigit).trimStart('0')
    private fun money(value: Double): String = String.format(Locale.US, "%.2f", value)
}
