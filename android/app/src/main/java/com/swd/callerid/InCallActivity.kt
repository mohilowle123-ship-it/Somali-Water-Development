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
import android.view.WindowManager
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
        // Keep the call card compact at the top and prevent a stale dial-pad
        // keyboard from covering it on devices with aggressive dialer skins.
        window.setSoftInputMode(
            WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN or
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
        )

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
            textSize = 23f
            maxLines = 2
            setTextColor(Color.rgb(16, 36, 58))
            gravity = Gravity.CENTER
            setPadding(4, 8, 4, 10)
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
        window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, dp(520))
        window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        window.attributes = window.attributes.apply {
            gravity = Gravity.TOP
            y = dp(24)
            dimAmount = 0.16f
        }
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
        titleView.text = customer?.title ?: "SOM WATER APP"
        stateView.text = when (call.state) {
            Call.STATE_RINGING -> "Wicitaan soo socda"
            Call.STATE_DIALING, Call.STATE_CONNECTING -> "Wicitaan baxaya • sugaya jawaab"
            Call.STATE_ACTIVE -> "Wicitaanku wuu socdaa"
            Call.STATE_HOLDING -> "Wicitaanku waa la hakiyey"
            Call.STATE_DISCONNECTED, Call.STATE_DISCONNECTING -> "Wicitaanku wuu dhammaanayaa"
            else -> "Wicitaan"
        }

        cardView.removeAllViews()
        if (customer != null) {
            addSectionTitle("MACLUUMAADKA MACMIILKA")
            addInfoLine("CINWAAN", customer.address.ifBlank { "—" })
            addInfoLine("TELEFOON", customer.phone.ifBlank { number.ifBlank { "—" } })
            addInfoLine("ZONE", customer.zone.ifBlank { "—" })

            addSectionTitle("AKHRISKA BIYAHA")
            addMetricRow(
                "AH • Akhris hore" to customer.ah,
                "AD • Akhris dambe" to customer.ad
            )
            addMetricRow(
                "FARQI" to (fmt(customer.difference) + " m³"),
                "WG • WD guud" to (customer.wg?.let { fmt(it) + " m³" } ?: "—")
            )

            addSectionTitle("FAAHFAAHINTA LACAGTA")
            addInfoLine("RATE • QIIMAHA HAL m³", "$" + money(customer.rate) + " / m³", Color.rgb(29, 78, 216))
            addInfoLine("LACAGTA CUSUB EE LA DALACAY", "$" + money(customer.latestCharge), Color.rgb(5, 150, 105))
            addInfoLine("HH • HARAAGII HORE", "$" + money(customer.previousBalance))
            addInfoLine("LACAGTA LA BIXIYEY", "$" + money(customer.paid), Color.rgb(5, 120, 75))
            addInfoLine("HARAAGA HADHAY", "$" + money(customer.remaining), Color.rgb(185, 28, 28))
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
        val zone = sequenceOf("zone", "Zone", "ZONE", "zoneName").map { data.optString(it).trim() }.firstOrNull { it.isNotBlank() }.orEmpty()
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
        val storedBilled = numberValue(data, "billed") ?: 0.0
        val storedPaid = numberValue(data, "paid") ?: 0.0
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
            total += numberValue(payment, "amount") ?: 0.0
        }
        for (i in 0 until legacyPayments.length()) {
            val payment = legacyPayments.optJSONObject(i) ?: continue
            if (payment.has("ledgerId") || payment.optBoolean("cancelled", false)) continue
            val date = payment.optString("date").ifBlank {
                payment.optString("payment_date").ifBlank { payment.optString("createdAt") }
            }.take(10)
            if (generationStart.isNotBlank() && (date.isBlank() || date < generationStart)) continue
            total += numberValue(payment, "amount") ?: 0.0
        }
        return moneyRound(total)
    }

    private fun addSectionTitle(label: String) {
        val heading = TextView(this).apply {
            text = label
            textSize = 13f
            setTextColor(Color.rgb(23, 105, 170))
            setTypeface(null, android.graphics.Typeface.BOLD)
            setPadding(dp(3), dp(12), dp(3), dp(6))
        }
        cardView.addView(heading, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))
    }

    private fun addInfoLine(label: String, value: String, valueColor: Int = Color.rgb(16, 36, 58)) {
        val line = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = rounded(Color.WHITE, Color.rgb(222, 230, 239))
        }
        val labelView = TextView(this).apply {
            text = label
            textSize = 11f
            setTextColor(Color.rgb(100, 116, 139))
            setTypeface(null, android.graphics.Typeface.BOLD)
        }
        val valueView = TextView(this).apply {
            text = value
            textSize = 18f
            setTextColor(valueColor)
            setTypeface(null, android.graphics.Typeface.BOLD)
            setPadding(0, dp(4), 0, 0)
            maxLines = 3
        }
        line.addView(labelView)
        line.addView(valueView)
        val params = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        params.bottomMargin = dp(8)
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
    private fun fmt(value: Double): String = java.text.DecimalFormat(
        "#,##0.##",
        java.text.DecimalFormatSymbols(Locale.US)
    ).format(value)
}
