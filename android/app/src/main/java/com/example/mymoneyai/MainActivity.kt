package com.example.mymoneyai

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.*

private val Navy = Color(0xFF17233C)
private val Green = Color(0xFF20B88A)
private val Muted = Color(0xFF788399)
private val Page = Color(0xFFF4F6FA)

class MainActivity : ComponentActivity() {
    private val prefs by lazy { getSharedPreferences("mymoney", MODE_PRIVATE) }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        makeChannel(this)
        setDailyAlarm(this)
        setContent { MoneyScreen(prefs) }
    }
}
fun makeChannel(c: Context) {
    if (Build.VERSION.SDK_INT >= 26) c.getSystemService(NotificationManager::class.java)
        .createNotificationChannel(NotificationChannel("daily", "Daily financial report", NotificationManager.IMPORTANCE_DEFAULT))
}
fun setDailyAlarm(c: Context) {
    val am = c.getSystemService(AlarmManager::class.java)
    val pi = PendingIntent.getBroadcast(c, 7, Intent(c, DailyReportReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    val cal = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 6); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        if (timeInMillis <= System.currentTimeMillis()) add(Calendar.DAY_OF_YEAR, 1)
    }
    try { if (Build.VERSION.SDK_INT >= 23) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, cal.timeInMillis, pi) else am.setExact(AlarmManager.RTC_WAKEUP, cal.timeInMillis, pi) }
    catch (_: SecurityException) { am.set(AlarmManager.RTC_WAKEUP, cal.timeInMillis, pi) }
}
class DailyReportReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent?) {
        val a = JSONArray(c.getSharedPreferences("mymoney", 0).getString("tx", "[]"))
        val d = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }.time)
        var income = 0.0; var expense = 0.0
        for (n in 0 until a.length()) { val o = a.getJSONObject(n); if (o.optString("date") == d) { if (o.optString("type") == "Income") income += o.optDouble("amount") else expense += o.optDouble("amount") } }
        val no = NotificationCompat.Builder(c, "daily").setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle("MyMoney AI • Yesterday")
            .setContentText("Income ₹%.0f • Expenses ₹%.0f".format(income, expense)).setAutoCancel(true).build()
        if (Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)
            c.getSystemService(NotificationManager::class.java).notify(7, no)
        setDailyAlarm(c)
    }
}
class BootReceiver : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent?) { setDailyAlarm(c) } }

private data class Tx(val date: String, val type: String, val amount: Double, val category: String, val source: String)

