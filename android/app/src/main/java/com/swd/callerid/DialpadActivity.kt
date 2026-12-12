package com.swd.callerid

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.telecom.TelecomManager
import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

class DialpadActivity : Activity() {
    private lateinit var number: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        number = EditText(this).apply {
            textSize = 26f
            hint = "Geli lambarka telefoonka"
            inputType = android.text.InputType.TYPE_CLASS_PHONE
            setSingleLine(true)
            setText(intent?.data?.schemeSpecificPart.orEmpty())
            gravity = Gravity.CENTER
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(24, 28, 24, 28)
            setBackgroundColor(Color.WHITE)
        }
        root.addView(TextView(this).apply {
            text = "SOM WATER APP"
            textSize = 25f
            setTextColor(Color.rgb(16, 36, 58))
            gravity = Gravity.CENTER
        })
        root.addView(number)
        val keys = listOf("1","2","3","4","5","6","7","8","9","*","0","#")
        val grid = android.widget.GridLayout(this).apply { columnCount = 3 }
        keys.forEach { key ->
            grid.addView(Button(this).apply {
                text = key
                textSize = 22f
                setOnClickListener { number.append(key) }
            }, android.widget.GridLayout.LayoutParams().apply {
                width = 0
                height = 58
                columnSpec = android.widget.GridLayout.spec(android.widget.GridLayout.UNDEFINED, 1f)
                setMargins(4, 4, 4, 4)
            })
        }
        root.addView(grid)
        root.addView(Button(this).apply {
            text = "WAC"
            textSize = 20f
            setOnClickListener { placeCall() }
        })
        root.addView(Button(this).apply {
            text = "Tirtir lambarka"
            setOnClickListener { number.text.clear() }
        })
        setContentView(root)
        if (intent?.action == Intent.ACTION_CALL) placeCall()
    }

    private fun placeCall() {
        val value = number.text.toString().trim()
        if (value.isBlank()) {
            Toast.makeText(this, "Geli lambarka marka hore.", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val telecom = getSystemService(Context.TELECOM_SERVICE) as TelecomManager
            telecom.placeCall(Uri.fromParts("tel", value, null), Bundle())
        } catch (e: SecurityException) {
            Toast.makeText(this, "Oggolaanshaha wicitaanka lama helin. Hubi Default Dialer iyo CALL_PHONE.", Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Wicitaanka lama bilaabi karin: ${e.message ?: "isku day mar kale"}", Toast.LENGTH_LONG).show()
        }
    }
}