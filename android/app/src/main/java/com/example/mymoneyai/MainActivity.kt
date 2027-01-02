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
    var emi by remember { mutableStateOf(p.getString("emi", "") ?: "") }
    var showAdd by remember { mutableStateOf(false) }
    var showValues by remember { mutableStateOf(true) }
    var tab by remember { mutableIntStateOf(0) }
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
    val emiValue = emi.toDoubleOrNull() ?: 0.0
    val budgetValue = budget.toDoubleOrNull() ?: 0.0
    val progress = if (budgetValue > 0) (expense / budgetValue).toFloat().coerceIn(0f, 1f) else 0f
    val savings = if (income > 0) ((balance / income) * 100).toInt().coerceIn(0, 100) else 0
    fun money(v: Double) = if (showValues) "₹%,.0f".format(v) else "₹ •••••"

    MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF117C68), secondary = Color(0xFF329987), background = Color(0xFFF5F8F7))) {
        Column(Modifier.fillMaxSize().background(Color(0xFFF5F8F7))) {
            Row(Modifier.fillMaxWidth().height(58.dp).background(Color(0xFF202020)).padding(horizontal = 16.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text("⌂", color = Color.White, fontSize = 27.sp)
                Text("MyMoney AI  ⌄", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Medium)
                TextButton(onClick = { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }) { Text("⚙", color = Color.White, fontSize = 24.sp) }
            }
            Row(Modifier.fillMaxWidth().background(Color.White).padding(horizontal = 16.dp, vertical = 13.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text(listOf("MyMoney AI", "Activity", "Budgets", "Reports", "More")[tab], color = Color(0xFF172126), fontSize = 23.sp, fontWeight = FontWeight.Bold)
                Button(onClick = { showAdd = true }, shape = RoundedCornerShape(14.dp)) { Text("＋  Add", fontSize = 16.sp) }
            }
            when (tab) {
                0 -> LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 18.dp, bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    item {
                        Card(shape = RoundedCornerShape(26.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFF117C68))) {
                            Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(15.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                    Text("This month's net cashflow", color = Color(0xFFD1EEE7), fontSize = 17.sp)
                                    Surface(color = Color(0xFF329987), shape = RoundedCornerShape(18.dp)) { TextButton(onClick = { showValues = !showValues }) { Text("◎", color = Color.White, fontSize = 24.sp) } }
                                }
                                Text(money(balance), color = Color.White, fontSize = 38.sp, fontWeight = FontWeight.Bold)
                                Text("Savings rate $savings% · Local offline ledger", color = Color(0xFFC4E5DD), fontSize = 15.sp)
                                Spacer(Modifier.height(12.dp))
                                HorizontalDivider(color = Color(0xFF55A998))
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Column(Modifier.weight(1f)) { Text("Income", color = Color(0xFFC4E5DD), fontSize = 15.sp); Text(money(income), color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Bold) }
                                    Column(Modifier.weight(1f)) { Text("Expenses", color = Color(0xFFC4E5DD), fontSize = 15.sp); Text(money(expense), color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Bold) }
                                }
                                Column { Text("Monthly EMI load", color = Color(0xFFC4E5DD), fontSize = 15.sp); Text(money(emiValue), color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Bold) }
                                Button(onClick = { showAdd = true }, colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color(0xFF0B705F)), shape = RoundedCornerShape(13.dp)) { Text("＋  Add entry", fontSize = 17.sp) }
                                OutlinedButton(onClick = { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }, colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White), shape = RoundedCornerShape(13.dp)) { Text("▤  Enable UPI tracking", fontSize = 16.sp) }
                            }
                        }
                    }
                    item {
                        Card(shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
                            Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                                Text("Monthly budget", color = Color(0xFF172126), fontWeight = FontWeight.Bold, fontSize = 18.sp)
                                OutlinedTextField(value = budget, onValueChange = { budget = it; p.edit().putString("budget", it).apply() }, modifier = Modifier.fillMaxWidth(), label = { Text("Budget limit (₹)") }, singleLine = true)
                                LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().height(7.dp))
                                Text("Spent " + money(expense) + if (budgetValue > 0) " of " + money(budgetValue) else "", color = Color(0xFF71817D), fontSize = 12.sp)
                                OutlinedTextField(value = emi, onValueChange = { emi = it; p.edit().putString("emi", it).apply() }, modifier = Modifier.fillMaxWidth(), label = { Text("Monthly EMI total (₹)") }, singleLine = true)
                            }
                        }
                    }
                    item { Text("Recent transactions", color = Color(0xFF172126), fontSize = 19.sp, fontWeight = FontWeight.Bold) }
                    if (rows.isEmpty()) item { Text("No transactions yet. Add an entry or enable UPI tracking.", color = Color(0xFF71817D)) }
                    else items(rows.take(60)) { tx ->
                        Card(shape = RoundedCornerShape(15.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
                            Row(Modifier.fillMaxWidth().padding(15.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                Column(Modifier.weight(1f)) { Text(tx.category.ifBlank { "Transaction" }, color = Color(0xFF172126), fontWeight = FontWeight.SemiBold); Text(tx.date + " · " + tx.source, color = Color(0xFF71817D), fontSize = 11.sp) }
                                Text((if (tx.type == "Income") "+" else "−") + money(tx.amount), color = if (tx.type == "Income") Color(0xFF117C68) else Color(0xFFD45E55), fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
                1 -> LazyColumn(Modifier.weight(1f).padding(16.dp)) { if (rows.isEmpty()) item { Text("No transactions recorded yet.") } else items(rows) { tx -> Text(tx.date + " · " + tx.category + " · " + money(tx.amount), Modifier.padding(vertical = 8.dp)) } }
                2 -> Column(Modifier.weight(1f).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Monthly spending limit", fontWeight = FontWeight.Bold, fontSize = 20.sp)
                    OutlinedTextField(value = budget, onValueChange = { budget = it; p.edit().putString("budget", it).apply() }, label = { Text("Budget amount (₹)") }, modifier = Modifier.fillMaxWidth())
                    Text("Spent " + money(expense) + " · Remaining " + money((budgetValue - expense).coerceAtLeast(0.0)))
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                }
                3 -> Column(Modifier.weight(1f).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Monthly report", fontSize = 21.sp, fontWeight = FontWeight.Bold)
                    Text("Income  " + money(income)); Text("Expenses  " + money(expense)); Text("Net cashflow  " + money(balance)); Text("EMI load  " + money(emiValue))
                    if (Build.VERSION.SDK_INT >= 33) OutlinedButton(onClick = { notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS) }) { Text("Enable 6 AM report notification") }
                }
                else -> Column(Modifier.weight(1f).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text("Settings & tracking", fontSize = 21.sp, fontWeight = FontWeight.Bold)
                    Button(onClick = { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }) { Text("Manage UPI notification access") }
                    if (Build.VERSION.SDK_INT >= 33) OutlinedButton(onClick = { notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS) }) { Text("Allow daily report notifications") }
                    Text("Your transaction ledger is stored locally on this device.")
                }
            }
            Row(Modifier.fillMaxWidth().background(Color.White).padding(vertical = 5.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                listOf("⌂" to "Home", "☷" to "Activity", "▣" to "Budgets", "▥" to "Reports", "•••" to "More").forEachIndexed { index, pair ->
                    TextButton(onClick = { tab = index }, contentPadding = PaddingValues(horizontal = 4.dp, vertical = 3.dp)) {
                        Column(horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally) {
                            Text(pair.first, color = if (tab == index) Color(0xFF117C68) else Color(0xFF6D7774), fontSize = 22.sp, fontWeight = FontWeight.Bold)
                            Text(pair.second, color = if (tab == index) Color(0xFF117C68) else Color(0xFF6D7774), fontSize = 11.sp)
                        }
                    }
                }
            }
        }
    }
    if (showAdd) AlertDialog(
        onDismissRequest = { showAdd = false }, title = { Text("Add entry") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = type == "Expense", onClick = { type = "Expense" }, label = { Text("Expense") })
                FilterChip(selected = type == "Income", onClick = { type = "Income" }, label = { Text("Income") })
            }
            OutlinedTextField(value = amount, onValueChange = { amount = it }, label = { Text("Amount (₹)") }, singleLine = true)
            OutlinedTextField(value = category, onValueChange = { category = it }, label = { Text("Category") }, singleLine = true)
        } },
        confirmButton = { TextButton(onClick = {
            val v = amount.toDoubleOrNull()
            if (v != null && v > 0) {
                val a = JSONArray(p.getString("tx", "[]"))
                a.put(JSONObject().put("id", UUID.randomUUID().toString()).put("date", SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())).put("type", type).put("amount", v).put("category", category).put("source", "Manual"))
                p.edit().putString("tx", a.toString()).apply()
                amount = ""; refresh++; showAdd = false
            }
        }) { Text("Save") } },
        dismissButton = { TextButton(onClick = { showAdd = false }) { Text("Cancel") } }
    )
}
@Composable
private fun MetricTile(label: String, value: Double, valueColor: Color, modifier: Modifier) {
    Column(modifier = modifier.background(Color(0xFF263550), RoundedCornerShape(16.dp)).padding(12.dp)) {
        Text(label, color = Color(0xFFB9C4D7), fontSize = 11.sp)
        Text("₹%,.0f".format(value), color = valueColor, fontSize = 18.sp, fontWeight = FontWeight.Bold)
    }
}