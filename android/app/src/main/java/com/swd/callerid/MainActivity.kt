package com.swd.callerid

import android.app.Activity
import android.app.role.RoleManager
import android.os.Bundle
import android.Manifest
import android.content.pm.PackageManager
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.*
import android.graphics.Color
import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private val supabaseUrl = "https://talceoqilveayzmltprn.supabase.co"
    private val publishableKey = "sb_publishable_AVVv9R35G6wTHrVQxjQrgg_lSSdsoYH"
    private val prefs by lazy { getSharedPreferences("swd", Context.MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        showSetup()
        requestScreeningRole()
        if (checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(arrayOf(Manifest.permission.READ_CONTACTS), 42)
        if (android.os.Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 43)
    }

    private fun showSetup() {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(28, 32, 28, 24); setBackgroundColor(Color.WHITE) }
        root.addView(TextView(this).apply { text = "SWD Caller ID"; textSize = 25f; setTextColor(Color.rgb(16,36,58)) })
        root.addView(TextView(this).apply { text = "Ku xir koontada SWD si xogta macmiilka loogu muujiyo marka uu ku soo waco."; textSize = 15f; setPadding(0,12,0,18) })
        val email = EditText(this).apply { hint = "Email-ka SWD"; inputType = 33; setText(prefs.getString("email", "")) }
        val password = EditText(this).apply { hint = "Password-ka SWD"; inputType = 129 }
        val button = Button(this).apply { text = "Xaqiiji oo soo deji macaamiisha" }
        val status = TextView(this).apply { text = "Geli email/password-ka SWD. Kadib oggolow Caller ID iyo Contacts."; setPadding(0,14,0,14) }
        root.addView(email); root.addView(password); root.addView(button); root.addView(status)
        root.addView(Button(this).apply { text = "Fur SWD Water Collector"; setOnClickListener {
            val w = WebView(this@MainActivity).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.databaseEnabled = true
                settings.loadsImagesAutomatically = true
                settings.javaScriptCanOpenWindowsAutomatically = true
                // Use the phone's actual screen width so the responsive mobile layout is used.
                settings.useWideViewPort = false
                settings.loadWithOverviewMode = false
                settings.textZoom = 110
                settings.setSupportZoom(true)
                settings.builtInZoomControls = true
                settings.displayZoomControls = false
                isVerticalScrollBarEnabled = true
                isHorizontalScrollBarEnabled = false
                webViewClient = WebViewClient()
            }
            w.layoutParams = android.view.ViewGroup.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                android.view.ViewGroup.LayoutParams.MATCH_PARENT
            )
            setContentView(w)
            w.loadUrl("https://mohilowle123-ship-it.github.io/Somali-Water-Development/")
        }})
        button.setOnClickListener {
            val e=email.text.toString().trim(); val p=password.text.toString()
            if(e.isBlank() || p.isBlank()){ status.text="Fadlan geli email iyo password."; return@setOnClickListener }
            button.isEnabled=false; status.text="Xogta macaamiisha iyo lacag-bixinta ayaa la soo dejinayaa…"
            thread {
                val result = runCatching { signInAndSync(e,p) }
                runOnUiThread {
                    button.isEnabled=true
                    status.text = result.fold({ "Waa hagaag. ${it.first} macmiil iyo ${it.second} lacag-bixin ayaa la kaydiyey." }, { "Cilad: " + it.message })
                    if(result.isSuccess) prefs.edit().putString("email",e).apply()
                }
            }
        }
        setContentView(ScrollView(this).apply { addView(root) })
    }

    private fun requestScreeningRole() {
        val rm = getSystemService(RoleManager::class.java)
        if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING) && !rm.isRoleHeld(RoleManager.ROLE_CALL_SCREENING))
            startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING), 41)
    }

    private fun signInAndSync(email: String, password: String): Pair<Int, Int> {
        val auth = requestObject("$supabaseUrl/auth/v1/token?grant_type=password", JSONObject().put("email",email).put("password",password).toString(), null)
        val token = auth.getString("access_token")
        val rows = requestArray("$supabaseUrl/rest/v1/swd_customers?select=sqn,customer_data&limit=10000", token)
        val payments = requestArray("$supabaseUrl/rest/v1/swd_payments?select=customer_sqn,amount,cancelled&cancelled=eq.false&limit=10000", token)
        prefs.edit()
            .putString("customers_json",rows.toString())
            .putString("payments_json",payments.toString())
            .putLong("last_sync",System.currentTimeMillis())
            .apply()
        return Pair(rows.length(), payments.length())
    }

    private fun requestObject(url: String, body: String, token: String?): JSONObject = JSONObject(http(url, "POST", body, token))
    private fun requestArray(url: String, token: String): JSONArray = JSONArray(http(url, "GET", null, token))
    private fun http(url: String, method: String, body: String?, token: String?): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.requestMethod=method; conn.connectTimeout=20000; conn.readTimeout=30000
        conn.setRequestProperty("apikey",publishableKey)
        conn.setRequestProperty("Authorization","Bearer " + (token ?: publishableKey))
        conn.setRequestProperty("Content-Type","application/json")
        if(body!=null){ conn.doOutput=true; conn.outputStream.use { it.write(body.toByteArray()) } }
        val code=conn.responseCode
        val stream=if(code in 200..299) conn.inputStream else conn.errorStream
        val raw=stream.bufferedReader().use { it.readText() }
        conn.disconnect()
        if(code !in 200..299) throw IllegalStateException("HTTP " + code + ": " + raw)
        return raw
    }
}
