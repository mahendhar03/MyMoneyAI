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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.*

private val Emerald = Color(0xFF0E7C66)
private val Orange = Color(0xFFC2410C)
private val CanvasLight = Color(0xFFF6F8F7)
private val Ink = Color(0xFF11181C)
private val MutedInk = Color(0xFF5B6B68)
private val BorderLight = Color(0xFFE2E8E6)

class MainActivity : ComponentActivity() {
    private val prefs by lazy { getSharedPreferences("mymoney", MODE_PRIVATE) }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        makeChannel(this)
        setDailyAlarm(this)
        setContent { MyMoneyApp(prefs) }
    }
}
private fun inr(value: Double): String = NumberFormat.getCurrencyInstance(Locale("en", "IN")).apply { maximumFractionDigits = 0 }.format(value)
private fun today(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
private fun currentMonth(): String = SimpleDateFormat("yyyy-MM", Locale.US).format(Date())
private fun parseTransactions(p: android.content.SharedPreferences): List<MoneyTx> {
    val a = JSONArray(p.getString("tx", "[]"))
    return (0 until a.length()).mapNotNull { i ->
        val o = a.optJSONObject(i) ?: return@mapNotNull null
        MoneyTx(o.optString("id", UUID.randomUUID().toString()), o.optString("date", today()),
            o.optString("type", "Expense"), o.optDouble("amount", 0.0), o.optString("merchant", o.optString("category", "Transaction")),
            o.optString("category", "General"), o.optString("method", "Manual"), o.optString("utr", ""), o.optLong("createdAt", System.currentTimeMillis()))
    }.sortedByDescending { it.date }
}
private fun saveTransactions(p: android.content.SharedPreferences, rows: List<MoneyTx>) {
    val a = JSONArray()
    rows.forEach { t -> a.put(JSONObject().put("id",t.id).put("date",t.date).put("type",t.type).put("amount",t.amount)
        .put("merchant",t.merchant).put("category",t.category).put("method",t.method).put("utr",t.utr).put("createdAt",t.createdAt)) }
    p.edit().putString("tx", a.toString()).apply()
}
private data class MoneyTx(val id:String,val date:String,val type:String,val amount:Double,val merchant:String,val category:String,val method:String,val utr:String,val createdAt:Long=System.currentTimeMillis())
private data class Loan(val id:String,val name:String,val principal:Double,val outstanding:Double,val emi:Double,val dueDay:Int,val months:Int)

fun makeChannel(c: Context) {
    if (Build.VERSION.SDK_INT >= 26) c.getSystemService(NotificationManager::class.java)
        .createNotificationChannel(NotificationChannel("daily", "Daily financial report", NotificationManager.IMPORTANCE_DEFAULT))
}
fun setDailyAlarm(c: Context) {
    val am = c.getSystemService(AlarmManager::class.java)
    val pi = PendingIntent.getBroadcast(c, 7, Intent(c, DailyReportReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    val cal = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY,6);set(Calendar.MINUTE,0);set(Calendar.SECOND,0);set(Calendar.MILLISECOND,0);if(timeInMillis<=System.currentTimeMillis())add(Calendar.DAY_OF_YEAR,1) }
    try { if (Build.VERSION.SDK_INT >= 23) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,cal.timeInMillis,pi) else am.setExact(AlarmManager.RTC_WAKEUP,cal.timeInMillis,pi) }
    catch (_: SecurityException) { am.set(AlarmManager.RTC_WAKEUP,cal.timeInMillis,pi) }
}
class DailyReportReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent?) {
        val rows = parseTransactions(c.getSharedPreferences("mymoney",0))
        val d = SimpleDateFormat("yyyy-MM-dd",Locale.US).format(Calendar.getInstance().apply{add(Calendar.DAY_OF_YEAR,-1)}.time)
        val yesterday = rows.filter { it.date == d }
        val spent = yesterday.filter{it.type=="Expense"}.sumOf{it.amount}
        val received = yesterday.filter{it.type=="Income"}.sumOf{it.amount}
        val n = NotificationCompat.Builder(c,"daily").setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("MyMoney AI · Yesterday's report").setContentText("Spent ${inr(spent)} · Received ${inr(received)} · Net ${inr(received-spent)}")
            .setAutoCancel(true).build()
        if(Build.VERSION.SDK_INT<33 || ContextCompat.checkSelfPermission(c,Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED)
            c.getSystemService(NotificationManager::class.java).notify(7,n)
        setDailyAlarm(c)
    }
}
class BootReceiver : BroadcastReceiver() { override fun onReceive(c:Context,i:Intent?) { setDailyAlarm(c) } }

