package com.swd.callerid

import android.app.Activity
import android.app.AlertDialog
import android.provider.Settings
import android.app.role.RoleManager
import android.os.Bundle
import android.Manifest
import android.content.pm.PackageManager
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebChromeClient
import android.webkit.ValueCallback
import android.webkit.JavascriptInterface
import android.widget.*
import android.graphics.Color
import android.content.Context
import android.content.Intent
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

class MainActivity : Activity() {
    // Supabase refresh tokens rotate after each successful refresh.
    // Serialize sign-in and refresh so concurrent requests cannot reuse an old token.
    private companion object {
        val authSessionLock = Any()
    }
    private var excelFileChooserCallback: ValueCallback<Array<Uri>>? = null
    private val fileChooserRequestCode = 7301

    @Deprecated("Deprecated in Android API; required for WebView file chooser result")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 42) {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M && Settings.canDrawOverlays(this)) {
                requestDefaultDialerRole()
            } else {
                Toast.makeText(this, "Oggolaanshaha Appear on top lama siin; Caller ID banner-ku ma soo muuqan karo.", Toast.LENGTH_LONG).show()
            }
            return
        }
        if (requestCode == 44) {
            requestScreeningRole()
            return
        }
        if (requestCode == 41) {
            requestCallPermission()
            return
        }
        if (requestCode == fileChooserRequestCode) {
            val callback = excelFileChooserCallback
            excelFileChooserCallback = null
            val result = if (resultCode == RESULT_OK) {
                val uri = data?.data
                if (uri != null) arrayOf(uri) else null
            } else null
            callback?.onReceiveValue(result)
        }
    }

    private val supabaseUrl = "https://talceoqilveayzmltprn.supabase.co"
    private val publishableKey = "sb_publishable_yP1gWnWD1Xcf2t9Nf1Oemw_BbBNpHJv"
    private val gatewayUrl = "$supabaseUrl/functions/v1/swd-version-gateway"
    private val prefs by lazy { getSharedPreferences("swd", Context.MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val savedRefresh = prefs.getString("refresh_token", null)
        if (!savedRefresh.isNullOrBlank()) {
            showHome("Session-kii hore ayaa la soo celinayaa…")
            thread {
                val result = runCatching { refreshAndSync() }
                runOnUiThread {
                    if (result.isSuccess) {
                        val counts = result.getOrThrow()
                        showHome("Waa hagaag. ${counts.first} macmiil iyo ${counts.second} lacag-bixin ayaa la cusboonaysiiyey.")
                    } else {
                        // Keep the saved session: a data-sync/API error must not force
                        // the user to enter Gmail and password again.
                        showHome("Session-ka waa la hayaa, balse xogta lama cusboonaysiin: ${result.exceptionOrNull()?.message ?: "Cilad aan la aqoon"}. Taabo dib u cusboonaysii.")
                    }
                }
            }
        } else showSetup()
        // Do not request dialer, call-screening, contacts, or notification
        // permissions automatically on launch. Users can enable Caller ID
        // deliberately from the button below when they are ready.
    }

    private fun openCallerPermissionSettings() {
        // Open Android settings only after the user taps the button.
        try {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        } catch (_: Exception) {
            Toast.makeText(this, "Ka fur Settings > Apps > SOM WATER APP > Permissions.", Toast.LENGTH_LONG).show()
        }
    }

    private fun showSetup() {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(28, 32, 28, 24); setBackgroundColor(Color.WHITE) }
        root.addView(TextView(this).apply { text = "SOM WATER APP"; textSize = 25f; setTextColor(Color.rgb(16,36,58)) })
        root.addView(TextView(this).apply { text = "Ku xir koontada SWD si xogta macmiilka loogu muujiyo marka uu ku soo waco."; textSize = 15f; setPadding(0,12,0,18) })
        val email = EditText(this).apply { hint = "Username ama email-ka SWD"; inputType = 33; setText(prefs.getString("email", "")) }
        val password = EditText(this).apply { hint = "Password-ka SWD"; inputType = 129 }
        val button = Button(this).apply { text = "Xaqiiji oo soo deji macaamiisha" }
        val status = TextView(this).apply { text = "Geli email/password-ka SWD. Kadib oggolow Caller ID iyo Contacts."; setPadding(0,14,0,14) }
        root.addView(email); root.addView(password); root.addView(button); root.addView(status)
        root.addView(Button(this).apply {
            text = "Deji Caller ID / Oggolaanshaha"
            setOnClickListener { requestDefaultDialerRole() }
        })
        root.addView(Button(this).apply {
            text = "Fur SOM WATER APP"
            setOnClickListener { openWaterCollector() }
        })
        button.setOnClickListener {
            val e=email.text.toString().trim(); val p=password.text.toString()
            if(e.isBlank() || p.isBlank()){ status.text="Fadlan geli email iyo password."; return@setOnClickListener }
            button.isEnabled=false; status.text="Xogta macaamiisha iyo lacag-bixinta ayaa la soo dejinayaa…"
            thread {
                val result = runCatching { signInAndSync(e,p) }
                runOnUiThread {
                    button.isEnabled=true
                    status.text = result.fold({ "Waa hagaag. ${it.first} macmiil iyo ${it.second} lacag-bixin ayaa la kaydiyey." }, { "Cilad: " + it.message })
                    if(result.isSuccess) {
                        prefs.edit().putString("email",e).apply()
                        val counts = result.getOrThrow()
                        openWaterCollector()
                    }
                }
            }
        }
        setContentView(ScrollView(this).apply { addView(root) })
    }

    private fun showHome(message: String) {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 32, 28, 24)
            setBackgroundColor(Color.WHITE)
        }
        root.addView(TextView(this).apply {
            text = "SOM WATER APP"
            textSize = 25f
            setTextColor(Color.rgb(16,36,58))
        })
        val status = TextView(this).apply {
            text = message
            textSize = 15f
            setPadding(0, 18, 0, 18)
        }
        root.addView(status)
        root.addView(Button(this).apply {
            text = "Dib u cusboonaysii xogta"
            setOnClickListener {
                isEnabled = false
                status.text = "Xogta ayaa la cusboonaysiinayaa…"
                thread {
                    val result = runCatching { refreshAndSync() }
                    runOnUiThread {
                        isEnabled = true
                        status.text = result.fold(
                            { "Waa hagaag. ${it.first} macmiil iyo ${it.second} lacag-bixin ayaa la cusboonaysiiyey." },
                            { "Cilad: ${it.message}" }
                        )
                    }
                }
            }
        })
        root.addView(Button(this).apply {
            text = "Ka bax / Beddel koonto"
            setOnClickListener {
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("Beddel koontada")
                    .setMessage("Waxaan tirtirayaa gelitaanka kaydsan oo keliya. Xogta macaamiisha iyo lacag-bixinta telefoonka way sii jiraysaa.")
                    .setNegativeButton("Jooji", null)
                    .setPositiveButton("Ka bax") { _, _ ->
                        prefs.edit().remove("access_token").remove("refresh_token").apply()
                        showSetup()
                    }
                    .show()
            }
        })
        root.addView(Button(this).apply {
            text = "Deji Caller ID / Oggolaanshaha"
            setOnClickListener { requestDefaultDialerRole() }
        })
        root.addView(Button(this).apply {
            text = "Fur SOM WATER APP"
            setOnClickListener { openWaterCollector() }
        })
        setContentView(ScrollView(this).apply { addView(root) })
    }

    private fun openWaterCollector() {
        val w = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.databaseEnabled = true
            settings.loadsImagesAutomatically = true
            settings.javaScriptCanOpenWindowsAutomatically = true
            settings.cacheMode = android.webkit.WebSettings.LOAD_NO_CACHE
            settings.useWideViewPort = false
            settings.loadWithOverviewMode = false
            settings.textZoom = 110
            settings.setSupportZoom(true)
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
            isVerticalScrollBarEnabled = true
            isHorizontalScrollBarEnabled = false
            addJavascriptInterface(SwdAndroidBridge(), "SWDAndroid")
            webChromeClient = object : WebChromeClient() {
                override fun onShowFileChooser(
                    webView: WebView?,
                    filePathCallback: ValueCallback<Array<Uri>>?,
                    fileChooserParams: FileChooserParams?
                ): Boolean {
                    // Complete any previous request before opening another picker.
                    excelFileChooserCallback?.onReceiveValue(null)
                    excelFileChooserCallback = filePathCallback
                    return try {
                        val chooserIntent = fileChooserParams?.createIntent()
                            ?: Intent(Intent.ACTION_GET_CONTENT).apply {
                                addCategory(Intent.CATEGORY_OPENABLE)
                                type = "*/*"
                            }
                        startActivityForResult(chooserIntent, fileChooserRequestCode)
                        true
                    } catch (e: Exception) {
                        excelFileChooserCallback?.onReceiveValue(null)
                        excelFileChooserCallback = null
                        Toast.makeText(this@MainActivity, "Furaha Excel/file-ka lama heli karin: ${e.message ?: "isku day mar kale"}", Toast.LENGTH_LONG).show()
                        false
                    }
                }
            }
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: android.webkit.WebResourceRequest?): Boolean {
                    val uri = request?.url ?: return false
                    return openContactAction(uri)
                }

                @Suppress("DEPRECATION")
                override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean {
                    if (url.isNullOrBlank()) return false
                    return openContactAction(Uri.parse(url))
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    view?.evaluateJavascript("""
                        (function(){
                          if(window.__swdSmsBridgeInstalled)return;
                          window.__swdSmsBridgeInstalled=true;
                          document.addEventListener('click',function(event){
                            var link=event.target && event.target.closest ? event.target.closest('a.sms,a[href^="sms:"],a[href^="smsto:"]') : null;
                            if(!link)return;
                            event.preventDefault();event.stopPropagation();
                            var href=link.getAttribute('href')||'';
                            var raw=href.substring(href.indexOf(':')+1);
                            var parts=raw.split('?');
                            var number=(parts[0]||'').split(';')[0];
                            var body=parts.length>1 ? (new URLSearchParams(parts.slice(1).join('?')).get('body')||'') : '';
                            if(window.SWDAndroid && window.SWDAndroid.sendSms) window.SWDAndroid.sendSms(decodeURIComponent(number),body);
                          },true);
                        })();
                    """.trimIndent(), null)
                    // The WebView signs in independently with the user's credentials.
                    // Never inject the native Caller-ID refresh token into Supabase JS.
                }
            }
        }
        setContentView(w)
        w.loadUrl("https://mohilowle123-ship-it.github.io/Somali-Water-Development/?v=20261209-login-handler-22&swd_android=1")
    }

    private inner class SwdAndroidBridge {
        @JavascriptInterface
        fun getAppVersionCode(): Int = 1

        @JavascriptInterface
        fun getAppVersionName(): String = "1.0.0"

        @JavascriptInterface
        fun sendSms(number: String, body: String) {
            runOnUiThread { openSmsComposer(number, body) }
        }

        @JavascriptInterface
        fun requestNotificationPermission() {
            runOnUiThread {
                if (android.os.Build.VERSION.SDK_INT >= 33 &&
                    checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 43)
                }
            }
        }

        @JavascriptInterface
        fun scheduleAppointmentReminder(id: String, atMillis: Long, title: String, body: String) {
            if (atMillis <= System.currentTimeMillis()) return
            val alarm = getSystemService(Context.ALARM_SERVICE) as android.app.AlarmManager
            val intent = Intent(this@MainActivity, AppointmentReminderReceiver::class.java).apply {
                action = "com.swd.callerid.APPOINTMENT_REMINDER"
                putExtra("reminder_id", id)
                putExtra("reminder_title", title)
                putExtra("reminder_body", body)
            }
            val pending = android.app.PendingIntent.getBroadcast(
                this@MainActivity, id.hashCode(), intent,
                android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
            )
            alarm.setAndAllowWhileIdle(android.app.AlarmManager.RTC_WAKEUP, atMillis, pending)
        }

        @JavascriptInterface
        fun cancelAppointmentReminder(id: String) {
            val alarm = getSystemService(Context.ALARM_SERVICE) as android.app.AlarmManager
            val intent = Intent(this@MainActivity, AppointmentReminderReceiver::class.java).apply {
                action = "com.swd.callerid.APPOINTMENT_REMINDER"
            }
            val pending = android.app.PendingIntent.getBroadcast(
                this@MainActivity, id.hashCode(), intent,
                android.app.PendingIntent.FLAG_NO_CREATE or android.app.PendingIntent.FLAG_IMMUTABLE
            )
            if (pending != null) {
                alarm.cancel(pending)
                pending.cancel()
            }
        }
    }

    private fun openSmsComposer(number: String, body: String) {
        val cleanNumber = number.trim()
        if (cleanNumber.isBlank()) {
            Toast.makeText(this, "Lambarka macmiilka lama hayo.", Toast.LENGTH_LONG).show()
            return
        }
        val smsUri = Uri.fromParts("smsto", cleanNumber, null).buildUpon()
            .appendQueryParameter("body", body).build()
        val intent = Intent(Intent.ACTION_SENDTO, smsUri).apply {
            if (body.isNotBlank()) putExtra("sms_body", body)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            startActivity(intent)
        } catch (e: android.content.ActivityNotFoundException) {
            val fallback = Intent(Intent.ACTION_VIEW).setDataAndType(smsUri, "vnd.android-dir/mms-sms")
            try {
                startActivity(fallback)
            } catch (fallbackError: Exception) {
                Toast.makeText(this, "SMS lama furi karin. Dooro Messages app oo u deji SMS-ka caadiga ah.", Toast.LENGTH_LONG).show()
            }
        } catch (e: Exception) {
            Toast.makeText(this, "SMS lama furi karin: ${e.message ?: "hubi app-ka Messages"}", Toast.LENGTH_LONG).show()
        }
    }

    private fun launchExternal(intent: Intent, message: String): Boolean {
        return try {
            // Do not use resolveActivity(): Android package-visibility rules can hide
            // installed dialer/SMS/WhatsApp apps and incorrectly report "not found".
            startActivity(intent)
            true
        } catch (e: android.content.ActivityNotFoundException) {
            Toast.makeText(this, message, Toast.LENGTH_LONG).show()
            true
        } catch (e: SecurityException) {
            Toast.makeText(this, message, Toast.LENGTH_LONG).show()
            true
        } catch (e: Exception) {
            Toast.makeText(this, message, Toast.LENGTH_LONG).show()
            true
        }
    }

    private fun openContactAction(uri: Uri): Boolean {
        val scheme = uri.scheme?.lowercase() ?: return false
        when (scheme) {
            "tel" -> {
                val number = uri.schemeSpecificPart.substringBefore('?').trim()
                if (number.isBlank()) {
                    Toast.makeText(this, "Lambarka macmiilka lama hayo.", Toast.LENGTH_LONG).show()
                    return true
                }
                return launchExternal(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null)),
                    "Furaha wicitaanka lama heli karo. Hubi dialer-ka telefoonka.")
            }
            "sms", "smsto", "mms", "mmsto" -> {
                val number = uri.schemeSpecificPart.substringBefore('?').substringBefore(';').trim()
                if (number.isBlank()) {
                    Toast.makeText(this, "Lambarka macmiilka lama hayo.", Toast.LENGTH_LONG).show()
                    return true
                }
                val body = uri.getQueryParameter("body") ?: ""
                // Put the message in both the smsto URI and the standard extra.
                // Several Android messaging apps ignore sms_body when it is only an extra.
                val smsUri = Uri.fromParts("smsto", number, null).buildUpon()
                    .appendQueryParameter("body", body).build()
                val smsIntent = Intent(Intent.ACTION_SENDTO, smsUri).apply {
                    if (body.isNotBlank()) putExtra("sms_body", body)
                    addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
                }
                return try {
                    startActivity(smsIntent)
                    true
                } catch (e: android.content.ActivityNotFoundException) {
                    val fallback = Intent(Intent.ACTION_VIEW).setDataAndType(smsUri, "vnd.android-dir/mms-sms")
                    launchExternal(fallback, "Furaha SMS lama heli karo. Hubi in Messages/SMS la rakibay.")
                } catch (e: Exception) {
                    Toast.makeText(this, "SMS lama furi karin: ${e.message ?: "hubi Messages"}", Toast.LENGTH_LONG).show()
                    true
                }
            }
            "https" -> {
                val host = uri.host?.lowercase() ?: return false
                if (host == "wa.me" || host == "www.wa.me" || host == "api.whatsapp.com") {
                    val whatsappUri = if (host == "api.whatsapp.com") uri else uri
                    // Try regular WhatsApp, then Business, then Android's normal app-link resolver.
                    try {
                        startActivity(Intent(Intent.ACTION_VIEW, whatsappUri).setPackage("com.whatsapp"))
                        return true
                    } catch (_: Exception) {}
                    try {
                        startActivity(Intent(Intent.ACTION_VIEW, whatsappUri).setPackage("com.whatsapp.w4b"))
                        return true
                    } catch (_: Exception) {}
                    return launchExternal(Intent(Intent.ACTION_VIEW, whatsappUri),
                        "WhatsApp lama furi karin. Hubi rakibidda WhatsApp ama WhatsApp Business.")
                }
            }
            "whatsapp" -> return launchExternal(Intent(Intent.ACTION_VIEW, uri),
                "WhatsApp lama furi karin. Hubi rakibidda WhatsApp.")
        }
        return false
    }

    private fun requestCallPermission() {
        val needed = mutableListOf<String>()
        if (checkSelfPermission(Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED)
            needed.add(Manifest.permission.CALL_PHONE)
        if (checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED)
            needed.add(Manifest.permission.READ_CONTACTS)
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            needed.add(Manifest.permission.POST_NOTIFICATIONS)

        if (needed.isNotEmpty()) {
            requestPermissions(needed.toTypedArray(), 45)
        } else {
            Toast.makeText(this, "Oggolaanshaha Caller ID waa diyaar. Wicitaannada waxay ahaanayaan shaashadda telefoonka caadiga ah.", Toast.LENGTH_LONG).show()
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 45) {
            val contactsGranted = checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
            val notificationsGranted = android.os.Build.VERSION.SDK_INT < 33 ||
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            val phoneGranted = checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
            val message = when {
                !contactsGranted -> "READ_CONTACTS lama oggolaan; Caller ID ma akhrin karo SQN iyo Zone-ka Contacts-ka."
                !notificationsGranted -> "Notifications lama oggolaan; banner-ka Caller ID ma soo bixi karo ilaa aad oggolaato."
                !phoneGranted -> "CALL_PHONE lama oggolaan; wicitaan ka bilaabma SOM WATER APP ma shaqayn karo."
                else -> "Oggolaanshaha Caller ID waa diyaar. Shaashadda telefoonka caadiga ah lama beddelayo."
            }
            Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        }
    }

    private fun requestDefaultDialerRole() {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M &&
            !Settings.canDrawOverlays(this)) {
            AlertDialog.Builder(this)
                .setTitle("Caller ID banner")
                .setMessage("Si SOM WATER APP u muujiyo banner yar oo dusha shaashadda wicitaanka ah, oggolow 'Appear on top' / 'Display over other apps'. App-ku ma beddelayo shaashadda wicitaanka, mana bilaabayo wicitaan.")
                .setNegativeButton("Hadda maya", null)
                .setPositiveButton("Fur Settings") { _, _ ->
                    try {
                        startActivityForResult(
                            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")),
                            42
                        )
                    } catch (_: Exception) {
                        Toast.makeText(this, "Fur Settings > Apps > SOM WATER APP > Display over other apps.", Toast.LENGTH_LONG).show()
                    }
                }
                .show()
            return
        }
        if (android.os.Build.VERSION.SDK_INT < 29) { requestScreeningRole(); return }
        val rm = getSystemService(RoleManager::class.java)
        if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_DIALER) && !rm.isRoleHeld(RoleManager.ROLE_DIALER)) {
            startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_DIALER), 44)
        } else {
            requestScreeningRole()
        }
    }

    private fun requestScreeningRole() {
        val rm = getSystemService(RoleManager::class.java)
        if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING) && !rm.isRoleHeld(RoleManager.ROLE_CALL_SCREENING))
            startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING), 41)
        else requestCallPermission()
    }

    private fun signInAndSync(email: String, password: String): Pair<Int, Int> {
        val token = synchronized(authSessionLock) {
            val loginEmail = if (email.contains("@")) email.trim() else email.trim().lowercase() + "@swd-login.invalid"
            val auth = requestObject("$supabaseUrl/auth/v1/token?grant_type=password", JSONObject().put("email",loginEmail).put("password",password).toString(), null)
            val accessToken = auth.getString("access_token")
            prefs.edit()
                .putString("access_token", accessToken)
                .putString("refresh_token", auth.getString("refresh_token"))
                .apply()
            accessToken
        }
        return syncData(token)
    }

    private fun refreshAndSync(): Pair<Int, Int> {
        val token = synchronized(authSessionLock) {
            // Read the latest refresh token after acquiring the lock because
            // another request may already have rotated and saved it.
            val oldRefreshToken = prefs.getString("refresh_token", null)
                ?: throw IllegalStateException("Session ma jirto. Fadlan mar keliya dib u xaqiiji.")
            val auth = requestObject(
                "$supabaseUrl/auth/v1/token?grant_type=refresh_token",
                JSONObject().put("refresh_token", oldRefreshToken).toString(),
                null
            )
            val accessToken = auth.getString("access_token")
            prefs.edit()
                .putString("access_token", accessToken)
                .putString("refresh_token", auth.getString("refresh_token"))
                .apply()
            accessToken
        }
        return syncData(token)
    }

    private fun syncData(token: String): Pair<Int, Int> {
        // owner_id is required to distinguish the same SQN belonging to different collectors.
        // Active superadmins receive all customer rows through the dedicated SELECT RLS policy;
        // regular collectors continue to receive only their own rows.
        val rows = requestAllArray("$supabaseUrl/rest/v1/swd_customers?select=owner_id,sqn,zone,customer_data&order=sqn.asc", token)
        val payments = requestAllArray("$supabaseUrl/rest/v1/swd_payments?select=customer_owner_id,customer_sqn,zone,amount,cancelled,payment_date,created_at&order=payment_date.desc,created_at.desc", token)
        prefs.edit()
            .putString("customers_json",rows.toString())
            .putString("payments_json",payments.toString())
            .putLong("last_sync",System.currentTimeMillis())
            .apply()
        return Pair(rows.length(), payments.length())
    }

    private fun requestAllArray(baseUrl: String, token: String): JSONArray {
        val all = JSONArray()
        var offset = 0
        while (offset < 50000) {
            val page = requestArray("$baseUrl&limit=1000&offset=$offset", token)
            for (i in 0 until page.length()) all.put(page.get(i))
            if (page.length() < 1000) return all
            offset += page.length()
        }
        throw IllegalStateException("Xogta telefoonka waxay dhaaftay 50,000 diiwaan.")
    }

    private fun requestObject(url: String, body: String, token: String?): JSONObject = JSONObject(http(url, "POST", body, token))
    private fun requestArray(url: String, token: String): JSONArray = JSONArray(http(url, "GET", null, token))
    private fun http(url: String, method: String, body: String?, token: String?): String {
        val original = URL(url)
        val route = original.path.trimStart('/') + (original.query?.let { "?$it" } ?: "")
        val conn = URL("$gatewayUrl/$route").openConnection() as HttpURLConnection
        conn.requestMethod=method; conn.connectTimeout=20000; conn.readTimeout=30000
        conn.setRequestProperty("apikey",publishableKey)
        conn.setRequestProperty("Authorization","Bearer " + (token ?: publishableKey))
        conn.setRequestProperty("Content-Type","application/json")
        conn.setRequestProperty("x-swd-client-platform","android")
        conn.setRequestProperty("x-swd-app-id",packageName)
        conn.setRequestProperty("x-swd-app-version-code","1")
        conn.setRequestProperty("x-swd-app-version-name","1.0.0")
        if(body!=null){ conn.doOutput=true; conn.outputStream.use { it.write(body.toByteArray()) } }
        val code=conn.responseCode
        val stream=if(code in 200..299) conn.inputStream else conn.errorStream
        val raw=stream.bufferedReader().use { it.readText() }
        conn.disconnect()
        if(code == 426 && raw.contains("SWD_APP_UPDATE_REQUIRED")) throw IllegalStateException("App-kan waa duug. Fadlan rakib SOM WATER APP 1.0.0.")
        if(code !in 200..299) throw IllegalStateException("HTTP " + code + ": " + raw)
        return raw
    }
}
