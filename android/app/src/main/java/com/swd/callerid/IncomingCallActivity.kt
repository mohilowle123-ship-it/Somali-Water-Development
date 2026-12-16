package com.swd.callerid

import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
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
        window.setSoftInputMode(
            WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN or
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
        )
        val title = intent.getStringExtra("caller_title") ?: "Macmiil"
        val details = intent.getStringExtra("caller_details") ?: "Xogta macmiilka lama helin."
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(28, 36, 28, 28)
            setBackgroundColor(Color.WHITE)
        }
        root.addView(TextView(this).apply {
            text = "SOM WATER APP • MACMIIL SOO WACAYA"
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
        val detailScroll = ScrollView(this).apply {
            isFillViewport = true
        }
        detailScroll.addView(TextView(this).apply {
            text = details
            textSize = 18f
            setTextColor(Color.rgb(16, 36, 58))
            gravity = Gravity.START
            setLineSpacing(7f, 1f)
            setPadding(4, 12, 4, 24)
        })
        root.addView(detailScroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
        ))
        root.addView(Button(this).apply {
            text = "XIR"
            setOnClickListener { finish() }
        })
        setContentView(root)
        window.setLayout(LinearLayout.LayoutParams.MATCH_PARENT, dp(440))
        window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        window.attributes = window.attributes.apply {
            gravity = Gravity.TOP
            y = dp(24)
            dimAmount = 0.16f
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}