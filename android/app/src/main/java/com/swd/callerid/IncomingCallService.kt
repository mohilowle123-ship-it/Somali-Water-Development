package com.swd.callerid

import android.telecom.Call
import android.telecom.CallScreeningService
import android.provider.ContactsContract
import android.content.Context
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Notification
import android.os.Build
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

class IncomingCallService : CallScreeningService() {
    override fun onScreenCall(details: Call.Details) {
        val number = details.handle?.schemeSpecificPart.orEmpty()
        val response = CallResponse.Builder().setDisallowCall(false).setRejectCall(false).setSkipCallLog(false).setSkipNotification(false).build()
        respondToCall(details, response)
        if (number.isBlank()) return
        val sqn = findSqnFromContacts(number) ?: return
        val prefs = getSharedPreferences("swd", Context.MODE_PRIVATE)
        val customers = prefs.getString("customers_json", "[]") ?: "[]"
        val customer = runCatching {
            val arr = JSONArray(customers)
            (0 until arr.length()).map { arr.getJSONObject(it) }
                .firstOrNull { row ->
                    val d = row.optJSONObject("customer_data") ?: JSONObject()
                    val jsonSqn = d.optString("SQN", d.optString("sqn"))
                    val tableSqn = row.optString("sqn")
                    normalizeSqn(if (jsonSqn.isNotBlank()) jsonSqn else tableSqn) == normalizeSqn(sqn)
                }
        }.getOrNull() ?: return

        val data = customer.optJSONObject("customer_data") ?: JSONObject()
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

    private fun findSqnFromContacts(number: String): String? {
        val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
        contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val display = c.getString(0).orEmpty()
                return Regex("\\d{3,8}").find(display)?.value
            }
        }
        return null
    }
}
