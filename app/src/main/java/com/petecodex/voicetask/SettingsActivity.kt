package com.petecodex.voicetask
import android.Manifest
import android.app.AlertDialog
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
  fun button(label: String, action: () -> Unit) { body.addView(Button(this).apply { text = label; isAllCaps = false; setOnClickListener { action() } }) }
  button("Capture / recover draft") { startActivity(Intent(this,CaptureActivity::class.java)) }
  val prefs = getSharedPreferences("settings",MODE_PRIVATE)
  body.addView(Switch(this).apply {
   setText(R.string.offline_only); isChecked = prefs.getBoolean("offline",true)
   setOnCheckedChangeListener { _, checked -> prefs.edit().putBoolean("offline",checked).apply() }
  })
  button("System speech service") { services() }
  button("Configure RTM API credentials") { configure() }
  button("Connect / reconnect RTM") { connect() }
  button("Finish browser authorization") { finishAuth() }
  button("Choose destination list") { chooseList() }
  button("Allow attention notifications") { if(Build.VERSION.SDK_INT >= 33) notifications.launch(Manifest.permission.POST_NOTIFICATIONS) }
  button("Synchronize safe pending tasks") { Scheduling.request(this) }
  rows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }; body.addView(rows)
  lifecycleScope.launch {
   dao.observe().collect { tasks -> render(tasks) }
  }
 }
 private fun message(value: String) { Toast.makeText(this,value,Toast.LENGTH_LONG).show() }
 private fun job(block: suspend () -> Unit) {
  lifecycleScope.launch {
   try { block() } catch(e: ApiFailure) { message(e.safeMessage) }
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
  val pending = tasks.filter { it.state != States.SYNCED }
  status.text = getString(R.string.outbox_status,pending.size,tasks.count { it.state == States.SYNCED })
  for(t in pending) {
   rows.addView(TextView(this).apply {
    text = getString(R.string.outbox_row,t.title,t.due,t.state,t.error,t.accountId.ifBlank { getString(R.string.unassigned) }); textSize = 16f; setPadding(0,24,0,4)
   })
   val bar = LinearLayout(this)
   fun action(label: String, block: () -> Unit) {
    bar.addView(Button(this).apply { text=label; isAllCaps=false; setOnClickListener { block() } },LinearLayout.LayoutParams(0,-2,1f))
   }
   if(!t.claimed && !t.mayExist) action("Edit") { edit(t) }
   if(!t.claimed && t.state !in setOf(States.ADDING,States.UNCERTAIN)) action("Retry") { retry(t) }
   if(!t.claimed && t.state == States.UNCERTAIN) action("Resolve") { resolve(t) }
   if(!t.claimed) action("Delete") { delete(t) }
   rows.addView(bar)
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
    val updated = io { dao.editUnsent(t.id,field.text.toString()) }
    message(if(updated) "Updated locally." else "Task changed or is already being sent.")
    Scheduling.request(this)
   } }.show()
 }
 private fun retry(t: Task) = job {
  val data = io { vault.read() }
  if(data.optString("account").isBlank()) throw ApiFailure("Connect RTM before retrying or assigning a task.")
  if(t.accountId.isBlank()) {
   AlertDialog.Builder(this@SettingsActivity).setTitle("Assign account")
    .setMessage("Deliver this unassigned task to connected account " + data.optString("account") + "?")
    .setNegativeButton("Cancel",null).setPositiveButton("Assign") { _,_ ->
     job { io { dao.retrySafe(t.id,data.optString("account"),data.optString("list"),true) }; Scheduling.request(this@SettingsActivity) }
    }.show()
  } else {
   val ok = io { dao.retrySafe(t.id,data.optString("account"),data.optString("list")) }
   message(if(ok) "Safe retry scheduled." else "Reconnect the original account or resolve this entry.")
   Scheduling.request(this)
  }
 }
 private fun delete(t: Task) {
  AlertDialog.Builder(this).setTitle("Delete local record?")
   .setMessage(if(t.mayExist) "A remote task may exist. This removes only the local record and cannot undo an RTM task. Inspect RTM before continuing." else "Remove this unsent local task?")
   .setNegativeButton("Cancel",null).setPositiveButton("Delete locally") { _,_ -> job {
    io {
     val current = dao.get(t.id)
     if(current != null && current.mayExist == t.mayExist && !current.claimed) dao.deleteUnlocked(t.id)
     MicWidget.refresh(this@SettingsActivity,dao.pending())
    }
   } }.show()
 }
 private fun resolve(t: Task) {
  val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
  val fields = listOf("RTM list ID","RTM task series ID","RTM task ID").map { hint ->
   EditText(this).apply { this.hint = hint; box.addView(this) }
  }
  AlertDialog.Builder(this).setTitle("Link an existing RTM task")
   .setMessage("Inspect RTM first. Enter identifiers only for the task you confirm corresponds to this capture. No automatic re-create is allowed.")
   .setView(box).setNegativeButton("Cancel",null).setPositiveButton("Verify and link") { _,_ ->
    val ids = fields.map { it.text.toString().trim() }
    job {
     io {
      require(ids.all { it.isNotBlank() })
      val current = dao.get(t.id) ?: return@io
      check(!current.claimed && current.state == States.UNCERTAIN)
      val client = RtmClient(vault.read())
      if(client.account() != current.accountId) throw ApiFailure("Reconnect original account.")
      val linked = current.copy(remoteList=ids[0],seriesId=ids[1],taskId=ids[2])
      val remote = client.read(linked)
      if(remote.title != current.title || remote.list != current.listId) throw ApiFailure("The selected remote task does not match this record.")
      dao.update(linked.copy(state=States.CREATED,error="",retryAt=0,attentionNotified=false))
     }
     Scheduling.request(this@SettingsActivity); message("Remote identifiers linked; fields will be verified.")
    }
   }.show()
 }
}