@Composable
fun MoneyScreen(p: android.content.SharedPreferences) {
    var refresh by remember { mutableIntStateOf(0) }
    var type by remember { mutableStateOf("Expense") }
    var amount by remember { mutableStateOf("") }
    var category by remember { mutableStateOf("General") }
    var budget by remember { mutableStateOf(p.getString("budget", "") ?: "") }
    var showAdd by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val rows = remember(refresh) {
        val a = JSONArray(p.getString("tx", "[]"))
        (0 until a.length()).map { n ->
            val o = a.getJSONObject(n)
            Tx(o.optString("date"), o.optString("type"), o.optDouble("amount"), o.optString("category", "UPI"), o.optString("source", "Manual"))
        }.filter { it.date >= "2027-01-01" }.sortedByDescending { it.date }
    }
    val month = SimpleDateFormat("yyyy-MM", Locale.US).format(Date())
    val monthRows = rows.filter { it.date.startsWith(month) }
    val income = monthRows.filter { it.type == "Income" }.sumOf { it.amount }
    val expense = monthRows.filter { it.type == "Expense" }.sumOf { it.amount }
    val balance = income - expense
    val budgetValue = budget.toDoubleOrNull() ?: 0.0
    val progress = if (budgetValue > 0) (expense / budgetValue).toFloat().coerceIn(0f, 1f) else 0f

    MaterialTheme(colorScheme = lightColorScheme(primary = Navy, secondary = Green, background = Page, surface = Color.White)) {
        Surface(Modifier.fillMaxSize(), color = Page) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 22.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column {
                            Text("MY MONEY", color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                            Text("Good day 👋", color = Navy, fontSize = 27.sp, fontWeight = FontWeight.Bold)
                            Text("Your money, made clearer.", color = Muted, fontSize = 14.sp)
                        }
                        Surface(shape = RoundedCornerShape(16.dp), color = Color(0xFFE4F6F0)) {
                            Text("₹", Modifier.padding(horizontal = 15.dp, vertical = 10.dp), color = Green, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                item {
                    Card(shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = Navy)) {
                        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text("THIS MONTH • BALANCE", color = Color(0xFFB9C4D7), fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.3.sp)
                            Text("₹%,.2f".format(balance), color = Color.White, fontSize = 31.sp, fontWeight = FontWeight.Bold)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                MetricTile("Income", income, Color(0xFF8FE0C2), Modifier.weight(1f))
                                MetricTile("Expenses", expense, Color(0xFFFFB7A9), Modifier.weight(1f))
                            }
                        }
                    }
                }
                item {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(onClick = { showAdd = true }, modifier = Modifier.weight(1f).height(52.dp), shape = RoundedCornerShape(16.dp)) { Text("+ Add transaction", fontWeight = FontWeight.SemiBold) }
                        OutlinedButton(onClick = { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }, modifier = Modifier.weight(1f).height(52.dp), shape = RoundedCornerShape(16.dp)) { Text("UPI tracking") }
                    }
                }
                item {
                    Card(shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
                        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Monthly budget", color = Navy, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                                Text(if (budgetValue > 0) "₹%,.0f".format(budgetValue) else "Set budget", color = Green, fontWeight = FontWeight.Bold)
                            }
                            OutlinedTextField(value = budget, onValueChange = { budget = it; p.edit().putString("budget", it).apply() }, modifier = Modifier.fillMaxWidth(), label = { Text("Monthly limit (₹)") }, singleLine = true, shape = RoundedCornerShape(14.dp))
                            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().height(8.dp), color = if (progress >= 1f) Color(0xFFE36D62) else Green, trackColor = Color(0xFFE9EDF3))
                            Text("₹%,.2f spent".format(expense) + if (budgetValue > 0) " of ₹%,.2f".format(budgetValue) else " this month", color = Muted, fontSize = 12.sp)
                        }
                    }
                }
                item {
                    Card(shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFFEAF7F3))) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text("AUTOMATIC UPI TRACKING", color = Color(0xFF168363), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                            Text("Tracking from 1 January 2027", color = Navy, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                            Text("Allow notification access to detect supported UPI payment alerts. Details are processed on this phone.", color = Muted, fontSize = 12.sp)
                            TextButton(onClick = { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }) { Text("Manage notification access →") }
                        }
                    }
                }
                item { Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) { Text("Recent transactions", color = Navy, fontSize = 19.sp, fontWeight = FontWeight.Bold); Text("Since 01 Jan 2027", color = Muted, fontSize = 11.sp) } }
                if (rows.isEmpty()) {
                    item {
                        Card(shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
                            Column(Modifier.fillMaxWidth().padding(22.dp)) {
                                Text("No transactions yet", color = Navy, fontWeight = FontWeight.Bold)
                                Text("Your supported UPI alerts and manually added transactions will appear here.", color = Muted, fontSize = 13.sp)
                            }
                        }
                    }
                } else {
                    items(rows.take(80)) { tx ->
                        Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
                            Row(Modifier.fillMaxWidth().padding(15.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                Column(Modifier.weight(1f)) {
                                    Text(tx.category.ifBlank { "Transaction" }, color = Navy, fontWeight = FontWeight.SemiBold)
                                    Text("${tx.date} • ${if (tx.source == "Manual") "Manual entry" else "UPI notification"}", color = Muted, fontSize = 11.sp)
                                }
                                Text((if (tx.type == "Income") "+" else "−") + "₹%,.2f".format(tx.amount), color = if (tx.type == "Income") Green else Color(0xFFD45E55), fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
                item {
                    if (Build.VERSION.SDK_INT >= 33) OutlinedButton(onClick = { notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS) }, modifier = Modifier.fillMaxWidth()) { Text("Enable 6 AM daily report notifications") }
                    Text("Privacy-first • Transaction details stay on this device", color = Muted, fontSize = 11.sp)
                }
            }
        }
    }
    if (showAdd) {
        AlertDialog(
            onDismissRequest = { showAdd = false },
            title = { Text("Add transaction") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = type == "Expense", onClick = { type = "Expense" }, label = { Text("Expense") })
                        FilterChip(selected = type == "Income", onClick = { type = "Income" }, label = { Text("Income") })
                    }
                    OutlinedTextField(value = amount, onValueChange = { amount = it }, label = { Text("Amount (₹)") }, singleLine = true)
                    OutlinedTextField(value = category, onValueChange = { category = it }, label = { Text("Category") }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val v = amount.toDoubleOrNull()
                    if (v != null && v > 0) {
                        val a = JSONArray(p.getString("tx", "[]"))
                        a.put(JSONObject().put("id", UUID.randomUUID().toString()).put("date", SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())).put("type", type).put("amount", v).put("category", category).put("source", "Manual"))
                        p.edit().putString("tx", a.toString()).apply()
                        amount = ""; refresh++; showAdd = false
                    }
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showAdd = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun MetricTile(label: String, value: Double, valueColor: Color, modifier: Modifier) {
    Column(modifier = modifier.background(Color(0xFF263550), RoundedCornerShape(16.dp)).padding(12.dp)) {
        Text(label, color = Color(0xFFB9C4D7), fontSize = 11.sp)
        Text("₹%,.0f".format(value), color = valueColor, fontSize = 18.sp, fontWeight = FontWeight.Bold)
    }
}