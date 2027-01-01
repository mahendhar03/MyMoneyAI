package com.example.mymoneyai

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class UpiNotificationListener : NotificationListenerService() {
    private val supportedApps = setOf(
        "com.google.android.apps.nbu.paisa.user",
        "com.phonepe.app",
        "net.one97.paytm",
        "in.org.npci.upiapp"
    )

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName !in supportedApps) return
        val start = Calendar.getInstance().apply {
            set(2027, Calendar.JANUARY, 1, 0, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        if (sbn.postTime < start) return

        val extras = sbn.notification.extras
        val message = listOf(
            extras.getCharSequence("android.title")?.toString().orEmpty(),
            extras.getCharSequence("android.text")?.toString().orEmpty(),
            extras.getCharSequence("android.bigText")?.toString().orEmpty()
        ).filter { it.isNotBlank() }.distinct().joinToString(" ")
        if (message.isBlank()) return

        // Store parsed fields only; raw notification text is not persisted.
        val amountMatch = Regex("""(?i)(?:₹|rs\\.?\\s*)([0-9,]+(?:\\.[0-9]{1,2})?)""").find(message) ?: return
        val amount = amountMatch.groupValues[1].replace(",", "").toDoubleOrNull() ?: return
        if (amount <= 0) return
        val lower = message.lowercase(Locale.ROOT)
        val type = when {
            listOf("received", "credited", "got payment", "money added").any { it in lower } -> "Income"
            listOf("paid", "sent", "debited", "payment to", "transferred").any { it in lower } -> "Expense"
            else -> return
        }
        val prefs = getSharedPreferences("mymoney", MODE_PRIVATE)
        val tx = JSONArray(prefs.getString("tx", "[]"))
        val key = "${sbn.packageName}:${sbn.key}:${sbn.postTime}"
        val seen = prefs.getStringSet("seen_notifications", emptySet())?.toMutableSet() ?: mutableSetOf()
        if (!seen.add(key)) return
        tx.put(JSONObject()
            .put("id", key)
            .put("date", SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(sbn.postTime)))
            .put("type", type).put("amount", amount).put("category", "UPI").put("source", sbn.packageName))
        prefs.edit().putString("tx", tx.toString()).putStringSet("seen_notifications", seen.toList().takeLast(500).toSet()).apply()
    }
}
