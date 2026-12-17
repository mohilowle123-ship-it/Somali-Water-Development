package com.swd.callerid

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.provider.Settings
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.telecom.Call
import android.telecom.InCallService
import org.json.JSONArray
import org.json.JSONObject
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.round

object ActiveCallSession {
    @Volatile var call: Call? = null
}

class SwdInCallService : InCallService() {
    private val callerIdOverlay by lazy(LazyThreadSafetyMode.NONE) { CallerIdOverlay(this) }
    private val callbacks = ConcurrentHashMap<Call, Call.Callback>()

    override fun onCallAdded(call: Call) {
        super.onCallAdded(call)
        ActiveCallSession.call = call
        val callback = object : Call.Callback() {
            override fun onStateChanged(call: Call, state: Int) {
                if (state == Call.STATE_DISCONNECTED || state == Call.STATE_DISCONNECTING) {
                    callerIdOverlay.hide()
                    getSystemService(NotificationManager::class.java).cancel(CALL_NOTIFICATION_ID)
                } else {
                    showCallBanner(call)
                }
            }

            override fun onDetailsChanged(call: Call, details: Call.Details) {
                // Telecom can deliver the phone number after onCallAdded.
                showCallBanner(call)
            }
        }
        callbacks[call] = callback
        call.registerCallback(callback)
        showCallBanner(call)
    }

    override fun onCallRemoved(call: Call) {
        callbacks.remove(call)?.let { call.unregisterCallback(it) }
        if (ActiveCallSession.call === call) ActiveCallSession.call = null
        if (callbacks.isEmpty()) {
            callerIdOverlay.hide()
            getSystemService(NotificationManager::class.java).cancel(CALL_NOTIFICATION_ID)
        }
        super.onCallRemoved(call)
    }

