package com.example.mymoneyai

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class UpiNotificationListener : NotificationListenerService() {
    private val supportedApps = setOf(
        "com.google.android.apps.nbu.paisa.user", // Google Pay
        "com.phonepe.app",
        "net.one97.paytm",
        "in.org.npci.upiapp" // BHIM
    )

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName !in supportedApps || sbn.isOngoing) return

        val extras = sbn.notification.extras
        val parts = mutableListOf<String>()
        listOf("android.title", "android.text", "android.bigText", "android.subText", "android.infoText")
            .forEach { key -> extras.getCharSequence(key)?.toString()?.let { if (it.isNotBlank()) parts.add(it) } }
        extras.getCharSequenceArray("android.textLines")?.forEach { it?.toString()?.let { s -> if (s.isNotBlank()) parts.add(s) } }
        val message = parts.distinct().joinToString(" ").take(3000)
        if (message.isBlank()) return

        val lower = message.lowercase(Locale.ROOT)
        // Never store or process authentication alerts.
        if (listOf("otp", "one time password", "upi pin", "pin is", "cvv", "verification code", "password").any { it in lower }) return

        val amountMatch = Regex(
            """(?i)(?:₹|rs\.?\s*|inr\s*)([0-9][0-9,]*(?:\.[0-9]{1,2})?)"""
        ).find(message) ?: return
        val amount = amountMatch.groupValues[1].replace(",", "").toDoubleOrNull() ?: return
        if (!amount.isFinite() || amount <= 0.0) return

        val type = when {
            listOf("received", "credited", "got payment", "money received", "payment received", " ಹಣ received", "deposited").any { it in lower } -> "Income"
            listOf("paid", "sent", "debited", "payment to", "you have paid", "you paid", "transferred", "payment successful").any { it in lower } -> "Expense"
            else -> return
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
            .putString("tx", tx.toString())
            .putStringSet("seen_notifications", seen.toList().takeLast(500).toSet())
            .apply()
    }
}
