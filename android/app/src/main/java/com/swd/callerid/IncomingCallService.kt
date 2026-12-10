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
    private data class ContactIdentity(val name: String?, val sqn: String?, val zone: String?, val ambiguous: Boolean = false)

    override fun onScreenCall(details: Call.Details) {
        val number = details.handle?.schemeSpecificPart.orEmpty()
        val incoming = details.callDirection == Call.Details.DIRECTION_INCOMING
        if (incoming) {
            respondToCall(details, CallResponse.Builder().setDisallowCall(false).setRejectCall(false)
                .setSkipCallLog(false).setSkipNotification(false).build())
        }
        if (number.isBlank()) return

        val prefs = getSharedPreferences("swd", Context.MODE_PRIVATE)
        val customers = prefs.getString("customers_json", "[]") ?: "[]"
        val identity = findContactIdentity(number)
        val matches = if (!identity?.sqn.isNullOrBlank() && !identity?.zone.isNullOrBlank() && identity?.ambiguous != true)
            findCustomersBySqnZone(customers, identity!!.sqn!!, identity!!.zone!!) else emptyList()

        val channelId = "swd_calls"
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(
            NotificationChannel(channelId, "SWD wicitaannada", NotificationManager.IMPORTANCE_HIGH))

        val direction = if (incoming) "MACMIILKA AYAA KU SOO WACAYA" else "ADIGA AYAAD MACMIILKA WACAYSAA"
        var balanceDisplay: String? = null
        val title: String
        val body: String
        when {
            identity?.ambiguous == true -> {
                title = identity.name ?: "Contact-yo is khilaafsan"
                body = "Tel: " + number + "\nSQN/Zone kala duwan ayaa laga helay Contacts-ka. Xogta lacagta lama muujinayo."
            }
            identity?.sqn.isNullOrBlank() || identity?.zone.isNullOrBlank() -> {
                title = identity?.name ?: "Macmiil lama aqoonsan"
                body = "Tel: " + number + "\nSQN ama Zone lagama helin Contact-ka. Magaca iyo lambarka app-ka looma adeegsan aqoonsi ahaan. Xogta lacagta lama muujinayo."
            }
            matches.size == 1 -> {
                val customer = matches.first()
                val data = customer.optJSONObject("customer_data") ?: JSONObject()
                val sqn = customer.optString("sqn").ifBlank { firstText(data, "SQN", "sqn") ?: identity!!.sqn!! }
                val zone = firstText(data, "zone", "Zone", "zone_name", "Zone Name") ?: identity!!.zone!!
                val ownerId = customer.optString("owner_id")
                title = firstText(data, "name", "Name") ?: identity.name ?: "Macmiil"
                val paidLedger = if (hasUniqueOwnerSqn(customers, ownerId, sqn))
                    sumActivePayments(prefs.getString("payments_json", "[]") ?: "[]", ownerId, sqn) else null
                val paid = paidLedger?.let { "$ " + money(it) }
                    ?: firstText(data, "paid", "Paid")?.let { "$ " + it } ?: "Lama xaqiijin"
                val balance = firstText(data, "balance", "WG", "Balance") ?: "Lama xaqiijin"
                val billed = firstText(data, "invoiceAmount", "billed", "Billed", "Dalac") ?: "Lama hayo"
                val oldReading = firstText(data, "ah", "AH")
                val newReading = firstText(data, "ad", "AD")
                val usage = firstText(data, "difference", "Difference", "m3", "M3")
                if (balance != "Lama xaqiijin") balanceDisplay = "$ " + balance
                body = buildString {
                    append("Tel: " + number + "\nSQN: " + sqn + " • Zone: " + zone + "\n")
                    if (oldReading != null) append("Akhris hore (AH): " + oldReading + "\n")
                    if (newReading != null) append("Akhris dambe (AD): " + newReading + "\n")
                    if (usage != null) append("Farqiga akhriska: " + usage + "\n")
                    append("Dalac: " + billed + " • Paid: " + paid + "\n")
                    append("Haraaga: " + balance)
                }
            }
            matches.size > 1 -> {
                title = identity?.name ?: "Aqoonsi aan gaar ahayn"
                body = "Tel: " + number + "\nSQN: " + identity?.sqn + " • Zone: " + identity?.zone +
                    "\nDiiwaanno badan ayaa leh SQN iyo Zone-kan. Lacagaha lama muujinayo."
            }
            else -> {
                title = identity?.name ?: "Macmiil lama helin"
                body = "Tel: " + number + "\nSQN: " + (identity?.sqn ?: "—") + " • Zone: " + (identity?.zone ?: "—") +
                    "\nSQN iyo Zone-kan lagama helin SOM WATER APP. Lacagaha lama muujinayo."
            }
        }

        val detailIntent = android.content.Intent(this, IncomingCallActivity::class.java).apply {
            flags = android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("caller_title", title)
            putExtra("caller_details", body)
            putExtra("caller_balance", balanceDisplay)
            putExtra("caller_direction", direction)
        }
        val requestCode = (number + direction).hashCode()
        val pending = android.app.PendingIntent.getActivity(this, requestCode, detailIntent,
            android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE)
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, channelId) else Notification.Builder(this)
        builder.setSmallIcon(android.R.drawable.sym_call_incoming)
            .setCategory(Notification.CATEGORY_CALL).setPriority(Notification.PRIORITY_MAX)
            .setContentTitle(title).setContentText(direction + " • " + body.replace('\n', ' '))
            .setStyle(Notification.BigTextStyle().bigText(direction + "\n" + body))
            .setContentIntent(pending).setFullScreenIntent(pending, true).setAutoCancel(true)
        manager.notify(requestCode, builder.build())
    }

    // Google/Gmail-synced contacts are exposed through Android's Contacts provider.
    // Read all contact data fields because SQN/Zone may be in name, company, notes, or custom fields.
    private fun findContactIdentity(number: String): ContactIdentity? = runCatching {
        if (checkSelfPermission(android.Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return@runCatching null
        val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
        val contacts = linkedMapOf<Long, String?>()
        contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup.CONTACT_ID, ContactsContract.PhoneLookup.DISPLAY_NAME),
            null, null, null)?.use { c ->
            val idCol = c.getColumnIndex(ContactsContract.PhoneLookup.CONTACT_ID)
            val nameCol = c.getColumnIndex(ContactsContract.PhoneLookup.DISPLAY_NAME)
            while (c.moveToNext()) if (idCol >= 0)
                contacts[c.getLong(idCol)] = if (nameCol >= 0) c.getString(nameCol) else null
        }
        if (contacts.isEmpty()) return@runCatching null
        val pairs = linkedSetOf<Pair<String, String>>()
        var displayName: String? = contacts.values.firstOrNull { !it.isNullOrBlank() }
        for ((contactId, name) in contacts) {
            val values = mutableListOf<String>()
            if (!name.isNullOrBlank()) values.add(name)
            val columns = arrayOf(ContactsContract.Data.DATA1, ContactsContract.Data.DATA2,
                ContactsContract.Data.DATA3, ContactsContract.Data.DATA4, ContactsContract.Data.DATA5,
                ContactsContract.Data.DATA6, ContactsContract.Data.DATA7, ContactsContract.Data.DATA8,
                ContactsContract.Data.DATA9, ContactsContract.Data.DATA10, ContactsContract.Data.DATA11,
                ContactsContract.Data.DATA12, ContactsContract.Data.DATA13, ContactsContract.Data.DATA14,
                ContactsContract.Data.DATA15)
            contentResolver.query(ContactsContract.Data.CONTENT_URI, columns,
                ContactsContract.Data.CONTACT_ID + "=?", arrayOf(contactId.toString()), null)?.use { c ->
                while (c.moveToNext()) for (i in 0 until c.columnCount) {
                    val v = c.getString(i)?.trim()
                    if (!v.isNullOrBlank()) values.add(v)
                }
            }
            val all = values.joinToString("\n")
            val sqns = Regex("(?i)\\bSQN\\s*[:#=\\-]?\\s*([A-Z0-9][A-Z0-9._/\\-]*)")
                .findAll(all).map { it.groupValues[1].trim() }.toSet()
            val zones = Regex("(?i)\\b(?:ZONE|ZN)\\s*[:#=\\-]?\\s*([A-Z0-9][A-Z0-9._/\\-]*)")
                .findAll(all).map { it.groupValues[1].trim() }.toSet()
            if (sqns.size > 1 || zones.size > 1) return@runCatching ContactIdentity(displayName, null, null, true)
            if (sqns.size == 1 && zones.size == 1) pairs.add(Pair(sqns.first(), zones.first()))
        }
        if (pairs.size > 1) return@runCatching ContactIdentity(displayName, null, null, true)
        val pair = pairs.firstOrNull()
        ContactIdentity(displayName, pair?.first, pair?.second)
    }.getOrNull()

    private fun firstText(data: JSONObject, vararg keys: String): String? {
        for (key in keys) {
            if (data.isNull(key)) continue
            val value = data.optString(key).trim()
            if (value.isNotEmpty() && value != "null") return value
        }
        return null
    }

    // SQN + Zone from the phone contact are the only customer matching keys.
    private fun findCustomersBySqnZone(json: String, contactSqn: String, contactZone: String): List<JSONObject> = runCatching {
        val arr = JSONArray(json)
        val result = mutableListOf<JSONObject>()
        for (i in 0 until arr.length()) {
            val row = arr.optJSONObject(i) ?: continue
            val data = row.optJSONObject("customer_data") ?: JSONObject()
            val sqn = row.optString("sqn").ifBlank { firstText(data, "SQN", "sqn") ?: "" }
            val zone = firstText(data, "zone", "Zone", "zone_name", "Zone Name") ?: ""
            if (normalizeSqn(sqn) == normalizeSqn(contactSqn) && normalizeZone(zone) == normalizeZone(contactZone)) result.add(row)
        }
        result
    }.getOrElse { emptyList() }

    private fun hasUniqueOwnerSqn(json: String, ownerId: String, sqn: String): Boolean = runCatching {
        if (ownerId.isBlank()) return@runCatching false
        val arr = JSONArray(json)
        var count = 0
        for (i in 0 until arr.length()) {
            val row = arr.optJSONObject(i) ?: continue
            val data = row.optJSONObject("customer_data") ?: JSONObject()
            val rowSqn = row.optString("sqn").ifBlank { firstText(data, "SQN", "sqn") ?: "" }
            if (row.optString("owner_id") == ownerId && normalizeSqn(rowSqn) == normalizeSqn(sqn)) count++
        }
        count == 1
    }.getOrDefault(false)

    private fun sumActivePayments(json: String, ownerId: String, sqn: String): Double? = runCatching {
        if (ownerId.isBlank()) return@runCatching null
        val arr = JSONArray(json)
        var total = 0.0
        var found = false
        for (i in 0 until arr.length()) {
            val row = arr.optJSONObject(i) ?: continue
            if (row.optString("customer_owner_id") == ownerId &&
                normalizeSqn(row.optString("customer_sqn")) == normalizeSqn(sqn) &&
                !row.optBoolean("cancelled", false)) {
                total += row.optDouble("amount", 0.0)
                found = true
            }
        }
        if (found) total else null
    }.getOrNull()

    private fun normalizeSqn(value: String): String = value.uppercase(Locale.ROOT).filter(Char::isLetterOrDigit).trimStart('0')
    private fun normalizeZone(value: String): String = value.uppercase(Locale.ROOT).filter(Char::isLetterOrDigit)
    private fun money(value: Double): String = String.format(Locale.US, "%.2f", value)
}