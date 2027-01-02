package com.example.mymoneyai

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class UpiNotificationListener : NotificationListenerService() {
    private fun diagnostic(status: String, packageName: String = "") {
        getSharedPreferences("mymoney", MODE_PRIVATE).edit()
            .putString("listener_status", status)
            .putString("last_notification_app", packageName)
            .putLong("last_notification_at", System.currentTimeMillis())
            .apply()
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        diagnostic("Connected")
    }

    override fun onListenerDisconnected() {
        diagnostic("Disconnected")
        super.onListenerDisconnected()
        requestRebind(android.content.ComponentName(this, UpiNotificationListener::class.java))
    }
    private val supportedApps = setOf(
        "com.google.android.apps.nbu.paisa.user", // Google Pay
        "com.phonepe.app",
        "net.one97.paytm",
        "in.org.npci.upiapp" // BHIM
    )

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName !in supportedApps || sbn.isOngoing) return
        diagnostic("Notification received", sbn.packageName)

        val extras = sbn.notification.extras
        val parts = mutableListOf<String>()
        listOf("android.title", "android.text", "android.bigText", "android.subText", "android.infoText")
            .forEach { key -> extras.getCharSequence(key)?.toString()?.let { if (it.isNotBlank()) parts.add(it) } }
        extras.getCharSequenceArray("android.textLines")?.forEach { it?.toString()?.let { s -> if (s.isNotBlank()) parts.add(s) } }
        val message = parts.distinct().joinToString(" ").take(3000)
        if (message.isBlank()) {
            diagnostic("Notification received but had no readable text", sbn.packageName)
            return
        }

        val lower = message.lowercase(Locale.ROOT)
        // Never store or process authentication alerts.
        if (listOf("otp", "one time password", "upi pin", "pin is", "cvv", "verification code", "password").any { it in lower }) {
            diagnostic("Sensitive alert skipped", sbn.packageName)
            return
        }

        val amountMatch = Regex(
            """(?i)(?:₹|rs\.?\s*|inr\s*)([0-9][0-9,]*(?:\.[0-9]{1,2})?)"""
        ).find(message) ?: run {
            diagnostic("Notification received; no amount detected", sbn.packageName)
            return
        }
        val amount = amountMatch.groupValues[1].replace(",", "").toDoubleOrNull() ?: return
        if (!amount.isFinite() || amount <= 0.0) return

        val type = when {
            listOf("received", "credited", "got payment", "money received", "payment received", " ಹಣ received", "deposited").any { it in lower } -> "Income"
            listOf("paid", "sent", "debited", "payment to", "you have paid", "you paid", "transferred", "payment successful").any { it in lower } -> "Expense"
            else -> {
                diagnostic("Amount found; transaction direction not recognised", sbn.packageName)
                return
            }
        }

        val prefs = getSharedPreferences("mymoney", MODE_PRIVATE)
        val key = "${sbn.packageName}:${sbn.key}:${sbn.postTime}"
        val seen = prefs.getStringSet("seen_notifications", emptySet())?.toMutableSet() ?: mutableSetOf()
        if (key in seen) return

        val tx = JSONArray(prefs.getString("tx", "[]"))
        // Guard against the same alert being reposted with a new notification key.
        val duplicate = (0 until tx.length()).any { i ->
            val old = tx.optJSONObject(i) ?: return@any false
            old.optString("source") == sbn.packageName &&
                old.optDouble("amount", -1.0) == amount &&
                old.optString("type") == type &&
                kotlin.math.abs(System.currentTimeMillis() - old.optLong("createdAt", 0L)) < 120_000L
        }
        seen.add(key)
        if (!duplicate) {
            val merchant = Regex("""(?i)\b(?:to|from)\s+([A-Za-z0-9 ._&-]{2,40})""")
                .find(message)?.groupValues?.get(1)?.trim()?.take(40) ?: "UPI transaction"
            val utr = Regex("""(?i)\b(?:utr|rrn|ref(?:erence)?(?:\s*(?:no|id))?)\s*[:#.-]?\s*([A-Z0-9]{8,})""")
                .find(message)?.groupValues?.get(1).orEmpty()
            tx.put(JSONObject()
                .put("id", key)
                .put("date", SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(sbn.postTime)))
                .put("type", type)
                .put("amount", amount)
                .put("merchant", merchant)
                .put("category", "UPI")
                .put("method", "UPI")
                .put("utr", utr)
                .put("createdAt", sbn.postTime)
                .put("source", sbn.packageName))
        }
        prefs.edit()
            .putString("listener_status", if (duplicate) "Duplicate transaction skipped" else "Transaction captured")
            .putString("last_notification_app", sbn.packageName)
            .putLong("last_notification_at", System.currentTimeMillis())
            .putString("tx", tx.toString())
            .putStringSet("seen_notifications", seen.toList().takeLast(500).toSet())
            .apply()
    }
}