@Composable
private fun MyMoneyApp(p: android.content.SharedPreferences) {
    var tab by remember { mutableIntStateOf(0) }
    var refresh by remember { mutableIntStateOf(0) }
    var dark by remember { mutableStateOf(p.getBoolean("dark",false)) }
    var hidden by remember { mutableStateOf(p.getBoolean("hide",false)) }
    var addOpen by remember { mutableStateOf(false) }
    var editTx by remember { mutableStateOf<MoneyTx?>(null) }
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf("All") }
    var categoryFilter by remember { mutableStateOf("All categories") }
    var methodFilter by remember { mutableStateOf("All methods") }
    var budget by remember { mutableStateOf(p.getString("budget","") ?: "") }
    var budgetCategory by remember { mutableStateOf(p.getString("budget_category","Food & Dining") ?: "Food & Dining") }
    var loanName by remember { mutableStateOf("") }
    var loanPrincipal by remember { mutableStateOf("") }
    var loanOutstanding by remember { mutableStateOf("") }
    var loanEmi by remember { mutableStateOf("") }
    var loanDue by remember { mutableStateOf("5") }
    var smsText by remember { mutableStateOf("") }
    var smsConsent by remember { mutableStateOf(p.getBoolean("sms_consent",false)) }
    var showLoanForm by remember { mutableStateOf(false) }
    var timeframe by remember { mutableStateOf("Monthly") }
    var toast by remember { mutableStateOf("") }
    val context = androidx.compose.ui.platform.LocalContext.current
    // Refresh the Compose ledger whenever the notification listener writes a new transaction.
    DisposableEffect(p) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "tx" || key == "listener_status") refresh++
        }
        p.registerOnSharedPreferenceChangeListener(listener)
        onDispose { p.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val restorePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                val raw = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: error("Cannot read backup")
                val array = if (raw.trim().startsWith("[")) JSONArray(raw) else JSONObject(raw).optJSONArray("transactions") ?: JSONArray()
                val restored = (0 until array.length()).mapNotNull { i ->
                    val o = array.optJSONObject(i) ?: return@mapNotNull null
                    val amount = o.optDouble("amount", 0.0)
                    if (amount <= 0) return@mapNotNull null
                    MoneyTx(o.optString("id", UUID.randomUUID().toString()),o.optString("date",today()),o.optString("type","Expense"),amount,
                        o.optString("merchant","Restored entry"),o.optString("category","General"),o.optString("method","Manual"),o.optString("utr",""),o.optLong("createdAt",System.currentTimeMillis()))
                }
                require(restored.isNotEmpty()) { "No valid transactions found" }
                saveTransactions(p,restored); refresh++; toast = "Restored " + restored.size + " transactions"
            }.onFailure { toast = "Restore failed: " + (it.message ?: "Invalid backup") }
        }
    }
    val rows = remember(refresh) { parseTransactions(p) }
    val monthRows = rows.filter { it.date.startsWith(currentMonth()) }
    val income = monthRows.filter{it.type=="Income"}.sumOf{it.amount}
    val expense = monthRows.filter{it.type=="Expense"}.sumOf{it.amount}
    val net = income-expense
    val emiTotal = p.getString("emi_total","0")?.toDoubleOrNull() ?: 0.0
    val budgetTotal = budget.toDoubleOrNull() ?: 0.0
    val pct = if(budgetTotal>0)(expense/budgetTotal).toFloat() else 0f
    val yesterdayKey = SimpleDateFormat("yyyy-MM-dd",Locale.US).format(Calendar.getInstance().apply{add(Calendar.DAY_OF_YEAR,-1)}.time)
    val yesterday = rows.filter{it.date==yesterdayKey}
    val ySpent = yesterday.filter{it.type=="Expense"}.sumOf{it.amount}
    val yReceived = yesterday.filter{it.type=="Income"}.sumOf{it.amount}
    val categories = monthRows.filter{it.type=="Expense"}.groupBy{it.category}.mapValues{e->e.value.sumOf{it.amount}}
    val filtered = rows.filter { t ->
        (filter=="All" || t.type==filter) &&
        (categoryFilter=="All categories" || t.category==categoryFilter) &&
        (methodFilter=="All methods" || t.method==methodFilter) &&
        listOf(t.merchant,t.category,t.utr).any{it.contains(query,true)}
    }
    val bg = if(dark) Color(0xFF0B1114) else CanvasLight
    val card = if(dark) Color(0xFF131B20) else Color.White
    val ink = if(dark) Color(0xFFE6ECEA) else Ink
    val muted = if(dark) Color(0xFF98A8A5) else MutedInk
    val line = if(dark) Color(0xFF24323A) else BorderLight
    val brand = if(dark) Color(0xFF2CC39F) else Emerald
    val scheme = if(dark) darkColorScheme(primary=brand,background=bg,surface=card,onSurface=ink) else lightColorScheme(primary=brand,background=bg,surface=card,onSurface=ink)
    fun shown(v:Double) = if(hidden) "₹ •••••" else inr(v)
    MaterialTheme(colorScheme=scheme) {
        Scaffold(containerColor=bg, topBar={
            Row(Modifier.fillMaxWidth().height(54.dp).background(card).padding(horizontal=16.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween) {
                Text("MyMoney AI",fontSize=20.sp,fontWeight=FontWeight.Bold,color=ink)
                Button(onClick={editTx=null;addOpen=true},modifier=Modifier.height(44.dp),contentPadding=PaddingValues(horizontal=18.dp)) { Text("+ Add") }
            }
        },bottomBar={
            NavigationBar(containerColor=card,tonalElevation=0.dp) {
                val names=listOf("Home","Activity","Budgets","Reports","More")
                val icons=listOf(Icons.Filled.Home,Icons.Filled.List,Icons.Filled.AccountBalance,Icons.Filled.Info,Icons.Filled.Settings)
                names.forEachIndexed { i,n -> NavigationBarItem(selected=tab==i,onClick={tab=i},icon={Icon(icons[i],null)},label={Text(n,fontSize=10.sp)},alwaysShowLabel=true) }
            }
        },snackbarHost={ SnackbarHost(remember { SnackbarHostState() }) }) { pad ->
            Column(Modifier.fillMaxSize().padding(pad)) {
                when(tab) {
                    0 -> LazyColumn(contentPadding=PaddingValues(16.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
                        item {
                            val listenerStatus = p.getString("listener_status", "Not checked") ?: "Not checked"
                            val listenerApp = p.getString("last_notification_app", "") ?: ""
                            val enabledListeners = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners").orEmpty()
                            val accessEnabled = enabledListeners.contains(context.packageName)
                            SectionCard(card,line) {
                                Text("UPI tracking diagnostics",fontWeight=FontWeight.Bold,color=ink)
                                Text(if(accessEnabled) "Notification access: Enabled" else "Notification access: OFF — enable it below",color=if(accessEnabled) brand else Orange)
                                Text("Listener: $listenerStatus",color=ink)
                                if(listenerApp.isNotBlank()) Text("Last app: $listenerApp",color=muted,fontSize=12.sp)
                                Text("Make a new test UPI payment. MyMoney AI only reads posted notifications; it cannot import older transactions.",color=muted,fontSize=12.sp)
                                Button(onClick={context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))}) { Text("Open notification access settings") }
                            }
                        }
                        item { Column(verticalArrangement=Arrangement.spacedBy(12.dp)) {
                            Text("Overview",fontSize=25.sp,fontWeight=FontWeight.Bold,color=ink)
                            Card(colors=CardDefaults.cardColors(containerColor=brand),shape=RoundedCornerShape(22.dp)) {
                                Column(Modifier.fillMaxWidth().padding(20.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
                                        Text("NET CASHFLOW · THIS MONTH",color=Color.White.copy(alpha=.82f),fontSize=12.sp,fontWeight=FontWeight.SemiBold)
                                        IconButton(onClick={hidden=!hidden;p.edit().putBoolean("hide",hidden).apply()}) { Text("◉",color=Color.White,fontSize=20.sp) }
                                    }
                                    Text(shown(net),fontSize=34.sp,fontWeight=FontWeight.Bold,color=Color.White)
                                    Text("Savings rate  ${if(income>0)((net/income)*100).toInt() else 0}%",color=Color.White.copy(alpha=.9f))
                                    HorizontalDivider(color=Color.White.copy(alpha=.25f))
                                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                                        Metric("Income",shown(income),Color.White)
                                        Metric("Expenses",shown(expense),Color.White)
                                        Metric("EMI load",shown(emiTotal),Color.White)
                                    }
                                    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                                        Button(onClick={editTx=null;addOpen=true},colors=ButtonDefaults.buttonColors(containerColor=Color.White,contentColor=brand)) { Text("＋ Add entry") }
                                        OutlinedButton(onClick={context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))},colors=ButtonDefaults.outlinedButtonColors(contentColor=Color.White)) { Text("UPI tracking") }
                                    }
                                }
                            }
                        } }
                        item { SectionCard(card,line) {
                            Text("Yesterday's 6:00 AM report",fontWeight=FontWeight.Bold,fontSize=17.sp,color=ink)
                            Text("Spent ${shown(ySpent)}  ·  Received ${shown(yReceived)}",color=ink)
                            Text("${yesterday.size} transactions · Net ${shown(yReceived-ySpent)}",color=muted,fontSize=13.sp)
                            TextButton(onClick={sendReport(context,ySpent,yReceived,yesterday.size)}) { Text("Send alert") }
                        } }
                        item { SectionCard(card,line) {
                            Text("Monthly budget",fontWeight=FontWeight.Bold,color=ink)
                            Text("${shown(expense)} spent of ${if(budgetTotal>0)shown(budgetTotal) else "not set"}",color=muted,fontSize=13.sp)
                            LinearProgressIndicator(progress={pct.coerceIn(0f,1f)},modifier=Modifier.fillMaxWidth())
                            Text(if(pct>1)"Over budget" else if(pct>=.8f)"Near limit" else "Within budget",color=if(pct>1)Color(0xFFDC2626) else if(pct>=.8f)Color(0xFFB45309) else brand,fontSize=12.sp)
                        } }
                        item { SectionCard(card,line) {
                            Text("Outstanding loans",fontWeight=FontWeight.Bold,color=ink)
                            Text(shown(p.getString("loan_outstanding","0")?.toDoubleOrNull()?:0.0),fontSize=24.sp,fontWeight=FontWeight.Bold,color=ink)
                            Text("Monthly EMI ${shown(emiTotal)}",color=muted,fontSize=13.sp)
                            TextButton(onClick={tab=2}) { Text("Manage loans") }
                        } }
                        item { Text("Recent activity",fontSize=18.sp,fontWeight=FontWeight.Bold,color=ink) }
                        items(rows.take(6),key={it.id}) { tx -> TransactionRow(tx,ink,muted,brand,hidden,{editTx=tx;addOpen=true},{ val updated=rows.filterNot{it.id==tx.id};saveTransactions(p,updated);refresh++ }) }
                    }
                    1 -> LazyColumn(contentPadding=PaddingValues(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                        item { Text("Activity",fontSize=25.sp,fontWeight=FontWeight.Bold,color=ink) }
                        item { OutlinedTextField(query,{query=it},Modifier.fillMaxWidth(),label={Text("Search merchant, category or UTR")},singleLine=true) }
                        item { Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) { listOf("All","Expense","Income").forEach{v->FilterChip(selected=filter==v,onClick={filter=v},label={Text(v)})} } }
                        item { Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                            var catMenu by remember { mutableStateOf(false) }
                            Box { OutlinedButton(onClick={catMenu=true}){Text(categoryFilter, maxLines=1)};DropdownMenu(catMenu,{catMenu=false}){(listOf("All categories")+rows.map{it.category}.distinct()).forEach{DropdownMenuItem(text={Text(it)},onClick={categoryFilter=it;catMenu=false})}} }
                            var methodMenu by remember { mutableStateOf(false) }
                            Box { OutlinedButton(onClick={methodMenu=true}){Text(methodFilter,maxLines=1)};DropdownMenu(methodMenu,{methodMenu=false}){(listOf("All methods","UPI","Bank Transfer","Card","Cash","EMI","Manual")).forEach{DropdownMenuItem(text={Text(it)},onClick={methodFilter=it;methodMenu=false})}} }
                        } }
                        item { OutlinedButton(onClick={exportCsv(context,filtered)}) { Text("Export CSV") } }
                        items(filtered,key={it.id}) { tx -> TransactionRow(tx,ink,muted,brand,hidden,{editTx=tx;addOpen=true},{saveTransactions(p,rows.filterNot{it.id==tx.id});refresh++}) }
                        if(filtered.isEmpty()) item { Text("No matching transactions.",color=muted) }
                    }
                    2 -> LazyColumn(contentPadding=PaddingValues(16.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
                        item { Text("Budgets & loans",fontSize=25.sp,fontWeight=FontWeight.Bold,color=ink) }
                        item { SectionCard(card,line) {
                            Text("Monthly budget",fontWeight=FontWeight.Bold,color=ink)
                            OutlinedTextField(budget,{budget=it;p.edit().putString("budget",it).apply()},Modifier.fillMaxWidth(),label={Text("Total monthly limit (₹)")},singleLine=true)
                            Text("${shown(expense)} spent · ${shown((budgetTotal-expense).coerceAtLeast(0.0))} remaining",color=muted)
                            LinearProgressIndicator(progress={pct.coerceIn(0f,1f)},modifier=Modifier.fillMaxWidth())
                            Text(if(pct>1)"Over budget" else if(pct>=.8)"Near limit" else "Within budget",color=if(pct>1)Color(0xFFDC2626) else if(pct>=.8)Color(0xFFB45309) else brand)
                            OutlinedTextField(budgetCategory,{budgetCategory=it;p.edit().putString("budget_category",it).apply()},Modifier.fillMaxWidth(),label={Text("Budget category")})
                        } }
                        item { SectionCard(card,line) {
                            Text("EMIs & loans",fontWeight=FontWeight.Bold,color=ink)
                            Text("Outstanding ${shown(p.getString("loan_outstanding","0")?.toDoubleOrNull()?:0.0)} · Monthly EMI ${shown(emiTotal)}",color=muted)
                            OutlinedButton(onClick={showLoanForm=!showLoanForm}) { Text(if(showLoanForm)"Close loan form" else "＋ Add loan") }
                            if(showLoanForm) {
                                OutlinedTextField(loanName,{loanName=it},Modifier.fillMaxWidth(),label={Text("Loan name")})
                                OutlinedTextField(loanPrincipal,{loanPrincipal=it},Modifier.fillMaxWidth(),label={Text("Original principal (₹)")})
                                OutlinedTextField(loanOutstanding,{loanOutstanding=it},Modifier.fillMaxWidth(),label={Text("Outstanding principal (₹)")})
                                OutlinedTextField(loanEmi,{loanEmi=it},Modifier.fillMaxWidth(),label={Text("Monthly EMI (₹)")})
                                OutlinedTextField(loanDue,{loanDue=it},Modifier.fillMaxWidth(),label={Text("Due day (1–28)")})
                                Button(onClick={val o=loanOutstanding.toDoubleOrNull();val e=loanEmi.toDoubleOrNull();if(loanName.isNotBlank()&&o!=null&&e!=null){p.edit().putString("loan_name",loanName).putString("loan_outstanding",o.toString()).putString("emi_total",e.toString()).putString("loan_principal",loanPrincipal).putString("loan_due",loanDue).apply();showLoanForm=false;refresh++}}){Text("Save loan")}
                            }
                            if((p.getString("loan_name","")?:"").isNotBlank()) {
                                Text(p.getString("loan_name","Loan")?:"Loan",fontWeight=FontWeight.SemiBold,color=ink)
                                Text("Outstanding ${shown(p.getString("loan_outstanding","0")?.toDoubleOrNull()?:0.0)} · EMI ${shown(emiTotal)}",color=muted)
                                Button(onClick={val o=(p.getString("loan_outstanding","0")?.toDoubleOrNull()?:0.0);val next=(o-emiTotal).coerceAtLeast(0.0);p.edit().putString("loan_outstanding",next.toString()).apply();val updated=rows+MoneyTx(UUID.randomUUID().toString(),today(),"Expense",emiTotal,"Loan EMI","EMI","EMI","");saveTransactions(p,updated);refresh++}){Text("Mark EMI paid")}
                            }
                        } }
                    }
                    3 -> LazyColumn(contentPadding=PaddingValues(16.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
                        item { Text("Reports",fontSize=25.sp,fontWeight=FontWeight.Bold,color=ink) }
                        item { Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){listOf("Daily","Weekly","Monthly").forEach{v->FilterChip(selected=timeframe==v,onClick={timeframe=v},label={Text(v)})}} }
                        val chosen=when(timeframe){"Daily"->rows.filter{it.date==today()};"Weekly"->rows.filter{it.date>=SimpleDateFormat("yyyy-MM-dd",Locale.US).format(Calendar.getInstance().apply{add(Calendar.DAY_OF_YEAR,-6)}.time)};else->monthRows}
                        val inc=chosen.filter{it.type=="Income"}.sumOf{it.amount};val exp=chosen.filter{it.type=="Expense"}.sumOf{it.amount}
                        item { SectionCard(card,line) { Text("$timeframe summary",fontWeight=FontWeight.Bold,color=ink);Text("Income ${shown(inc)}",color=brand);Text("Expenses ${shown(exp)}",color=Color(0xFFC2410C));Text("Net ${shown(inc-exp)}",fontWeight=FontWeight.Bold,color=ink);Text("${chosen.size} transactions",color=muted) } }
                        item { SectionCard(card,line) {
                            Text("Income vs expense",fontWeight=FontWeight.Bold,color=ink)
                            Row(verticalAlignment=Alignment.CenterVertically){Text("Income",Modifier.width(70.dp),color=muted);LinearProgressIndicator(progress={if(maxOf(inc,exp)>0)(inc/maxOf(inc,exp)).toFloat() else 0f},modifier=Modifier.weight(1f),color=brand)}
                            Row(verticalAlignment=Alignment.CenterVertically){Text("Expense",Modifier.width(70.dp),color=muted);LinearProgressIndicator(progress={if(maxOf(inc,exp)>0)(exp/maxOf(inc,exp)).toFloat() else 0f},modifier=Modifier.weight(1f),color=Orange)}
                        } }
                        item { SectionCard(card,line) { Text("Spending by category",fontWeight=FontWeight.Bold,color=ink);categories.toList().sortedByDescending{it.second}.forEach{(name,value)->Text("$name · ${shown(value)}",color=ink);LinearProgressIndicator(progress={if(exp>0)(value/exp).toFloat() else 0f},modifier=Modifier.fillMaxWidth(),color=Orange)} } }
                        item { OutlinedButton(onClick={exportText(context,chosen,timeframe)}){Text("Download report (.txt)") } }
                        item { SectionCard(card,line) {
                            Text("Daily report scheduler",fontWeight=FontWeight.Bold,color=ink)
                            Text("Scheduled for 6:00 AM · Yesterday's summary",color=muted)
                            if(Build.VERSION.SDK_INT>=33) Button(onClick={permission.launch(Manifest.permission.POST_NOTIFICATIONS)}){Text("Allow notifications")}
                            OutlinedButton(onClick={sendReport(context,ySpent,yReceived,yesterday.size)}){Text("Preview notification")}
                        } }
                    }
                    else -> LazyColumn(contentPadding=PaddingValues(16.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
                        item { Text("More",fontSize=25.sp,fontWeight=FontWeight.Bold,color=ink) }
                        item { SectionCard(card,line) {
                            Text("SMS auto-track",fontWeight=FontWeight.Bold,color=ink)
                            Text("Paste bank/UPI alerts to parse locally. MyMoney AI does not request SMS access or upload messages.",color=muted)
                            Row(verticalAlignment=Alignment.CenterVertically){Checkbox(smsConsent,{smsConsent=it;p.edit().putBoolean("sms_consent",it).apply()});Text("I consent to local parsing of pasted alerts",color=ink)}
                            OutlinedTextField(smsText,{smsText=it},Modifier.fillMaxWidth(),label={Text("Paste one or more transaction alerts")},minLines=4)
                            Button(enabled=smsConsent,onClick={val parsed=parsePastedSms(smsText);val fresh=parsed.filterNot{n->rows.any{o->o.utr.isNotBlank()&&o.utr==n.utr}};saveTransactions(p,rows+fresh);refresh++;toast="${fresh.size} imported · ${parsed.size-fresh.size} duplicates skipped";smsText=""}){Text("Review & import") }
                            Text(toast,color=muted,fontSize=12.sp)
                        } }
                        item { SectionCard(card,line) {
                            Text("Privacy & settings",fontWeight=FontWeight.Bold,color=ink)
                            Text("Offline-first: entries stay on this device. Never enter a UPI PIN, OTP, CVV or bank password.",color=muted)
                            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween){Text("Dark theme",color=ink);Switch(dark,{dark=it;p.edit().putBoolean("dark",it).apply()})}
                            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween){Text("Hide balances",color=ink);Switch(hidden,{hidden=it;p.edit().putBoolean("hide",it).apply()})}
                            OutlinedButton(onClick={exportBackup(context,rows,p)}){Text("Export JSON backup")}
                            OutlinedButton(onClick={restorePicker.launch(arrayOf("application/json","text/*"))}){Text("Restore from JSON file")}
                            Text(toast,color=muted,fontSize=12.sp)
                            OutlinedButton(onClick={p.edit().clear().apply();refresh++;toast="Local data erased"}){Text("Erase all data") }
                        } }
                    }
                }
            }
        }
    }
    if(addOpen) TransactionDialog(editTx,rows,{addOpen=false;editTx=null},{saved->saveTransactions(p,if(editTx==null)rows+saved else rows.map{if(it.id==saved.id)saved else it});refresh++;addOpen=false;editTx=null},{id->saveTransactions(p,rows.filterNot{it.id==id});refresh++;addOpen=false;editTx=null})
}

