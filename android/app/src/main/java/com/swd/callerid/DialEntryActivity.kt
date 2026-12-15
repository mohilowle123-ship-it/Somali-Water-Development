package com.swd.callerid

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.widget.Toast

/**
 * SOM WATER APP holds the dialer role only so Android can deliver outgoing
 * call state to SwdInCallService. Do not replace the phone app's dial pad or
 * in-call screen: forward DIAL requests to an installed system dialer.
 */
class DialEntryActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val number = intent?.data?.schemeSpecificPart.orEmpty()
        val dialIntent = Intent(Intent.ACTION_DIAL).apply {
            data = if (number.isBlank()) Uri.parse("tel:") else Uri.fromParts("tel", number, null)
        }
        val candidates = packageManager.queryIntentActivities(
            dialIntent,
            PackageManager.MATCH_DEFAULT_ONLY
        )
        val systemDialer = candidates
            .asSequence()
            .mapNotNull { it.activityInfo }
            .firstOrNull { it.packageName != packageName }

        if (systemDialer == null) {
            Toast.makeText(
                this,
                "App-ka telefoonka caadiga ah lama helin. Ka dooro Phone app gudaha Settings > Default apps.",
                Toast.LENGTH_LONG
            ).show()
            finish()
            return
        }

        try {
            dialIntent.setClassName(systemDialer.packageName, systemDialer.name)
            startActivity(dialIntent)
        } catch (_: Exception) {
            Toast.makeText(this, "Furaha telefoonka lama furi karin. Hubi Phone app-ka.", Toast.LENGTH_LONG).show()
        } finally {
            finish()
        }
    }
}
