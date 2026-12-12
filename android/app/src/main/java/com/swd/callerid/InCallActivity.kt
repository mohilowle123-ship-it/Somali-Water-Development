package com.swd.callerid

import android.app.Activity
import android.os.Bundle
import android.os.Build
import android.view.Gravity
import android.view.WindowManager
import android.graphics.Color
import android.content.Context
import android.telecom.Call
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import android.provider.ContactsContract
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

class InCallActivity : Activity() {
    private lateinit var titleView: TextView
    private lateinit var detailsView: TextView
    private lateinit var stateView: TextView
    private var muted = false
    private var speaker = false
    private var held = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(24, 30, 24, 24)
            setBackgroundColor(Color.WHITE)
        }
        root.addView(TextView(this).apply {
            text = "SOM WATER APP • WICITAAN"
            textSize = 16f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(23, 105, 170))
        })
        titleView = TextView(this).apply {
            textSize = 27f
            gravity = Gravity.CENTER
            setTextColor(Color.rgb(16, 36, 58))
            setPadding(0, 20, 0, 8)
        }
        stateView = TextView(this).apply {
            textSize = 17f
            gravity = Gravity.CENTER
            setPadding(0, 4, 0, 14)
        }
        detailsView = TextView(this).apply {
            textSize = 17f
            gravity = Gravity.CENTER
            setTextColor(Color.DKGRAY)
            setPadding(0, 8, 0, 22)
        }
        root.addView(titleView)
        root.addView(stateView)
        root.addView(detailsView)
        root.addView(Button(this).apply {
            text = "JAWAAB"
            setOnClickListener { SwdInCallService.answer(); refresh() }
        })
        root.addView(Button(this).apply {
            text = "XIR WICITAANKA"
            setOnClickListener { SwdInCallService.hangup(); finish() }
        })
        root.addView(Button(this).apply {
            text = "Speaker: Daar / Demi"
            setOnClickListener {
                speaker = !speaker
                SwdInCallService.serviceInstance?.let { SwdInCallService.setSpeaker(it, speaker) }
                Toast.makeText(this@InCallActivity, if (speaker) "Speaker waa daaran yahay" else "Speaker waa dansan yahay", Toast.LENGTH_SHORT).show()
            }
        })
        root.addView(Button(this).apply {
            text = "Codka: Aamus / Daar"
            setOnClickListener {
                muted = !muted
                SwdInCallService.serviceInstance?.let { SwdInCallService.setMute(it, muted) }
            }
        })
        root.addView(Button(this).apply {
            text = "Hakinta: Daar / Sii wad"
            setOnClickListener { held = !held; SwdInCallService.toggleHold(); refresh() }
        })
        root.addView(Button(this).apply {
            text = "XIR SHAASHADDA"
            setOnClickListener { finish() }
        })
        setContentView(root)
        refresh()
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        val call = SwdInCallService.activeCall
        if (call == null) {
            titleView.text = "Wicitaan ma jiro"
            stateView.text = ""
            detailsView.text = ""
            return
        }
        val number = call.details.handle?.schemeSpecificPart.orEmpty()
        val customer = lookupCustomer(number)
        titleView.text = customer?.first ?: number.ifBlank { "Lambar qarsoon" }
        stateView.text = when (call.state) {
            Call.STATE_RINGING -> "WAA LAGU SOO WACAYAA"
            Call.STATE_DIALING -> "WICITAANKA WAA LA WADAA"
            Call.STATE_CONNECTING -> "WAA LA XIRIIRAYAA"
            Call.STATE_ACTIVE -> "WICITAANKU WUU SOCDAA"
            Call.STATE_HOLDING -> "WICITAANKA WAA LA HAKIYEY"
            Call.STATE_DISCONNECTING -> "WAA LA XIRAYAA"
            Call.STATE_DISCONNECTED -> "WICITAANKU WUU DHAMMAADAY"
            else -> "WICITAAN"
        }
        detailsView.text = customer?.second.orEmpty()
    }

    private fun lookupCustomer(number: String): Pair<String, String>? = runCatching {
        val prefs = getSharedPreferences("swd", Context.MODE_PRIVATE)
        val rows = JSONArray(prefs.getString("customers_json", "[]") ?: "[]")
        val identity = findContactIdentity(number)
        val matches = mutableListOf<JSONObject>()
        for (i in 0 until rows.length()) {
            val row = rows.optJSONObject(i) ?: continue
            val data = row.optJSONObject("customer_data") ?: JSONObject()
            val match = if (identity != null) {
                row.optString("sqn").equals(identity.second, true) &&
                    (data.optString("zone").ifBlank { row.optString("zone") }).equals(identity.first, true)
            } else normalizePhone(data.optString("tel")) == normalizePhone(number)
            if (match) matches.add(row)
        }
        if (matches.size != 1) return@runCatching null
        val row = matches.single()
        val data = row.optJSONObject("customer_data") ?: JSONObject()
        val sqn = row.optString("sqn").ifBlank { data.optString("SQN") }
        val zone = data.optString("zone").ifBlank { row.optString("zone") }
        val name = data.optString("name").ifBlank { "Macmiil" }

        // Keep incoming and outgoing Caller ID money calculations identical.
        val billHistory = data.optJSONArray("billHistory")
        var latestBill: JSONObject? = null
        if (billHistory != null) {
            for (i in billHistory.length() - 1 downTo 0) {
                val candidate = billHistory.optJSONObject(i) ?: continue
                if (!candidate.optBoolean("cancelled", false)) {
                    latestBill = candidate
                    break
                }
            }
        }
        val generationStart = (latestBill?.optString("date") ?: "")
            .ifBlank { data.optString("adTime") }.take(10)
        val old = firstText(data, "ah", "AH")
        val latest = firstText(data, "ad", "AD")
        val difference = firstText(data, "difference", "Difference")?.toDoubleOrNull()
            ?: ((latest?.toDoubleOrNull() ?: 0.0) - (old?.toDoubleOrNull() ?: 0.0)).coerceAtLeast(0.0)
        val latestCharge = firstText(data, "lastGenerationCharge")?.toDoubleOrNull()
            ?: firstText(latestBill ?: JSONObject(), "billed", "amount")?.toDoubleOrNull()
            ?: moneyNumber(difference * 1.70)
        val paidLedger = sumActivePayments(
            prefs.getString("payments_json", "[]") ?: "[]", row.optString("owner_id"), sqn, generationStart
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
        val paid = moneyNumber(paidLedger + legacyPaid)
        val previousBalance = firstText(data, "HH", "hhAdjustment", "hh")?.toDoubleOrNull()
            ?: firstText(data, "lastGenerationPreviousBalance")?.toDoubleOrNull()
            ?: ((firstText(data, "balance", "WG", "Balance")?.toDoubleOrNull() ?: 0.0) - latestCharge + paid)
        val totalDue = moneyNumber(previousBalance + latestCharge)
        val remaining = moneyNumber(totalDue - paid)
        val body = buildString {
            append("SQN: $sqn • Zone: $zone\n")
            if (old != null) append("Akhris hore (AH): $old\n")
            if (latest != null) append("Akhris dambe (AD): $latest\n")
            append("Lacag cusub: $ " + String.format(Locale.US, "%.2f", latestCharge) + "\n")
            append("La bixiyey: $ " + String.format(Locale.US, "%.2f", paid) + "\n")
            append("Haraa hore (HH): $ " + String.format(Locale.US, "%.2f", previousBalance) + "\n")
            append("Wadarta: $ " + String.format(Locale.US, "%.2f", totalDue) + "\n")
            append("HARAAGA: $ " + String.format(Locale.US, "%.2f", remaining))
        }
        name to body
    }.getOrNull()

    private fun findContactIdentity(number: String): Pair<String, String>? {
        if (checkSelfPermission(android.Manifest.permission.READ_CONTACTS) != android.content.pm.PackageManager.PERMISSION_GRANTED) return null
        val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
        val names = mutableSetOf<String>()
        contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null)?.use { c ->
            val ix = c.getColumnIndex(ContactsContract.PhoneLookup.DISPLAY_NAME)
            while (c.moveToNext()) if (ix >= 0) c.getString(ix)?.let { names.add(it) }
        }
        val pairs = names.mapNotNull { parseTitle(it) }.toSet()
        return pairs.singleOrNull()
    }

    private fun parseTitle(value: String): Pair<String, String>? {
        val patterns = listOf(
            Regex("^\\s*([A-Z][A-Z0-9._-]*)\\s*~\\s*(\\d+)(?:\\s+.+)?$", RegexOption.IGNORE_CASE),
            Regex("^\\s*([A-Z][A-Z0-9._-]*)\\s*/\\s*(\\d+)(?:\\s+.+)?$", RegexOption.IGNORE_CASE),
            Regex("^\\s*([A-Z][A-Z0-9._-]*)\\s+-\\s+(\\d+)(?:\\s+.+)?$", RegexOption.IGNORE_CASE),
            Regex("^\\s*(\\d+)\\s*/\\s*([A-Z][A-Z0-9._-]*)(?:\\s+.+)?$", RegexOption.IGNORE_CASE),
            Regex("^\\s*(\\d+)\\s+([A-Z][A-Z0-9._-]*)(?:\\s+.+)?$", RegexOption.IGNORE_CASE)
        )
        val m = patterns.firstNotNullOfOrNull { it.matchEntire(value) } ?: return null
        return if (m.groupValues[1].firstOrNull()?.isDigit() == true)
            m.groupValues[2].uppercase(Locale.ROOT) to m.groupValues[1]
        else m.groupValues[1].uppercase(Locale.ROOT) to m.groupValues[2]
    }

 
    private fun firstText(data: JSONObject, vararg keys: String): String? {
        for (key in keys) {
            if (data.isNull(key)) continue
            val value = data.optString(key).trim()
            if (value.isNotEmpty() && value != "null") return value
        }
        return null
    }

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

    private fun normalizeSqn(value: String): String =
        value.uppercase(Locale.ROOT).filter(Char::isLetterOrDigit).trimStart('0')

    private fun normalizePhone(value: String): String {
        var digits = value.filter(Char::isDigit)
        if (digits.startsWith("00252")) digits = digits.removePrefix("00252")
        else if (digits.startsWith("252")) digits = digits.removePrefix("252")
        else if (digits.startsWith("0")) digits = digits.removePrefix("0")
        return digits
    }

    companion object {
        @Volatile private var visible: InCallActivity? = null
        fun refreshActiveScreen() { val screen = visible ?: return; screen.runOnUiThread { screen.refresh() } }
    }

    override fun onStart() { super.onStart(); visible = this }
    override fun onStop() { if (visible === this) visible = null; super.onStop() }
}