    private fun showCallBanner(call: Call) {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CALL_CHANNEL_ID, "SWD Caller ID", NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Macluumaadka macaamiisha marka wicitaan socdo"
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 250, 120, 250)
                setSound(
                    RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
            }
            manager.createNotificationChannel(channel)
        }
        val number = call.details.handle?.schemeSpecificPart.orEmpty().ifBlank { "Lambar qarsoon" }
        val stateText = when (call.state) {
            Call.STATE_RINGING -> "Wicitaan soo socda"
            Call.STATE_DIALING, Call.STATE_CONNECTING -> "Wicitaan baxaya • sugaya jawaab"
            Call.STATE_ACTIVE -> "Wicitaanku wuu socdaa"
            Call.STATE_HOLDING -> "Wicitaanku waa la hakiyey"
            Call.STATE_DISCONNECTING -> "Wicitaanku wuu dhammaanayaa"
            else -> "Wicitaan"
        }
        val (title, customerText) = customerSummary(number)
        // Unknown or ambiguous callers stay silent; Android keeps its normal call UI.
        if (customerText.isBlank()) {
            callerIdOverlay.hide()
            manager.cancel(CALL_NOTIFICATION_ID)
            return
        }
        val fullText = "$stateText\n$customerText"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && Settings.canDrawOverlays(this)) {
            callerIdOverlay.show(title.ifBlank { "SOM WATER APP • $number" }, fullText)
            manager.cancel(CALL_NOTIFICATION_ID)
            return
        }
        callerIdOverlay.hide()
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CALL_CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        val notification = builder
            .setSmallIcon(android.R.drawable.sym_call_outgoing)
            .setCategory(Notification.CATEGORY_CALL)
            .setPriority(Notification.PRIORITY_MAX)
            .setContentTitle(title.ifBlank { "SOM WATER APP • $number" })
            .setContentText(customerText.substringBefore("\n").ifBlank { stateText })
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setStyle(Notification.BigTextStyle().bigText(fullText))
            .setOnlyAlertOnce(false)
            .setOngoing(true)
            .setDefaults(Notification.DEFAULT_ALL)
            .setTicker("SOM WATER APP • Caller ID")
            .build()
        manager.notify(CALL_NOTIFICATION_ID, notification)
    }

    private fun customerSummary(number: String): Pair<String, String> = runCatching {
        val prefs = getSharedPreferences("swd", Context.MODE_PRIVATE)
        val rows = ContactCustomerMatcher.findMatches(
            this, number, prefs.getString("customers_json", "[]") ?: "[]"
        )
        if (rows.size != 1) return@runCatching Pair("", "")
        val row = rows.first()
        val data = row.optJSONObject("customer_data") ?: JSONObject()
        val sqn = row.optString("sqn").ifBlank { data.optString("SQN", data.optString("sqn")) }
        val zone = sequenceOf(
            row.optString("zone"), row.optString("Zone"), row.optString("ZONE"), row.optString("zoneName"), row.optString("zone_name"),
            data.optString("zone"), data.optString("Zone"), data.optString("ZONE"), data.optString("zoneName"), data.optString("zone_name"), data.optString("Zone Name")
        ).map { it.trim() }.firstOrNull { it.isNotBlank() }.orEmpty()
        val name = data.optString("name", data.optString("Name", "Macmiil")).ifBlank { "Macmiil" }
        val ah = numberValue(data, "ah", "AH", "previousReading", "previous_reading", "oldReading", "old_reading", "akhriskahore", "akhrishore")
        val ad = numberValue(data, "ad", "AD", "currentReading", "current_reading", "lastReading", "last_reading", "reading", "akhriskadambe", "akhrisdambe")
        val difference = if (ah != null && ad != null) maxOf(0.0, ad - ah) else numberValue(data, "difference", "diff") ?: 0.0
        val bills = data.optJSONArray("billHistory") ?: JSONArray()
        var latestBill: JSONObject? = null
        for (i in bills.length() - 1 downTo 0) {
            val candidate = bills.optJSONObject(i) ?: continue
            if (!candidate.optBoolean("cancelled", false)) { latestBill = candidate; break }
        }
        val charge = numberValue(data, "lastGenerationCharge")
            ?: latestBill?.let { numberValue(it, "billed") }
            ?: moneyRound(difference * 1.70)
        val start = latestBill?.optString("date").orEmpty().ifBlank { data.optString("adTime") }.take(10)
        val paid = generationPaid(
            prefs.getString("payments_json", "[]") ?: "[]",
            data.optJSONArray("payments") ?: JSONArray(),
            row.optString("owner_id"), sqn, zone, start
        )
        val storedBalance = moneyRound((numberValue(data, "billed") ?: 0.0) - (numberValue(data, "paid") ?: 0.0))
        // HH is an adjustment, not the previous-generation RESTO.
        val previousBalance = numberValue(
            data, "lastGenerationPreviousBalance", "previousBalance", "previous_balance", "resto", "RESTO"
        ) ?: (storedBalance - charge + paid)
        val remaining = moneyRound(previousBalance + charge - paid)
        val wg = numberValue(data, "WG", "waterGeneration", "waterGenerated", "generationTotal", "wdGuud", "wadartaGuud")
        val preview = buildList {
            add("SQN: $sqn")
            if (zone.isNotBlank()) add("Zone: $zone")
            add("Haraa: $ ${money(remaining)}")
        }.joinToString(" • ")
        val details = buildList {
            add("SQN: $sqn")
            if (zone.isNotBlank()) add("Zone: $zone")
            add("AH: ${ah?.let { meter(it) } ?: "—"}")
            add("AD: ${ad?.let { meter(it) } ?: "—"}")
            add("Farqi: ${meter(difference)} m³")
            add("Lacag cusub: $ ${money(charge)}")
            add("Lacag la bixiyey: $ ${money(paid)}")
            add("Haraa hore: $ ${money(previousBalance)}")
            if (wg != null) add("WG: ${meter(wg)} m³")
            add("Haraaga hadda: $ ${money(remaining)}")
        }.joinToString("\n")
        Pair("SOM WATER APP • $name", "$preview\n$details")
    }.getOrElse { Pair("", "") }

    private fun generationPaid(ledgerJson: String, legacyPayments: JSONArray, ownerId: String, sqn: String, zone: String, start: String): Double {
        var total = 0.0
        val ledger = JSONArray(ledgerJson)
        for (i in 0 until ledger.length()) {
            val p = ledger.optJSONObject(i) ?: continue
            val paymentZone = p.optString("zone").ifBlank { p.optString("Zone") }
            if (p.optString("customer_owner_id") != ownerId ||
                normalizeSqn(p.optString("customer_sqn")) != normalizeSqn(sqn) ||
                (paymentZone.isNotBlank() && normalizeZone(paymentZone) != normalizeZone(zone)) ||
                p.optBoolean("cancelled", false)) continue
            val date = p.optString("payment_date").ifBlank { p.optString("created_at") }.take(10)
            if (start.isNotBlank() && date < start) continue
            total += numberValue(p, "amount") ?: 0.0
        }
        for (i in 0 until legacyPayments.length()) {
            val p = legacyPayments.optJSONObject(i) ?: continue
            if (p.has("ledgerId") || p.optBoolean("cancelled", false)) continue
            val date = p.optString("date").ifBlank { p.optString("payment_date").ifBlank { p.optString("createdAt") } }.take(10)
            if (start.isNotBlank() && (date.isBlank() || date < start)) continue
            total += numberValue(p, "amount") ?: 0.0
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

    private fun moneyRound(value: Double): Double = round(value * 100.0) / 100.0
    private fun normalizeSqn(value: String): String = value.filter(Char::isDigit).trimStart('0')
    private fun normalizeZone(value: String): String = value.uppercase().filter(Char::isLetterOrDigit)
    private fun meter(value: Double): String = DecimalFormat("#,##0.##", DecimalFormatSymbols(Locale.US)).format(value)
    private fun money(value: Double): String = String.format(Locale.US, "%.2f", value)

    companion object {
        private const val CALL_CHANNEL_ID = "swd_calls_v3"
        private const val CALL_NOTIFICATION_ID = 93051
    }
}
