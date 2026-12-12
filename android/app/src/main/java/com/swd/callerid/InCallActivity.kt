package com.swd.callerid

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.telecom.Call
import android.telecom.VideoProfile
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

class InCallActivity : Activity() {
    companion object { const val ACTION_CALL_UPDATED = "com.swd.callerid.CALL_UPDATED" }

    private lateinit var titleView: TextView
    private lateinit var stateView: TextView
    private lateinit var cardView: LinearLayout
    private lateinit var answerButton: Button
    private lateinit var rejectButton: Button
    private lateinit var endButton: Button

    private data class CustomerCard(
        val title: String,
        val address: String,
        val phone: String,
        val sqn: String,
        val zone: String,
        val ah: String,
        val ad: String,
        val difference: Double,
        val hh: Double?,
        val wg: Double?,
        val rate: Double,
        val latestCharge: Double,
        val previousBalance: Double,
        val totalDue: Double,
        val paid: Double,
        val remaining: Double
    )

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
            setPadding(16, 18, 16, 12)
            setBackgroundColor(Color.rgb(246, 248, 251))
        }
        root.addView(TextView(this).apply {
            text = "SOM WATER APP • CALLER ID"
            textSize = 13f
            setTextColor(Color.rgb(23, 105, 170))
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 8)
        })
        titleView = TextView(this).apply {
            textSize = 20f
            setTextColor(Color.rgb(16, 36, 58))
            gravity = Gravity.CENTER
            setPadding(4, 8, 4, 8)
        }
        stateView = TextView(this).apply {
            textSize = 14f
            setTextColor(Color.DKGRAY)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 10)
        }
        root.addView(titleView)
        root.addView(stateView)

        val scroll = ScrollView(this)
        cardView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(2, 2, 2, 8)
        }
        scroll.addView(cardView)
        root.addView(scroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
        ))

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
            cardView.removeAllViews()
            answerButton.isEnabled = false
            rejectButton.isEnabled = false
            endButton.isEnabled = false
            return
        }

        val number = call.details.handle?.schemeSpecificPart.orEmpty()
        val customer = findCustomer(number)
        titleView.text = customer?.title ?: "Macmiil aan la aqoonsan"
        stateView.text = when (call.state) {
            Call.STATE_RINGING -> "Wicitaan soo socda"
            Call.STATE_DIALING, Call.STATE_CONNECTING -> "Wicitaan baxaya • sugaya jawaab"
            Call.STATE_ACTIVE -> "Wicitaanku wuu socdaa"
            Call.STATE_HOLDING -> "Wicitaanku waa la hakiyey"
            Call.STATE_DISCONNECTED, Call.STATE_DISCONNECTING -> "Wicitaanku wuu dhammaanayaa"
            else -> "Wicitaan"
        }

        cardView.removeAllViews()
        if (customer == null) {
            addInfoLine("Tel", number.ifBlank { "Lambar qarsoon" })
            addInfoLine("Xogta macmiilka", "SQN + Zone lagama helin Contact-ka.")
        } else {
            addInfoLine("Address", customer.address.ifBlank { "—" })
            addInfoLine("Tel", customer.phone.ifBlank { number.ifBlank { "—" } })
            addInfoLine("Zone", customer.zone.ifBlank { "—" })
            addMetricRow(
                "AH / AD" to (customer.ah + " / " + customer.ad),
                "Farqi (m³)" to (fmt(customer.difference) + " m³")
            )
            addMetricRow(
                "Rate" to ("$" + money(customer.rate) + " / m³"),
                "Lacag cusub" to ("$" + money(customer.latestCharge))
            )
            addMetricRow(
                "HH / Haraa hore" to ("$" + money(customer.previousBalance)),
                "WG (WD Guud)" to (customer.wg?.let { "$" + money(it) } ?: "—")
            )
            addMetricRow(
                "Wadarta Haraaga" to ("$" + money(customer.totalDue)),
                "La bixiyey" to ("$" + money(customer.paid))
            )
            addMetricRow(
                "Haraa (Balance)" to ("$" + money(customer.remaining)),
                " " to " "
            )
        }

        answerButton.isEnabled = call.state == Call.STATE_RINGING
        rejectButton.isEnabled = call.state == Call.STATE_RINGING
        endButton.isEnabled = call.state != Call.STATE_DISCONNECTED && call.state != Call.STATE_DISCONNECTING
    }

    private fun findCustomer(number: String): CustomerCard? = runCatching {
        val prefs = getSharedPreferences("swd", Context.MODE_PRIVATE)
        val rows = ContactCustomerMatcher.findMatches(
            this, number, prefs.getString("customers_json", "[]") ?: "[]"
        )
        if (rows.size != 1) return@runCatching null

        val row = rows.first()
        val data = row.optJSONObject("customer_data") ?: JSONObject()
        val sqn = row.optString("sqn").ifBlank { data.optString("SQN", data.optString("sqn")) }
        val name = data.optString("name", data.optString("Name", "Macmiil")).ifBlank { "Macmiil" }
        val zone = data.optString("zone", data.optString("Zone", data.optString("ZONE")))
        val address = data.optString("address", data.optString("Address"))
        val phone = data.optString("tel", data.optString("Tel", number))

        val ahValue = numberValue(data, "ah", "AH", "previousReading", "previous_reading", "oldReading", "old_reading", "akhriskahore", "akhrishore")
        val adValue = numberValue(data, "ad", "AD", "currentReading", "current_reading", "lastReading", "last_reading", "reading", "akhriskadambe", "akhrisdambe")
        val difference = if (ahValue != null && adValue != null) {
            maxOf(0.0, adValue - ahValue)
        } else numberValue(data, "difference", "diff") ?: 0.0

        val rate = 1.70
        val hhValue = numberValue(data, "HH", "hhAdjustment", "hh")
        val wgValue = numberValue(data, "WG", "waterGeneration", "waterGenerated", "generationTotal", "wdGuud", "wadartaGuud")
        val billHistory = data.optJSONArray("billHistory") ?: JSONArray()
        var latestBill: JSONObject? = null
        for (i in billHistory.length() - 1 downTo 0) {
            val candidate = billHistory.optJSONObject(i) ?: continue
            if (!candidate.optBoolean("cancelled", false)) {
                latestBill = candidate
                break
            }
        }
        val latestCharge = numberValue(data, "lastGenerationCharge")
            ?: latestBill?.let { numberValue(it, "billed") }
            ?: moneyRound(difference * rate)

        val generationStart = latestBill?.optString("date").orEmpty()
            .ifBlank { data.optString("adTime") }.take(10)

        val owner = row.optString("owner_id")
        val paid = generationPaid(
            prefs.getString("payments_json", "[]") ?: "[]",
            data.optJSONArray("payments") ?: JSONArray(),
            owner,
            sqn,
            generationStart
        )

        // Match Generation's balance path: current stored balance is billed minus paid,
        // then back out the latest charge and add this generation's payment total.
        val storedBilled = numberValue(data, "billed", "invoiceAmount", "charge") ?: latestCharge
        val storedPaid = numberValue(data, "paid") ?: paid
        val storedBalance = moneyRound(storedBilled - storedPaid)
        val previousBalance = hhValue
            ?: numberValue(data, "lastGenerationPreviousBalance")
            ?: (storedBalance - latestCharge + paid)
        val totalDue = moneyRound(previousBalance + latestCharge)
        val remaining = moneyRound(totalDue - paid)

        CustomerCard(
            title = "SQN $sqn — $name",
            address = address,
            phone = phone,
            sqn = sqn,
            zone = zone,
            ah = ahValue?.let { fmt(it) } ?: "—",
            ad = adValue?.let { fmt(it) } ?: "—",
            difference = difference,
            hh = hhValue,
            wg = wgValue,
            rate = rate,
            latestCharge = moneyRound(latestCharge),
            previousBalance = moneyRound(previousBalance),
            totalDue = totalDue,
            paid = moneyRound(paid),
            remaining = remaining
        )
    }.getOrNull()

    private fun generationPaid(
        ledgerJson: String,
        legacyPayments: JSONArray,
        owner: String,
        sqn: String,
        generationStart: String
    ): Double {
        var total = 0.0
        val ledger = JSONArray(ledgerJson)
        for (i in 0 until ledger.length()) {
            val payment = ledger.optJSONObject(i) ?: continue
            if (payment.optString("customer_owner_id") != owner ||
                normalizeSqn(payment.optString("customer_sqn")) != normalizeSqn(sqn) ||
                payment.optBoolean("cancelled", false)) continue
            val date = payment.optString("payment_date").ifBlank { payment.optString("created_at") }.take(10)
            if (generationStart.isNotBlank() && date < generationStart) continue
            total += payment.optDouble("amount", 0.0)
        }
        for (i in 0 until legacyPayments.length()) {
            val payment = legacyPayments.optJSONObject(i) ?: continue
            if (payment.has("ledgerId") || payment.optBoolean("cancelled", false)) continue
            val date = payment.optString("date").ifBlank {
                payment.optString("payment_date").ifBlank { payment.optString("createdAt") }
            }.take(10)
            if (generationStart.isNotBlank() && (date.isBlank() || date < generationStart)) continue
            total += payment.optDouble("amount", 0.0)
        }
        return moneyRound(total)
    }

    private fun addInfoLine(label: String, value: String) {
        val line = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(12, 10, 12, 10)
            background = rounded(Color.WHITE, Color.rgb(222, 230, 239))
        }
        val labelView = TextView(this).apply {
            text = label
            textSize = 12f
            setTextColor(Color.rgb(100, 116, 139))
        }
        val valueView = TextView(this).apply {
            text = value
            textSize = 14f
            setTextColor(Color.rgb(16, 36, 58))
            setTypeface(null, android.graphics.Typeface.BOLD)
            gravity = Gravity.END
        }
        line.addView(labelView, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        line.addView(valueView)
        val params = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        params.bottomMargin = dp(7)
        cardView.addView(line, params)
    }

    private fun addMetricRow(first: Pair<String, String>, second: Pair<String, String>) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        row.addView(metricTile(first.first, first.second), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            rightMargin = dp(4)
        })
        row.addView(metricTile(second.first, second.second), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            leftMargin = dp(4)
        })
        val params = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        params.bottomMargin = dp(7)
        cardView.addView(row, params)
    }

    private fun metricTile(label: String, value: String): TextView = TextView(this).apply {
        text = "$label\n$value"
        textSize = 13f
        setLineSpacing(dp(3).toFloat(), 1f)
        setTextColor(Color.rgb(16, 36, 58))
        setPadding(dp(10), dp(10), dp(10), dp(10))
        background = rounded(Color.rgb(245, 248, 251), Color.rgb(226, 233, 241))
        minHeight = dp(58)
        gravity = Gravity.CENTER_VERTICAL
        setTypeface(null, android.graphics.Typeface.BOLD)
    }

    private fun rounded(fill: Int, stroke: Int) = GradientDrawable().apply {
        setColor(fill)
        setStroke(dp(1), stroke)
        cornerRadius = dp(9).toFloat()
    }

    private fun numberValue(obj: JSONObject, vararg keys: String): Double? {
        for (key in keys) {
            if (!obj.has(key) || obj.isNull(key)) continue
            val raw = obj.optString(key).trim()
            if (raw.isNotBlank()) raw.replace(",", "").replace("$", "").replace(" ", "").toDoubleOrNull()?.let { return it }
        }
        return null
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
    private fun normalizeSqn(value: String) = value.filter(Char::isDigit).trimStart('0')
    private fun moneyRound(value: Double) = kotlin.math.round(value * 100.0) / 100.0
    private fun money(value: Double) = String.format(Locale.US, "%.2f", value)
    private fun fmt(value: Double) = String.format(Locale.US, "%,.2f", value)
}