@Composable private fun Metric(label:String,value:String,color:Color){Column(Modifier.widthIn(max=112.dp)){Text(label,color=color.copy(alpha=.8f),fontSize=11.sp);Text(value,color=color,fontSize=15.sp,fontWeight=FontWeight.Bold,maxLines=1,overflow=TextOverflow.Ellipsis)}}
@Composable private fun SectionCard(card:Color,line:Color,content:@Composable ColumnScope.()->Unit){Card(colors=CardDefaults.cardColors(containerColor=card),border=androidx.compose.foundation.BorderStroke(1.dp,line),shape=RoundedCornerShape(16.dp)){Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp),content=content)}}
@Composable private fun TransactionRow(tx:MoneyTx,ink:Color,muted:Color,brand:Color,hidden:Boolean,onEdit:()->Unit,onDelete:()->Unit){
    Card(shape=RoundedCornerShape(14.dp),border=androidx.compose.foundation.BorderStroke(1.dp,if(ink==Ink)BorderLight else Color(0xFF24323A)),colors=CardDefaults.cardColors(containerColor=if(ink==Ink)Color.White else Color(0xFF131B20))) {
        Row(Modifier.fillMaxWidth().clickable{onEdit()}.padding(12.dp),verticalAlignment=Alignment.CenterVertically) {
            Surface(shape=CircleShape,color=if(tx.type=="Income")brand.copy(alpha=.12f) else Orange.copy(alpha=.12f),modifier=Modifier.size(38.dp)){Box(contentAlignment=Alignment.Center){Icon(if(tx.type=="Income")Icons.Filled.ArrowBack else Icons.Filled.ArrowForward,null,tint=if(tx.type=="Income")brand else Orange)}}
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) { Text(tx.merchant,color=ink,fontWeight=FontWeight.SemiBold,maxLines=1);Text("${tx.category} · ${tx.method} · ${tx.date}",color=muted,fontSize=11.sp,maxLines=2) }
            Text((if(tx.type=="Income")"+" else "−")+(if(hidden)"₹•••••" else inr(tx.amount)),color=if(tx.type=="Income")brand else Orange,fontWeight=FontWeight.Bold,fontSize=13.sp)
            IconButton(onClick=onDelete,modifier=Modifier.size(40.dp)){Icon(Icons.Filled.Delete,"Delete",tint=muted)}
        }
    }
}
@Composable private fun TransactionDialog(existing:MoneyTx?,rows:List<MoneyTx>,onDismiss:()->Unit,onSave:(MoneyTx)->Unit,onDelete:(String)->Unit){
    var type by remember{mutableStateOf(existing?.type?:"Expense")}
    var amount by remember{mutableStateOf(existing?.amount?.toString()?:"")}
    var merchant by remember{mutableStateOf(existing?.merchant?:"")}
    var category by remember{mutableStateOf(existing?.category?:"General")}
    var method by remember{mutableStateOf(existing?.method?:"UPI")}
    var utr by remember{mutableStateOf(existing?.utr?:"")}
    val duplicate=rows.any{it.id!=existing?.id && ((utr.isNotBlank()&&it.utr.equals(utr.trim(),true)) ||
        (it.amount==(amount.toDoubleOrNull()?:-1.0)&&it.merchant.trim().equals(merchant.trim(),true)&&
        kotlin.math.abs(System.currentTimeMillis()-it.createdAt)<=15*60*1000L))}
    AlertDialog(onDismissRequest=onDismiss,title={Text(if(existing==null)"Add transaction" else "Edit transaction")},text={Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){listOf("Expense","Income").forEach{FilterChip(selected=type==it,onClick={type=it},label={Text(it)})}}
        OutlinedTextField(amount,{amount=it},Modifier.fillMaxWidth(),label={Text("Amount (₹)")},singleLine=true)
        OutlinedTextField(merchant,{merchant=it},Modifier.fillMaxWidth(),label={Text("Merchant / title")},singleLine=true)
        OutlinedTextField(category,{category=it},Modifier.fillMaxWidth(),label={Text("Category")},singleLine=true)
        OutlinedTextField(method,{method=it},Modifier.fillMaxWidth(),label={Text("Payment method")},singleLine=true)
        OutlinedTextField(utr,{utr=it},Modifier.fillMaxWidth(),label={Text("UTR / reference (optional)")},singleLine=true)
        if(duplicate)Text("Possible duplicate: matching UTR or same merchant and amount within 15 minutes.",color=Color(0xFFB45309),fontSize=12.sp)
    }},confirmButton={TextButton(onClick={val v=amount.toDoubleOrNull();if(v!=null&&v>0&&merchant.isNotBlank())onSave(MoneyTx(existing?.id?:UUID.randomUUID().toString(),existing?.date?:today(),type,v,merchant,category,method,utr))}){Text("Save")}},dismissButton={Row{if(existing!=null)TextButton(onClick={onDelete(existing.id)}){Text("Delete")};TextButton(onClick=onDismiss){Text("Cancel")}}})
}
private fun sendReport(c:Context,spent:Double,received:Double,count:Int){makeChannel(c);val n=NotificationCompat.Builder(c,"daily").setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle("MyMoney AI · Yesterday").setContentText("Spent ${inr(spent)} · Received ${inr(received)} · ${count} transactions").build();if(Build.VERSION.SDK_INT<33||ContextCompat.checkSelfPermission(c,Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED)c.getSystemService(NotificationManager::class.java).notify(8,n)}
private fun exportCsv(c:Context,rows:List<MoneyTx>){val s=buildString{append("Date,Type,Merchant,Category,Method,Amount,UTR\n");rows.forEach{append("${it.date},${it.type},\"${it.merchant.replace("\"","") }\",\"${it.category}\",${it.method},${it.amount},${it.utr}\n")}};shareText(c,s,"text/csv","MyMoney AI transactions.csv")}
private fun exportText(c:Context,rows:List<MoneyTx>,period:String){val s=buildString{append("MyMoney AI · $period report\n\n");rows.forEach{append("${it.date} · ${it.type} · ${it.merchant} · ${inr(it.amount)}\n")}};shareText(c,s,"text/plain","MyMoney AI report.txt")}
private fun exportBackup(c:Context,rows:List<MoneyTx>,p:android.content.SharedPreferences){
    val root=JSONObject().put("app","MyMoney AI").put("version",2).put("exportedAt",System.currentTimeMillis())
        .put("transactions",JSONArray().also{a->rows.forEach{a.put(JSONObject().put("id",it.id).put("date",it.date).put("type",it.type).put("amount",it.amount).put("merchant",it.merchant).put("category",it.category).put("method",it.method).put("utr",it.utr).put("createdAt",it.createdAt))}})
        .put("settings",JSONObject().put("budget",p.getString("budget","")).put("dark",p.getBoolean("dark",false)).put("hide",p.getBoolean("hide",false)))
    shareText(c,root.toString(2),"application/json","MyMoney AI backup.json")
}
private fun shareText(c:Context,s:String,mime:String,title:String){val i=Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_TEXT,s).putExtra(Intent.EXTRA_TITLE,title);c.startActivity(Intent.createChooser(i,"Export MyMoney AI"))}
private fun parsePastedSms(text:String):List<MoneyTx>{
    val result=mutableListOf<MoneyTx>()
    val chunks=text.split(Regex("(?i)(?=your account|a/c|credited|debited|paid|received|txn|transaction)")).filter{it.isNotBlank()}
    chunks.forEach{line->
        val lower=line.lowercase(Locale.ROOT)
        if(listOf("otp","one time password","upi pin","cvv","password").any{it in lower})return@forEach
        val amount=Regex("""(?i)(?:rs\\.?|inr|₹)\\s*([0-9,]+(?:\\.[0-9]{1,2})?)""").find(line)?.groupValues?.get(1)?.replace(",","")?.toDoubleOrNull()?:return@forEach
        val type=when{listOf("credited","received","deposited").any{it in lower}->"Income";listOf("debited","paid","sent","spent").any{it in lower}->"Expense";else->return@forEach}
        val ref=Regex("""(?i)(?:utr|ref(?:erence)?(?: no| id)?)[\\s:.-]*([A-Z0-9]{8,})""").find(line)?.groupValues?.get(1).orEmpty()
        val merchant=Regex("""(?i)(?:to|from)\\s+([A-Za-z0-9 ._-]{2,30})""").find(line)?.groupValues?.get(1)?.trim()?: "Bank transaction"
        result.add(MoneyTx(UUID.randomUUID().toString(),today(),type,amount,merchant,"Uncategorised","UPI",ref))
    }
    return result
}
