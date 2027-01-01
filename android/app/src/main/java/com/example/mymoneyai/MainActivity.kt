package com.example.mymoneyai
import android.Manifest
import android.app.*
import android.content.*
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.database.Cursor
import android.os.Build
import android.os.Bundle
import android.provider.Telephony
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.*

class MainActivity:ComponentActivity(){
 private val prefs by lazy{getSharedPreferences("mymoney",MODE_PRIVATE)}
 override fun onCreate(savedInstanceState:Bundle?){super.onCreate(savedInstanceState);makeChannel(this);setDailyAlarm(this);setContent{MoneyScreen(prefs){importSms()}}}
 private fun importSms(){
  if(ContextCompat.checkSelfPermission(this,Manifest.permission.READ_SMS)!=PackageManager.PERMISSION_GRANTED)return
  val c:Cursor?=contentResolver.query(Telephony.Sms.Inbox.CONTENT_URI,arrayOf(Telephony.Sms.DATE,Telephony.Sms.BODY),null,null,Telephony.Sms.DATE+" DESC")
  val a=JSONArray(prefs.getString("tx","[]"));val seen=mutableSetOf<String>();for(i in 0 until a.length())seen.add(a.getJSONObject(i).optString("id"))
  c?.use{while(it.moveToNext()){val body=it.getString(1)?:continue;val p=parseBankText(body)?:continue;val id="sms:"+it.getLong(0);if(id !in seen)a.put(JSONObject().put("id",id).put("date",SimpleDateFormat("yyyy-MM-dd",Locale.US).format(Date(it.getLong(0)))).put("type",p.first).put("amount",p.second).put("category","Bank/UPI").put("note","Imported SMS; verify"))}}
  prefs.edit().putString("tx",a.toString()).apply()
 }
}
private fun parseBankText(s:String):Pair<String,Double>?{
 val l=s.lowercase(Locale.ROOT)
 if(listOf("otp","one time password","upi pin","password","verification code").any{l.contains(it)})return null
 val m=Regex("(?:rs\\.?|inr|₹)\\s*([0-9,]+(?:\\.[0-9]{1,2})?)",RegexOption.IGNORE_CASE).find(s)?:return null
 val v=m.groupValues[1].replace(",","").toDoubleOrNull()?:return null
 val t=when{listOf("debited","spent","paid","purchase","withdrawn").any{l.contains(it)}->"Expense";listOf("credited","received","deposited").any{l.contains(it)}->"Income";else->return null}
 return t to v
}
fun makeChannel(c:Context){if(Build.VERSION.SDK_INT>=26)c.getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel("daily","Daily financial report",NotificationManager.IMPORTANCE_DEFAULT))}
fun setDailyAlarm(c:Context){val am=c.getSystemService(AlarmManager::class.java);val pi=PendingIntent.getBroadcast(c,7,Intent(c,DailyReportReceiver::class.java),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE);val cal=Calendar.getInstance().apply{set(Calendar.HOUR_OF_DAY,6);set(Calendar.MINUTE,0);set(Calendar.SECOND,0);set(Calendar.MILLISECOND,0);if(timeInMillis<=System.currentTimeMillis())add(Calendar.DAY_OF_YEAR,1)};try{if(Build.VERSION.SDK_INT>=23)am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,cal.timeInMillis,pi)else am.setExact(AlarmManager.RTC_WAKEUP,cal.timeInMillis,pi)}catch(_:SecurityException){am.set(AlarmManager.RTC_WAKEUP,cal.timeInMillis,pi)}}
class DailyReportReceiver:BroadcastReceiver(){override fun onReceive(c:Context,i:Intent?){val a=JSONArray(c.getSharedPreferences("mymoney",0).getString("tx","[]"));val cal=Calendar.getInstance().apply{add(Calendar.DAY_OF_YEAR,-1)};val d=SimpleDateFormat("yyyy-MM-dd",Locale.US).format(cal.time);var income=0.0;var expense=0.0;for(n in 0 until a.length()){val o=a.getJSONObject(n);if(o.optString("date")==d){if(o.optString("type")=="Income")income+=o.optDouble("amount")else expense+=o.optDouble("amount")}};val no=NotificationCompat.Builder(c,"daily").setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle("MyMoney AI — yesterday").setContentText("Income ₹%.0f • Expenses ₹%.0f".format(income,expense)).setAutoCancel(true).build();if(Build.VERSION.SDK_INT<33||ContextCompat.checkSelfPermission(c,Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED)c.getSystemService(NotificationManager::class.java).notify(7,no);setDailyAlarm(c)}}
class BootReceiver:BroadcastReceiver(){override fun onReceive(c:Context,i:Intent?){setDailyAlarm(c)}}
@Composable fun MoneyScreen(p:SharedPreferences,onImport:()->Unit){
 val context=LocalContext.current
 var refresh by remember{mutableIntStateOf(0)};var type by remember{mutableStateOf("Expense")};var amount by remember{mutableStateOf("")};var category by remember{mutableStateOf("General")};var budget by remember{mutableStateOf(p.getString("budget","")?:"")}
 val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){if(it)onImport()}
 val rows=remember(refresh){val a=JSONArray(p.getString("tx","[]"));(0 until a.length()).map{val o=a.getJSONObject(it);Triple(o.optString("date"),o.optString("type"),o.optDouble("amount"))}.reversed()}
 val month=SimpleDateFormat("yyyy-MM",Locale.US).format(Date());val inc=rows.filter{it.first.startsWith(month)&&it.second=="Income"}.sumOf{it.third};val exp=rows.filter{it.first.startsWith(month)&&it.second=="Expense"}.sumOf{it.third}
 MaterialTheme{Surface(Modifier.fillMaxSize()){LazyColumn(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
 item{Text("MyMoney AI",style=MaterialTheme.typography.headlineMedium);Text("Offline-first • local data");Text("Monthly income ₹%.2f | expenses ₹%.2f".format(inc,exp))}
 item{Text("Add transaction",style=MaterialTheme.typography.titleLarge);Row{FilterChip(type=="Expense",{type="Expense"},{Text("Expense")});Spacer(Modifier.width(6.dp));FilterChip(type=="Income",{type="Income"},{Text("Income")})};OutlinedTextField(amount,{amount=it},label={Text("Amount ₹")});OutlinedTextField(category,{category=it},label={Text("Category")});Button(onClick={val v=amount.toDoubleOrNull();if(v!=null&&v>0){val a=JSONArray(p.getString("tx","[]"));a.put(JSONObject().put("id",UUID.randomUUID().toString()).put("date",SimpleDateFormat("yyyy-MM-dd",Locale.US).format(Date())).put("type",type).put("amount",v).put("category",category));p.edit().putString("tx",a.toString()).apply();amount="";refresh++}}){Text("Save transaction")}}
 item{Text("Monthly budget");OutlinedTextField(budget,{budget=it;p.edit().putString("budget",it).apply()},label={Text("Budget ₹")});Text("Spent ₹%.2f".format(exp))}
 item{Button(onClick={if(ContextCompat.checkSelfPermission(context,Manifest.permission.READ_SMS)==PackageManager.PERMISSION_GRANTED)onImport()else permission.launch(Manifest.permission.READ_SMS)}){Text("Import bank / UPI SMS")};Text("SMS import is optional. Verify every detected transaction; OTP/PIN/password texts are filtered.",style=MaterialTheme.typography.bodySmall)}
 item{Text("Recent transactions",style=MaterialTheme.typography.titleLarge)}
 items(rows.take(100)){Text("${it.first} · ${it.second} · ₹${"%.2f".format(it.third)}")}
 }}}
}
