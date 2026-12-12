package com.swd.callerid

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.telecom.Call
import android.telecom.VideoProfile
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

class InCallActivity : Activity() {
    companion object { const val ACTION_CALL_UPDATED = "com.swd.callerid.CALL_UPDATED" }
    private lateinit var titleView: TextView
    private lateinit var detailsView: TextView
    private lateinit var stateView: TextView
    private lateinit var answerButton: Button
    private lateinit var rejectButton: Button
    private lateinit var endButton: Button
    private val callReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) { renderCall() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(28, 36, 28, 28)
            setBackgroundColor(Color.WHITE)
        }
        root.addView(TextView(this).apply {
            text = "SOM WATER APP • CALLER ID"
            textSize = 14f
            setTextColor(Color.rgb(23, 105, 170))
            gravity = Gravity.CENTER
        })
        titleView = TextView(this).apply {
            textSize = 26f
            setTextColor(Color.rgb(16, 36, 58))
            gravity = Gravity.CENTER
            setPadding(0, 24, 0, 12)
        }
        stateView = TextView(this).apply {
            textSize = 16f
            setTextColor(Color.DKGRAY)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 12)
        }
        detailsView = TextView(this).apply {
            textSize = 17f
            setTextColor(Color.DKGRAY)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 28)
        }
        root.addView(titleView)
        root.addView(stateView)
        root.addView(detailsView)
        answerButton = Button(this).apply {
            text = "KA JAWAAB"
            setOnClickListener { ActiveCallSession.call?.answer(VideoProfile.STATE_AUDIO_ONLY); renderCall() }
        }
        rejectButton = Button(this).apply {
            text = "DIID"
            setOnClickListener { ActiveCallSession.call?.reject(false, null); finish() }
        }
        endButton = Button(this).apply {
            text = "JOOJI WICITAANKA"
            setOnClickListener { ActiveCallSession.call?.disconnect(); finish() }
        }
        root.addView(answerButton)
        root.addView(rejectButton)
        root.addView(endButton)
        setContentView(root)
        renderCall()
    }

    @Suppress("DEPRECATION")
    override fun onStart() {
        super.onStart()
        val filter = IntentFilter(ACTION_CALL_UPDATED)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(callReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        else registerReceiver(callReceiver, filter)
    }

    override fun onStop() {
        runCatching { unregisterReceiver(callReceiver) }
        super.onStop()
    }

    private fun renderCall() {
        val call = ActiveCallSession.call
        if (call == null) {
            titleView.text = "SOM WATER APP"
            stateView.text = "Wicitaanku wuu dhammaaday."
            detailsView.text = ""
            answerButton.isEnabled = false
            rejectButton.isEnabled = false
            endButton.isEnabled = false
            return
        }
        val number = call.details.handle?.schemeSpecificPart.orEmpty()
        val customer = findCustomer(number)
        titleView.text = customer.first.ifBlank { number.ifBlank { "Lambar qarsoon" } }
        stateView.text = when (call.state) {
            Call.STATE_RINGING -> "Wicitaan soo socda"
            Call.STATE_DIALING, Call.STATE_CONNECTING -> "Wicitaan baxaya • sugaya jawaab"
            Call.STATE_ACTIVE -> "Wicitaanku wuu socdaa"
            Call.STATE_HOLDING -> "Wicitaanku waa la hakiyey"
            Call.STATE_DISCONNECTED, Call.STATE_DISCONNECTING -> "Wicitaanku wuu dhammaanayaa"
            else -> "Wicitaan"
        }
        detailsView.text = customer.second.ifBlank { if (number.isBlank()) "" else "Tel: $number" }
        answerButton.isEnabled = call.state == Call.STATE_RINGING
        rejectButton.isEnabled = call.state == Call.STATE_RINGING
        endButton.isEnabled = call.state != Call.STATE_DISCONNECTED && call.state != Call.STATE_DISCONNECTING
    }

    private fun findCustomer(number: String): Pair<String, String> = runCatching {
        val target = normalizePhone(number)
        if (target.length < 7) return@runCatching Pair("", "")
        val prefs = getSharedPreferences("swd", Context.MODE_PRIVATE)
        val rows = JSONArray(prefs.getString("customers_json", "[]") ?: "[]")
        val matches = mutableListOf<JSONObject>()
        for (i in 0 until rows.length()) {
            val row = rows.optJSONObject(i) ?: continue
            val data = row.optJSONObject("customer_data") ?: JSONObject()
            val phone = listOf("tel", "phone", "mobile", "telephone", "Tel", "Phone", "Mobile", "Telephone")
                .map { data.optString(it).trim() }.firstOrNull { it.isNotBlank() } ?: continue
            val saved = normalizePhone(phone)
            if (if (target.length >= 9 && saved.length >= 9) target.takeLast(9) == saved.takeLast(9) else target == saved) matches.add(row)
        }
        if (matches.size != 1) return@runCatching Pair("", "")
        val row = matches.first()
        val data = row.optJSONObject("customer_data") ?: JSONObject()
        val name = data.optString("name", data.optString("Name", "Macmiil")).ifBlank { "Macmiil" }
        val sqn = row.optString("sqn").ifBlank { data.optString("SQN", data.optString("sqn")) }
        val zone = data.optString("zone", data.optString("Zone", data.optString("ZONE")))
        val reading = data.optString("lastReading", data.optString("last_reading", data.optString("reading", "")))
        val charge = data.optDouble("invoiceAmount", data.optDouble("billed", 0.0))
        val owner = row.optString("owner_id")
        val paid = sumPaid(prefs.getString("payments_json", "[]") ?: "[]", owner, sqn)
            ?: data.optDouble("paid", 0.0)
        val parts = mutableListOf<String>()
        if (sqn.isNotBlank()) parts.add("SQN: $sqn")
        if (zone.isNotBlank()) parts.add("Zone: $zone")
        if (reading.isNotBlank()) parts.add("Akhris: $reading")
        parts.add("Dalac: $ " + money(charge))
        parts.add("La bixiyey: $ " + money(paid))
        Pair(name, parts.joinToString(" • "))
    }.getOrElse { Pair("", "") }

    private fun sumPaid(json: String, owner: String, sqn: String): Double? = runCatching {
        val rows = JSONArray(json)
        var total = 0.0
        var found = false
        for (i in 0 until rows.length()) {
            val row = rows.optJSONObject(i) ?: continue
            if (row.optString("customer_owner_id") == owner &&
                normalizeSqn(row.optString("customer_sqn")) == normalizeSqn(sqn) &&
                !row.optBoolean("cancelled", false)) {
                total += row.optDouble("amount", 0.0)
                found = true
            }
        }
        if (found) total else null
    }.getOrNull()

    private fun normalizePhone(value: String) = value.filter(Char::isDigit).trimStart('0')
    private fun normalizeSqn(value: String) = value.filter(Char::isDigit).trimStart('0')
    private fun money(value: Double) = String.format(Locale.US, "%.2f", value)
}
