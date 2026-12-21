package com.petecodex.voicetask.sync

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.*
import android.os.Build
import android.os.Bundle
import androidx.work.*
import com.petecodex.voicetask.SettingsActivity
import com.petecodex.voicetask.R
import com.petecodex.voicetask.api.*
import com.petecodex.voicetask.outbox.*
import com.petecodex.voicetask.widget.MicWidget
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.TimeUnit

object Scheduling {
 val mutex=Mutex()
 private val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
 private val mutableStatus=MutableStateFlow("Waiting for sync")
 val status: StateFlow<String> = mutableStatus.asStateFlow()
 @Volatile private var visible=0
 @Volatile private var sending=false
 private var initialized=false
 private var pump: ForegroundPump?=null
 private var retryJob: Job?=null
 private var retryAt=Long.MAX_VALUE
 fun report(message: String) { mutableStatus.value=message }
 fun hasNetwork(context: Context): Boolean {
  val cm=context.getSystemService(ConnectivityManager::class.java) ?: return false
  // Do not require Android's validation probe: a hotel network can reach RTM without it.
  return cm.getNetworkCapabilities(cm.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)==true
 }
 @Synchronized fun initialize(app: Application) {
  if(initialized)return
  initialized=true
  pump=ForegroundPump(scope,{
   if(hasNetwork(app)) true else { report("Waiting for an internet connection; tasks are saved locally");false }
  },{ OutboxSync.run(app) },{ report("Send could not start. Tasks are retained; background recovery remains scheduled.") })
  app.registerActivityLifecycleCallbacks(object:Application.ActivityLifecycleCallbacks {
   override fun onActivityStarted(activity: Activity) { visible++;immediate() }
   override fun onActivityStopped(activity: Activity) { visible=(visible-1).coerceAtLeast(0) }
   override fun onActivityCreated(activity: Activity,state: Bundle?) {}
   override fun onActivityResumed(activity: Activity) {}
   override fun onActivityPaused(activity: Activity) {}
   override fun onActivitySaveInstanceState(activity: Activity,state: Bundle) {}
   override fun onActivityDestroyed(activity: Activity) {}
  })
  try {
   app.getSystemService(ConnectivityManager::class.java)?.registerDefaultNetworkCallback(object:ConnectivityManager.NetworkCallback() {
    override fun onAvailable(network: Network) { changed() }
    override fun onCapabilitiesChanged(network: Network,caps: NetworkCapabilities) { changed() }
    override fun onLost(network: Network) { changed() }
    private fun changed() {
     if(visible>0) {
      if(hasNetwork(app)) immediate() else if(!sending)report("Waiting for an internet connection; tasks are saved locally")
     }
    }
   })
  } catch(_: RuntimeException) { /* foreground requests still check current connectivity */ }
 }
 private fun immediate() {
  if(!sending)report("Starting a foreground send attempt…")
  pump?.nudge()
 }
 private fun observe(operation: Operation) {
  val result=operation.result
  result.addListener({
   try { result.get() } catch(_: Exception) {
    if(!sending)report("Android background scheduling failed. Tasks are saved locally; keep the app open to send.")
   }
  },java.util.concurrent.Executor { it.run() })
 }
 fun request(context: Context, delay: Long=0) {
  try {
   if(delay>0) {
    val wake=OneTimeWorkRequestBuilder<WakeWorker>().setInitialDelay(delay,TimeUnit.MILLISECONDS).build()
    observe(WorkManager.getInstance(context).enqueueUniqueWork("outbox-wakeup",ExistingWorkPolicy.REPLACE,wake))
   } else {
    val builder=OneTimeWorkRequestBuilder<SyncWorker>()
     .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
    if(Build.VERSION.SDK_INT>=31)builder.setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
    // Append rather than ignore a nudge that arrives as the current worker finishes.
    observe(WorkManager.getInstance(context).enqueueUniqueWork("outbox-sync",ExistingWorkPolicy.APPEND_OR_REPLACE,builder.build()))
   }
  } catch(_: RuntimeException) {
   if(!sending)report("Android background scheduling is unavailable. Tasks remain saved locally.")
  }
  if(delay>0)foregroundRetry(delay)
  else if(visible>0)immediate()
 }
 @Synchronized private fun foregroundRetry(delay: Long) {
  if(visible<=0)return
  val target=System.currentTimeMillis()+delay
  if(retryJob?.isActive==true && target>=retryAt)return
  retryJob?.cancel();retryAt=target
  retryJob=scope.launch {
   kotlinx.coroutines.delay(delay)
   synchronized(this@Scheduling) { retryAt=Long.MAX_VALUE }
   if(visible>0)immediate()
  }
 }
 fun recovery(context: Context) {
  try {
   observe(WorkManager.getInstance(context).enqueueUniquePeriodicWork("outbox-recovery",ExistingPeriodicWorkPolicy.KEEP,
    PeriodicWorkRequestBuilder<SyncWorker>(15,TimeUnit.MINUTES)
     .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()))
  } catch(_: RuntimeException) { report("Background recovery could not be scheduled; tasks remain saved locally") }
  request(context)
 }
 fun began() { sending=true }
 fun ended() { sending=false }
}
class WakeWorker(context: Context,params: WorkerParameters): Worker(context,params) {
 override fun doWork(): Result { Scheduling.request(applicationContext);return Result.success() }
}
class RecoveryReceiver: BroadcastReceiver() {
 override fun onReceive(context: Context,intent: Intent) {
  if(intent.action==Intent.ACTION_BOOT_COMPLETED || intent.action==Intent.ACTION_MY_PACKAGE_REPLACED)Scheduling.recovery(context)
 }
}
class SyncWorker(context: Context,params: WorkerParameters): CoroutineWorker(context,params) {
 override suspend fun doWork(): Result = try {
  OutboxSync.run(applicationContext) { isStopped };Result.success()
 } catch(e: CancellationException) { throw e }
 catch(_: Exception) { Scheduling.report("Background send interrupted; tasks are retained for retry");Result.retry() }
}
/** Both foreground and durable work use the same serialized engine and atomic database claims. */
object OutboxSync {
 suspend fun run(context: Context, stopped: ()->Boolean = { false }) = withContext(Dispatchers.IO) {
  if(!Scheduling.mutex.tryLock()) {
   Scheduling.report("Waiting for the current RTM operation to finish…")
   Scheduling.mutex.lock()
  }
  Scheduling.began()
  try {
   if(!Scheduling.hasNetwork(context)) {
    Scheduling.report("Waiting for an internet connection; tasks are saved locally")
    return@withContext
   }
   val dao=Store.get(context).tasks()
   dao.recover()
   val credentials=try { Vault(context).read() } catch(_: Exception) { null }
   var synced=0
   if(credentials==null) {
    dao.pending().filter { it.state in setOf(States.QUEUED,States.CREATED) }.forEach { dao.blockForCredentials(it.id) }
   } else {
    val engine=SyncEngine(object:TaskStore {
     override fun get(id: String)=dao.get(id)
     override fun save(task: Task) { dao.update(task) }
    },RtmClient(credentials),progress=Scheduling::report)
    for(t in dao.pending()) {
     if(stopped())break
     if(dao.claim(t.id,System.currentTimeMillis())==1 && engine.run(t.id))synced++
    }
    if(synced>0)feedback()
   }
   val pending=dao.pending()
   pending.filter { it.state in setOf(States.BLOCKED,States.UNCERTAIN) && !it.attentionNotified }.forEach {
    if(dao.markAttention(it.id)==1)attention(context)
   }
   MicWidget.refresh(context)
   val next=pending.filter { it.state in setOf(States.QUEUED,States.CREATED) }.minOfOrNull { it.retryAt }
   if(next!=null)Scheduling.request(context,(next-System.currentTimeMillis()).coerceAtLeast(1000))
   Scheduling.report(when {
    pending.isEmpty() -> "All saved tasks are verified in RTM"
    pending.any { it.state in setOf(States.BLOCKED,States.UNCERTAIN) } -> "Some saved tasks need attention; see their cards below"
    next!=null -> "Next safe attempt: "+java.time.Instant.ofEpochMilli(maxOf(next,System.currentTimeMillis()+1000))
     .atZone(java.time.ZoneId.systemDefault()).toLocalTime().withNano(0)
    else -> "Tasks are saved locally"
   })
  } finally { Scheduling.ended();Scheduling.mutex.unlock() }
 }
 private fun feedback() {
  try {
   val tone=ToneGenerator(AudioManager.STREAM_NOTIFICATION,50)
   tone.startTone(ToneGenerator.TONE_PROP_ACK,180)
   android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ tone.release() },400)
  } catch(_: RuntimeException) {}
 }
 private fun attention(context: Context) {
  val nm=context.getSystemService(NotificationManager::class.java) ?: return
  nm.createNotificationChannel(NotificationChannel("attention","Outbox attention",NotificationManager.IMPORTANCE_DEFAULT))
  if(Build.VERSION.SDK_INT>=33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)return
  val open=PendingIntent.getActivity(context,2,Intent(context,SettingsActivity::class.java),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
  try {
   nm.notify(1,Notification.Builder(context,"attention").setSmallIcon(R.drawable.mic)
    .setContentTitle("Pico:VoiceTask needs attention").setContentText("Open the outbox to resolve retained tasks.")
    .setContentIntent(open).setAutoCancel(true).build())
  } catch(_: SecurityException) {}
 }
}
