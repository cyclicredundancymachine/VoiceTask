package com.petecodex.voicetask.sync
import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import androidx.work.*
import com.petecodex.voicetask.SettingsActivity
import com.petecodex.voicetask.R
import com.petecodex.voicetask.api.*
import com.petecodex.voicetask.outbox.*
import com.petecodex.voicetask.widget.MicWidget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

object Scheduling {
 val mutex = Mutex()
 fun request(context: Context, delay: Long = 0) {
  if (delay > 0) {
   val wake = OneTimeWorkRequestBuilder<WakeWorker>().setInitialDelay(delay,TimeUnit.MILLISECONDS).build()
   WorkManager.getInstance(context).enqueueUniqueWork("outbox-wakeup",ExistingWorkPolicy.REPLACE,wake)
  } else {
   val work = OneTimeWorkRequestBuilder<SyncWorker>()
    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
   WorkManager.getInstance(context).enqueueUniqueWork("outbox-sync",ExistingWorkPolicy.KEEP,work)
  }
 }
 fun recovery(context: Context) {
  WorkManager.getInstance(context).enqueueUniquePeriodicWork("outbox-recovery",ExistingPeriodicWorkPolicy.KEEP,
   PeriodicWorkRequestBuilder<SyncWorker>(15,TimeUnit.MINUTES)
    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build())
  request(context)
 }
}
class WakeWorker(context: Context, params: WorkerParameters) : Worker(context,params) {
 override fun doWork(): Result { Scheduling.request(applicationContext); return Result.success() }
}
class RecoveryReceiver : BroadcastReceiver() {
 override fun onReceive(context: Context, intent: Intent) {
  if(intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) Scheduling.recovery(context)
 }
}
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context,params) {
 override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
  Scheduling.mutex.withLock {
   val dao = Store.get(applicationContext).tasks()
   dao.recover()
   val credentials = try { Vault(applicationContext).read() } catch (_: Exception) { null }
   if (credentials == null) {
    dao.pending().filter { it.state in setOf(States.QUEUED,States.CREATED) }.forEach {
     dao.update(it.copy(state=States.BLOCKED,claimed=false,error="Encrypted credentials are unavailable. Configure and reconnect."))
    }
   } else {
    val engine = SyncEngine(object : TaskStore {
     override fun get(id: String) = dao.get(id)
     override fun save(task: Task) { dao.update(task) }
    },RtmClient(credentials))
    var synced = 0
    for (t in dao.pending()) {
     if (isStopped) break
     if (dao.claim(t.id,System.currentTimeMillis()) == 1 && engine.run(t.id)) synced++
    }
    if (synced > 0) feedback()
   }
   val pending = dao.pending()
   pending.filter { it.state in setOf(States.BLOCKED,States.UNCERTAIN) && !it.attentionNotified }.forEach { t ->
    attention()
    dao.update(t.copy(attentionNotified = true))
   }
   MicWidget.refresh(applicationContext,pending)
   pending.filter { it.state in setOf(States.QUEUED,States.CREATED) }.minOfOrNull { it.retryAt }?.let {
    Scheduling.request(applicationContext,(it-System.currentTimeMillis()).coerceAtLeast(1000))
   }
   Result.success()
  }
 }
 private fun feedback() {
  try {
   val tone = ToneGenerator(AudioManager.STREAM_NOTIFICATION,50)
   tone.startTone(ToneGenerator.TONE_PROP_ACK,180)
   android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ tone.release() },400)
  } catch (_: RuntimeException) { /* local receipts remain authoritative */ }
 }
 private fun attention() {
  val context = applicationContext
  val nm = context.getSystemService(NotificationManager::class.java) ?: return
  nm.createNotificationChannel(NotificationChannel("attention","Outbox attention",NotificationManager.IMPORTANCE_DEFAULT))
  if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
  val open = PendingIntent.getActivity(context,2,Intent(context,SettingsActivity::class.java),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
  try {
   nm.notify(1,Notification.Builder(context,"attention").setSmallIcon(R.drawable.mic)
    .setContentTitle("Voice Task needs attention").setContentText("Open the outbox to resolve retained tasks.")
    .setContentIntent(open).setAutoCancel(true).build())
  } catch (_: SecurityException) { /* keep rows when permission is denied */ }
 }
}
