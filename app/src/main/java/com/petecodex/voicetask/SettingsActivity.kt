package com.petecodex.voicetask
import android.Manifest
import android.app.AlertDialog
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.content.*
import android.content.pm.PackageManager
import androidx.core.net.toUri
import android.os.*
import android.speech.RecognitionService
import android.text.InputType
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import com.petecodex.voicetask.api.*
import com.petecodex.voicetask.capture.CaptureActivity
import com.petecodex.voicetask.outbox.*
import com.petecodex.voicetask.sync.*
import com.petecodex.voicetask.widget.MicWidget
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.withLock

class SettingsActivity : ComponentActivity() {
 private lateinit var rows: LinearLayout
 private lateinit var status: TextView
 private lateinit var syncStatus: TextView
 private val dao by lazy { Store.get(this).tasks() }
 private val vault by lazy { Vault(this) }
 private val notifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}
 override fun onCreate(savedInstanceState: Bundle?) {
  super.onCreate(savedInstanceState)
  val scroll = ScrollView(this)
  val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24,32,24,24) }
  scroll.addView(body); setContentView(scroll)
  androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(body) { view, insets ->
   val bars=insets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars())
   view.setPadding(24+bars.left,32+bars.top,24+bars.right,24+bars.bottom); insets
  }
  body.addView(TextView(this).apply { setText(R.string.app_name); textSize = 26f })
  status = TextView(this).apply { setText(R.string.local_outbox); textSize = 16f }; body.addView(status)
  syncStatus=TextView(this).apply { textSize=15f;setPadding(0,8,0,8) };body.addView(syncStatus)
  lifecycleScope.launch { Scheduling.status.collect { syncStatus.text=it } }
  fun button(label: String, parent: LinearLayout = body, action: () -> Unit) { parent.addView(Button(this).apply { text = label; isAllCaps = false; setOnClickListener { action() } }) }
  button("Capture / recover draft") { startActivity(Intent(this,CaptureActivity::class.java)) }
  rows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }; body.addView(rows)
  val settings = LinearLayout(this).apply { orientation=LinearLayout.VERTICAL; visibility=View.GONE }
  button("Settings") { settings.visibility=if(settings.visibility==View.VISIBLE) View.GONE else View.VISIBLE }
  body.addView(settings)
  val prefs = getSharedPreferences("settings",MODE_PRIVATE)
  settings.addView(Switch(this).apply {
   setText(R.string.offline_only); isChecked = prefs.getBoolean("offline",true)
   setOnCheckedChangeListener { _, checked -> prefs.edit().putBoolean("offline",checked).apply() }
  })
  settings.addView(TextView(this).apply { text="This setting keeps speech processing on the phone. RTM synchronization still uses the internet.";textSize=14f })
  button("System speech service",settings) { services() }
  button("Configure RTM API credentials",settings) { configure() }
  button("Connect / reconnect RTM",settings) { connect() }
  button("Finish browser authorization",settings) { finishAuth() }
  button("Choose destination list",settings) { chooseList() }
  button("Allow attention notifications",settings) { if(Build.VERSION.SDK_INT >= 33) notifications.launch(Manifest.permission.POST_NOTIFICATIONS) }
  button("Synchronize safe pending tasks",settings) { Scheduling.request(this) }
  lifecycleScope.launch {
   dao.observe().collect { tasks -> render(tasks) }
  }
 }
 private fun message(value: String) { Toast.makeText(this,value,Toast.LENGTH_LONG).show() }
 private fun job(block: suspend () -> Unit) {
  lifecycleScope.launch {
   try { block() } catch(e: CancellationException) { throw e } catch(e: ApiFailure) { message(e.safeMessage) }
   catch(_: Exception) { message("Operation failed. Local tasks are retained. Check configuration and connection.") }
  }
 }
 private suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { Scheduling.mutex.withLock { block() } }
 private fun configure() {
  val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24,8,24,8) }
  val key = EditText(this).apply { hint = "Personal RTM API key"; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD }
  val secret = EditText(this).apply { hint = "Shared secret"; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD }
  key.importantForAutofill = android.view.View.IMPORTANT_FOR_AUTOFILL_NO
  secret.importantForAutofill = android.view.View.IMPORTANT_FOR_AUTOFILL_NO
  box.addView(key); box.addView(secret)
  AlertDialog.Builder(this).setTitle("RTM credentials").setMessage("Stored encrypted on this device. Changing credentials requires reconnecting; pending account bindings remain.")
   .setView(box).setNegativeButton("Cancel",null).setPositiveButton("Save") { _,_ ->
    if(key.text.isBlank() || secret.text.isBlank()) { message("Both fields are required."); return@setPositiveButton }
    val keyValue = key.text.toString().trim()
    val secretValue = secret.text.toString().trim()
    job {
     io { vault.write(org.json.JSONObject().put("key",keyValue).put("secret",secretValue)) }
     key.text.clear(); secret.text.clear(); message("Credentials saved. Connect RTM next.")
    }
   }.show()
 }
 private fun connect() = job {
  val url = io {
   val data = vault.read()
   val result = RtmClient(data).beginAuth()
   vault.write(data); result
  }
  startActivity(Intent(Intent.ACTION_VIEW,url.toUri()))
 }
 private fun finishAuth() = job {
  val account = io {
   val previous = vault.read()
   val result = RtmClient(previous).completeAuth()
   val client = RtmClient(result)
   check(client.account() == result.getString("account"))
   client.zone()
   val choices=client.lists()
   val previousList=if(previous.optString("account")==result.getString("account")) previous.optString("list") else ""
   val destination=choices.singleOrNull { it.id==previousList } ?: choices.singleOrNull { it.inbox }
    ?: throw ApiFailure("Inbox could not be resolved.")
   result.put("list",destination.id).put("listName",destination.name)
   vault.write(result)
   result.getString("account")
  }
  val destination=io { vault.read().optString("listName","Inbox") }
  message("Connected account " + account + "; destination: " + destination + ". Review blocked tasks before Retry.")
  status.text = getString(R.string.connected_account,account)
  Scheduling.request(this)
 }
 private fun chooseList() = job {
  val lists = io { RtmClient(vault.read()).lists() }
  AlertDialog.Builder(this@SettingsActivity).setTitle("Destination list")
   .setItems(lists.map { it.name }.toTypedArray()) { _,which ->
    job { io { val data = vault.read(); data.put("list",lists[which].id); vault.write(data) }; message("Destination updated for new tasks.") }
   }.setNegativeButton("Cancel",null).show()
 }
 @Suppress("DEPRECATION")
 private fun services() {
  val infos = packageManager.queryIntentServices(Intent(RecognitionService.SERVICE_INTERFACE),0)
  val names = listOf("System default") + infos.map { it.loadLabel(packageManager).toString() }
  AlertDialog.Builder(this).setTitle("System recognition service")
   .setMessage(null as String?).setItems(names.toTypedArray()) { _,which ->
    val selected = if(which == 0) null else infos[which-1].serviceInfo.let { ComponentName(it.packageName,it.name).flattenToString() }
    getSharedPreferences("settings",MODE_PRIVATE).edit().putString("service",selected).apply()
    message("Service selected for system-default mode. Offline-only uses Android's verified on-device service.")
   }.setNegativeButton("Cancel",null).show()
 }
 private fun render(tasks: List<Task>) {
  rows.removeAllViews()
  val pending=tasks.filter { it.state!=States.SYNCED }
  status.text=getString(R.string.outbox_status,pending.size,tasks.count { it.state==States.SYNCED })
  for(t in pending) {
   val card=LinearLayout(this).apply {
    orientation=LinearLayout.VERTICAL;setPadding(20,20,20,20)
    background=GradientDrawable().apply {
     setColor(android.graphics.Color.parseColor(if(t.state in setOf(States.UNCERTAIN,States.BLOCKED)) "#FFF0E9" else "#EAF5EF"))
     cornerRadius=16*resources.displayMetrics.density
    }
   }
   rows.addView(card,LinearLayout.LayoutParams(-1,-2).apply { topMargin=16 })
   card.addView(TextView(this).apply { text=t.title;textSize=20f;setTextIsSelectable(true) })
   val state=when(t.state) {
    States.UNCERTAIN -> "Saved locally · RTM outcome unconfirmed"
    States.ADDING -> "Sending to RTM"
    States.CREATED -> "Created in RTM · verifying"
    States.BLOCKED -> "Saved locally · needs attention"
    else -> "Saved locally · waiting to send"
   }
   card.addView(TextView(this).apply { text=state+"\nOriginal due: "+t.due+" · Attempts: "+t.attempts;textSize=15f })
   if(t.error.isNotBlank())card.addView(TextView(this).apply { text=t.error;textSize=15f;setPadding(0,12,0,12) })
   fun action(label: String, enabled: Boolean=true, block: ()->Unit) {
    card.addView(Button(this).apply { text=label;isAllCaps=false;isEnabled=enabled;setOnClickListener { block() } })
   }
   if(!t.claimed && !t.mayExist)action("Edit") { edit(t) }
   if(RecoveryRules.reviewable(t)) action("Check RTM") { checkRtm(t) }
   else if(!t.claimed && t.state !in setOf(States.ADDING,States.UNCERTAIN)) action("Send now") { retry(t) }
   action("Copy text") {
    getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Pico:VoiceTask",t.title))
    message("Task text copied.")
   }
   action("Delete locally",!t.claimed) { delete(t) }
   if(t.claimed)card.addView(TextView(this).apply { text="Sending is in progress. Local deletion is available once the send outcome is known." })
  }
 }

 private fun edit(t: Task) {
  val field = EditText(this).apply { setText(t.title) }
  AlertDialog.Builder(this).setTitle("Edit unsent task").setView(field).setNegativeButton("Cancel",null)
   .setNeutralButton("Use configured list") { _,_ -> job {
    val updated = io {
     val data = vault.read(); val api=RtmClient(data)
     val account = api.account()
     dao.rerouteUnsent(t.id,account,api.resolveList(data.optString("list")))
    }
    message(if(updated) "Destination updated for this unsent task." else "Task cannot be rerouted safely.")
    Scheduling.request(this)
   } }
   .setPositiveButton("Save") { _,_ -> job {
    val updated = withContext(Dispatchers.IO) { dao.editUnsent(t.id,field.text.toString()) }
    message(if(updated) "Updated locally." else "Task changed or is already being sent.")
    Scheduling.request(this)
   } }.show()
 }
 private fun retry(t: Task) = job {
  val data = withContext(Dispatchers.IO) { vault.read() }
  if(data.optString("account").isBlank()) throw ApiFailure("Connect RTM before retrying or assigning a task.")
  if(t.accountId.isBlank()) {
   AlertDialog.Builder(this@SettingsActivity).setTitle("Assign account")
    .setMessage("Deliver this unassigned task to connected account " + data.optString("account") + "?")
    .setNegativeButton("Cancel",null).setPositiveButton("Assign") { _,_ ->
     job { withContext(Dispatchers.IO) { dao.retrySafe(t.id,data.optString("account"),data.optString("list"),true) }; Scheduling.request(this@SettingsActivity) }
    }.show()
  } else {
   val ok = withContext(Dispatchers.IO) { dao.retrySafe(t.id,data.optString("account"),data.optString("list")) }
   if(ok) { Scheduling.request(this);message("Send requested. The sync status above shows its progress.") }
   else message("This task is already being sent, changed, or needs its original account.")
  }
 }
 private fun delete(t: Task) {
  AlertDialog.Builder(this).setTitle("Delete this local copy?")
   .setMessage("Remove this task from Pico:VoiceTask? Nothing will be deleted in Remember The Milk." +
    if(t.mayExist) " An earlier copy may already exist in RTM and will remain there." else "")
   .setNegativeButton("Cancel",null).setPositiveButton("Delete locally") { _,_ -> job {
    // Local deletion must not wait behind a slow network worker.
    val deleted=withContext(Dispatchers.IO) {
     val removed=dao.deleteReviewed(t)
     MicWidget.refresh(this@SettingsActivity); removed
    }
    message(if(deleted) "Deleted locally. RTM was not changed." else "Task changed or is being sent. Reopen its local actions.")
   } }.show()
 }
 private val checking=mutableSetOf<String>()
 private fun recovery()=TaskRecovery(RoomRecoveryStore(dao),RtmClient(vault.read()))
 private fun checkRtm(t: Task) {
  if(!checking.add(t.id)) { message("Already checking RTM. Your task is kept locally.");return }
  message("Checking RTM; your local task is retained.")
  job {
   try {
    val result=withContext(Dispatchers.IO) { recovery().search(t.id) }
    if(result.matches.isEmpty()) noMatch(result) else {
     val labels=result.matches.map { remote ->
      remote.title+"\n"+remote.listName+" · "+(if(remote.completed) "Completed" else "Open")+
       (if(remote.added.isBlank()) "" else "\nAdded: "+remote.added)
     }.toTypedArray()
     AlertDialog.Builder(this@SettingsActivity).setTitle("Choose the existing RTM task")
      .setItems(labels) { _, index -> confirmLink(result,result.matches[index]) }
      .setNegativeButton("Cancel",null).setNeutralButton("Delete locally") { _,_ -> delete(result.original) }.show()
    }
   } finally { checking.remove(t.id) }
  }
 }
 private fun confirmLink(result: RecoverySearch, selected: Remote) {
  AlertDialog.Builder(this).setTitle("Use this existing task?")
   .setMessage(selected.title+"\nList: "+selected.listName+"\n\nPico:VoiceTask will verify this task, set priority 1 and retain the original due date "+result.original.due+". It will not create another copy.")
   .setNegativeButton("Cancel",null).setPositiveButton("Use existing task") { _,_ -> job {
    withContext(Dispatchers.IO) { recovery().link(result,selected) }
    Scheduling.request(this@SettingsActivity);message("Existing RTM task linked. Verification scheduled.")
   } }.show()
 }
 private fun noMatch(result: RecoverySearch) {
  val options=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL;setPadding(24,12,24,12) }
  options.addView(TextView(this).apply {
   text="RTM returned no exact-title match across lists and completion states. This does not prove the earlier send failed. Your task remains saved locally. Check RTM yourself before approving a new send."
  })
  val dialog=AlertDialog.Builder(this).setTitle("No exact-title match returned").setView(options)
   .setNegativeButton("Keep locally",null).create()
  fun option(label: String, action: ()->Unit) {
   options.addView(Button(this).apply { text=label;isAllCaps=false;setOnClickListener { dialog.dismiss();action() } })
  }
  option("Check again") { checkRtm(result.original) }
  option("Send again…") { confirmResend(result) }
  option("Delete locally") { delete(result.original) }
  dialog.show()
 }
 private fun confirmResend(result: RecoverySearch) {
  val consent=CheckBox(this).apply {
   text="I checked RTM and accept that sending again could create a duplicate."
   setPadding(24,12,24,12)
  }
  val dialog=AlertDialog.Builder(this).setTitle("Send one new copy?")
   .setMessage("An earlier copy may still exist. Pico:VoiceTask will check RTM again, preserve the original due date "+result.original.due+", and record your approval. This cannot guarantee there will be no duplicate.")
   .setView(consent).setNegativeButton("Cancel",null).setPositiveButton("Send again",null).create()
  dialog.setOnShowListener {
   val send=dialog.getButton(AlertDialog.BUTTON_POSITIVE);send.isEnabled=false
   consent.setOnCheckedChangeListener { _, checked -> send.isEnabled=checked }
   send.setOnClickListener {
    send.isEnabled=false;dialog.dismiss()
    job {
     withContext(Dispatchers.IO) { recovery().resendAfterReview(result,consent.isChecked) }
     Scheduling.request(this@SettingsActivity);message("Your approved resend is queued with its original date.")
    }
   }
  }
  dialog.show()
 }
}
