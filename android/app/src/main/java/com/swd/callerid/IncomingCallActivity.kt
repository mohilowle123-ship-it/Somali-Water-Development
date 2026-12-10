package com.swd.callerid

import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.graphics.Color

class IncomingCallActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val title = intent.getStringExtra("caller_title") ?: "Macmiil"
        val details = intent.getStringExtra("caller_details") ?: "Xogta macmiilka lama helin."
        val balance = intent.getStringExtra("caller_balance")
        val direction = intent.getStringExtra("caller_direction") ?: "SOM WATER APP • WICITAAN"
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(28, 36, 28, 28)
            setBackgroundColor(Color.WHITE)
        }
        root.addView(TextView(this).apply {
            text = "SOM WATER APP • " + direction
            textSize = 14f
            setTextColor(Color.rgb(23, 105, 170))
            gravity = Gravity.CENTER
        })
        root.addView(TextView(this).apply {
            text = title
            textSize = 27f
            setTextColor(Color.rgb(16, 36, 58))
            gravity = Gravity.CENTER
            setPadding(0, 24, 0, 18)
        })
        if (!balance.isNullOrBlank()) {
            root.addView(TextView(this).apply {
                text = "HARAAGA LAGU LEEYAHAY"
                textSize = 15f
                setTextColor(Color.rgb(92, 66, 20))
                gravity = Gravity.CENTER
                setPadding(12, 16, 12, 4)
            })
            root.addView(TextView(this).apply {
                text = balance
                textSize = 34f
                setTextColor(Color.rgb(170, 35, 35))
                gravity = Gravity.CENTER
                setPadding(12, 4, 12, 22)
            })
        }
        root.addView(TextView(this).apply {
            text = details
            textSize = 17f
            setTextColor(Color.DKGRAY)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 28)
        })
        root.addView(Button(this).apply {
            text = "XIR"
            setOnClickListener { finish() }
        })
        setContentView(root)
    }
}