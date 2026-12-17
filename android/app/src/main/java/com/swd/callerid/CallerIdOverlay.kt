package com.swd.callerid

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.PixelFormat
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Small, non-focusable Caller ID banner displayed above the active call UI.
 * It is deliberately not a full-screen Activity and never handles call controls.
 */
class CallerIdOverlay(context: Context) {
    private val appContext = context.applicationContext
    private val windowManager = appContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var root: LinearLayout? = null
    private var detailsView: TextView? = null
    private var expanded = false

    fun show(title: String, details: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || !Settings.canDrawOverlays(appContext)) return
        val compact = details.lineSequence().take(2).joinToString("\n")
        val existing = root
        if (existing != null) {
            existing.findViewWithTag<TextView>("caller_title")?.text = title
            detailsView?.text = if (expanded) details else compact
            detailsView?.visibility = View.VISIBLE
            return
        }

        val card = LinearLayout(appContext).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(10), dp(10), dp(10))
            background = GradientDrawable().apply {
                setColor(Color.rgb(255, 255, 255))
                setStroke(dp(1), Color.rgb(203, 213, 225))
                cornerRadius = dp(14).toFloat()
            }
            elevation = dp(10).toFloat()
        }
        val heading = LinearLayout(appContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleView = TextView(appContext).apply {
            tag = "caller_title"
            text = title
            textSize = 14f
            setTextColor(Color.rgb(15, 45, 75))
            setTypeface(null, Typeface.BOLD)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        heading.addView(titleView, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        heading.addView(Button(appContext).apply {
            text = "×"
            textSize = 18f
            minWidth = dp(38)
            minimumWidth = dp(38)
            setPadding(0, 0, 0, 0)
            setOnClickListener { hide() }
        }, LinearLayout.LayoutParams(dp(40), dp(38)))
        card.addView(heading)

        val body = TextView(appContext).apply {
            text = compact
            textSize = 12f
            setTextColor(Color.rgb(51, 65, 85))
            setPadding(0, dp(4), 0, dp(2))
            maxLines = 2
        }
        detailsView = body
        card.addView(body)

        card.addView(Button(appContext).apply {
            text = "Faahfaahin"
            textSize = 11f
            setOnClickListener {
                expanded = !expanded
                body.text = if (expanded) details else compact
                text = if (expanded) "Yaree" else "Faahfaahin"
            }
        }, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            dp(34)
        ).apply { gravity = Gravity.END })

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            x = dp(10)
            y = dp(34)
            width = appContext.resources.displayMetrics.widthPixels - dp(20)
        }
        try {
            windowManager.addView(card, params)
            root = card
        } catch (_: Exception) {
            root = null
            detailsView = null
        }
    }

    fun hide() {
        val current = root ?: return
        runCatching { windowManager.removeViewImmediate(current) }
        root = null
        detailsView = null
        expanded = false
    }

    private fun dp(value: Int): Int =
        (value * appContext.resources.displayMetrics.density).toInt()
}
