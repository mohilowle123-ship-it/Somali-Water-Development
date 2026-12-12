package com.swd.callerid

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

class DialEntryActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(28, 32, 28, 24)
        }
        root.addView(TextView(this).apply {
            text = "SOM WATER APP"
            textSize = 24f
        })
        root.addView(TextView(this).apply {
            text = "Geli lambarka si aad u wacdo. Caller ID-gu wuxuu muujin karaa xogta macmiilka marka wicitaanku bilaabmo."
            setPadding(0, 16, 0, 16)
        })
        val number = EditText(this).apply {
            hint = "Lambarka telefoonka"
            inputType = android.text.InputType.TYPE_CLASS_PHONE
            setText(intent?.data?.schemeSpecificPart.orEmpty())
        }
        root.addView(number)
        root.addView(Button(this).apply {
            text = "WAC"
            setOnClickListener {
                val value = number.text.toString().trim()
                if (value.isBlank()) {
                    Toast.makeText(this@DialEntryActivity, "Geli lambarka telefoonka.", Toast.LENGTH_SHORT).show()
                } else {
                    try {
                        startActivity(Intent(Intent.ACTION_CALL, Uri.fromParts("tel", value, null)))
                        finish()
                    } catch (_: SecurityException) {
                        Toast.makeText(this@DialEntryActivity, "Oggolow Phone permission si aad u wacdo.", Toast.LENGTH_LONG).show()
                    }
                }
            }
        })
        root.addView(Button(this).apply {
            text = "FUR SOM WATER APP"
            setOnClickListener {
                startActivity(Intent(this@DialEntryActivity, MainActivity::class.java))
                finish()
            }
        })
        setContentView(root)
    }
}
