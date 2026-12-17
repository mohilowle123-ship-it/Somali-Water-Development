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
        val matches = ContactCustomerMatcher.findMatches(this, number, customers)
        if (matches.isEmpty()) return

        val channelId = "swd_calls_v2"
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
            val ah = numberValue(data, "ah", "AH", "previousReading", "previous_reading", "oldReading", "old_reading", "akhriskahore", "akhrishore")
            val ad = numberValue(data, "ad", "AD", "currentReading", "current_reading", "lastReading", "last_reading", "reading", "akhriskadambe", "akhrisdambe")
            val difference = if (ah != null && ad != null) maxOf(0.0, ad - ah) else numberValue(data, "difference", "diff") ?: 0.0
            val billHistory = data.optJSONArray("billHistory") ?: JSONArray()
            var latestBill: JSONObject? = null
            for (i in billHistory.length() - 1 downTo 0) {
                val candidate = billHistory.optJSONObject(i) ?: continue
                if (!candidate.optBoolean("cancelled", false)) { latestBill = candidate; break }
            }
            val charge = numberValue(data, "lastGenerationCharge")
                ?: latestBill?.let { numberValue(it, "billed") }
                ?: moneyRound(difference * 1.70)
            val generationStart = latestBill?.optString("date").orEmpty().ifBlank { data.optString("adTime") }.take(10)
            val zone = sequenceOf(
                customer.optString("zone"), customer.optString("Zone"), customer.optString("ZONE"), customer.optString("zoneName"), customer.optString("zone_name"),
                data.optString("zone"), data.optString("Zone"), data.optString("ZONE"), data.optString("zoneName"), data.optString("zone_name"), data.optString("Zone Name")
            ).map { it.trim() }.firstOrNull { it.isNotBlank() }.orEmpty()
            val paid = generationPaid(
                prefs.getString("payments_json", "[]") ?: "[]",
                data.optJSONArray("payments") ?: JSONArray(),
                ownerId, sqn, zone, generationStart
            )
            val storedBilled = numberValue(data, "billed") ?: 0.0
            val storedPaid = numberValue(data, "paid") ?: 0.0
            val storedBalance = moneyRound(storedBilled - storedPaid)
            // HH is an adjustment, not the previous-generation RESTO.
            val previousBalance = numberValue(
                data, "lastGenerationPreviousBalance", "previousBalance", "previous_balance", "resto", "RESTO"
            ) ?: (storedBalance - charge + paid)
            val totalDue = moneyRound(previousBalance + charge)
            val remaining = moneyRound(totalDue - paid)
            val wg = numberValue(data, "WG", "waterGeneration", "waterGenerated", "generationTotal", "wdGuud", "wadartaGuud")
            title = name
            val details = mutableListOf("Tel: $number", "SQN: $sqn")
            if (zone.isNotBlank()) details.add("Zone: $zone")
            details.add("AH: ${ah?.let { meter(it) } ?: "—"} • AD: ${ad?.let { meter(it) } ?: "—"}")
            details.add("FARQI: ${meter(difference)} m³")
            details.add("RATE: $1.70 / m³")
            details.add("LACAG CUSUB: $ ${money(charge)}")
            details.add("HH / Haraa hore: $ ${money(previousBalance)}")
            if (wg != null) details.add("WG • WD Guud: $ ${money(wg)}")
            details.add("LACAGTA LA BIXIYEY: $ ${money(paid)}")
            details.add("HARAAGA HADHAY: $ ${money(remaining)}")
            val preview = "SQN: $sqn" +
                (if (zone.isNotBlank()) " • Zone: $zone" else "") +
                " • Haraa: $ ${money(remaining)}"
            text = preview + "\n" + details.joinToString("\n")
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

        val notification = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, channelId) else Notification.Builder(this)
        notification.setSmallIcon(android.R.drawable.sym_call_incoming)
            .setCategory(Notification.CATEGORY_CALL)
            .setPriority(Notification.PRIORITY_MAX)
            .setContentTitle(title)
            .setContentText(text.substringBefore("\n"))
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setStyle(Notification.BigTextStyle().bigText(text))
            // Heads-up banner only: never take over the screen or interrupt the dialer UI.
            .setAutoCancel(true)
        manager.notify(CALL_NOTIFICATION_ID, notification.build())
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

    private fun generationPaid(ledgerJson: String, legacyPayments: JSONArray, ownerId: String, sqn: String, zone: String, generationStart: String): Double {
        var total = 0.0
        val ledger = JSONArray(ledgerJson)
        for (i in 0 until ledger.length()) {
            val payment = ledger.optJSONObject(i) ?: continue
            val paymentZone = payment.optString("zone").ifBlank { payment.optString("Zone") }
            if (payment.optString("customer_owner_id") != ownerId ||
                normalizeSqn(payment.optString("customer_sqn")) != normalizeSqn(sqn) ||
                (paymentZone.isNotBlank() && normalizeZone(paymentZone) != normalizeZone(zone)) ||
                payment.optBoolean("cancelled", false)) continue
            val date = payment.optString("payment_date").ifBlank { payment.optString("created_at") }.take(10)
            if (generationStart.isNotBlank() && date < generationStart) continue
            total += numberValue(payment, "amount") ?: 0.0
        }
        for (i in 0 until legacyPayments.length()) {
            val payment = legacyPayments.optJSONObject(i) ?: continue
            if (payment.has("ledgerId") || payment.optBoolean("cancelled", false)) continue
            val date = payment.optString("date").ifBlank { payment.optString("payment_date").ifBlank { payment.optString("createdAt") } }.take(10)
            if (generationStart.isNotBlank() && (date.isBlank() || date < generationStart)) continue
            total += numberValue(payment, "amount") ?: 0.0
        }
        return moneyRound(total)
    }

    private fun numberValue(obj: JSONObject, vararg keys: String): Double? {
        for (key in keys) {
            if (!obj.has(key) || obj.isNull(key)) continue
            val raw = obj.optString(key).trim()
            if (raw.isNotBlank()) raw.replace(",", "").replace("$", "").replace(" ", "").toDoubleOrNull()?.let { return it }
        }
        return null
    }

    private fun moneyRound(value: Double): Double = kotlin.math.round(value * 100.0) / 100.0

    private fun normalizeSqn(value: String): String = value.filter(Char::isDigit).trimStart('0')
    private fun normalizeZone(value: String): String = value.uppercase().filter(Char::isLetterOrDigit)
    private fun meter(value: Double): String = java.text.DecimalFormat(
        "#,##0.##",
        java.text.DecimalFormatSymbols(Locale.US)
    ).format(value)

    private fun money(value: Double): String = String.format(Locale.US, "%.2f", value)

    companion object {
        private const val CALL_NOTIFICATION_ID = 93051
    }
}
