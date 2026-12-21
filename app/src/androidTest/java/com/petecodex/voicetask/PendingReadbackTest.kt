package com.petecodex.voicetask

import android.content.Context
import android.os.Bundle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.petecodex.voicetask.api.RtmClient
import com.petecodex.voicetask.api.Vault
import com.petecodex.voicetask.outbox.States
import com.petecodex.voicetask.outbox.Store
import com.petecodex.voicetask.sync.ApiFailure
import com.petecodex.voicetask.sync.SyncEngine
import com.petecodex.voicetask.sync.RecoveryRules
import com.petecodex.voicetask.sync.Scheduling
import com.petecodex.voicetask.widget.MicWidget
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.junit.Assert.*
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.ZoneId

/** Explicit opt-in diagnostics. Repair additionally requires a reviewed, exact-snapshot plan. */
@RunWith(AndroidJUnit4::class)
class PendingReadbackTest {
 /** Maintenance only: never adds/deletes tasks or changes completion, title, priority or list. */
 @Test fun reconcileReviewedDates() = runBlocking {
  val args=InstrumentationRegistry.getArguments()
  assumeTrue(args.getString("pendingRepair")=="true")
  val encoded=args.getString("reviewedPlan") ?: throw AssertionError("Reviewed plan required")
  val plan=JSONArray(String(android.util.Base64.decode(encoded,android.util.Base64.NO_WRAP),Charsets.UTF_8))
  assertTrue("Empty or excessive plan",plan.length() in 1..20)
  val context=ApplicationProvider.getApplicationContext<Context>()
  val dao=Store.get(context).tasks()
  val api=RtmClient(Vault(context).read())
  Scheduling.mutex.withLock {
   val account=api.account()
   for(index in 0 until plan.length()) {
    val entry=plan.getJSONObject(index)
    val task=dao.get(entry.getString("id")) ?: throw AssertionError("Reviewed task missing")
    assertTrue("Task changed or claimed",RecoveryRules.reviewable(task))
    assertEquals(entry.getString("due"),task.due)
    assertEquals(entry.getString("capturedAt"),task.capturedAt)
    assertEquals(entry.getString("zone"),task.zone)
    assertEquals(entry.getString("remoteList"),task.remoteList)
    assertEquals(entry.getString("seriesId"),task.seriesId)
    assertEquals(entry.getString("taskId"),task.taskId)
    assertEquals(entry.getInt("attempts"),task.attempts)
    assertEquals(entry.getString("accountId"),task.accountId)
    val hash=java.security.MessageDigest.getInstance("SHA-256").digest(task.title.toByteArray(Charsets.UTF_8))
     .joinToString("") { "%02x".format(it) }
    assertEquals(entry.getString("titleHash"),hash)
    assertEquals(account,task.accountId)
    assertTrue(task.remoteList.isNotBlank() && task.seriesId.isNotBlank() && task.taskId.isNotBlank())
    val before=api.read(task)
    fun verifyIdentity(remote:com.petecodex.voicetask.sync.Remote) {
     assertEquals(task.remoteList,remote.list);assertEquals(task.listId,remote.list)
     assertEquals(task.seriesId,remote.series);assertEquals(task.taskId,remote.task)
     assertEquals(task.title,remote.title);assertEquals("1",remote.priority)
     assertFalse(remote.deleted);assertFalse(remote.hasTime)
     assertEquals(entry.getBoolean("completed"),remote.completed)
    }
    verifyIdentity(before)
    assertEquals("Remote task changed since review",entry.getString("rawDue"),before.due)
    val mode=entry.getString("mode")
    if(mode=="repair") {
     assertEquals(java.time.LocalDate.parse(task.due).minusDays(1).toString(),SyncEngine.remoteDate(before.due,api.zone()))
     api.due(task,api.timeline())
    } else assertEquals("retain",mode)
    val after=api.read(task)
    verifyIdentity(after)
    val observedDate=SyncEngine.remoteDate(after.due,api.zone())
    if(mode=="repair")assertEquals(task.due,observedDate)
    else assertEquals("Reviewed remote date must be retained",before.due,after.due)
    val action=if(mode=="repair") "USER_AUTHORIZED_DATE_REPAIR" else "USER_RETAINED_REMOTE_DATE_"+observedDate
    assertTrue("Local task changed during maintenance",dao.recoverReviewed(task,
     task.copy(state=States.SYNCED,claimed=false,error="",retryAt=0,attentionNotified=false,
      verificationMisses=0,priorityDone=true,dueDone=true),action))
    InstrumentationRegistry.getInstrumentation().sendStatus(0,Bundle().apply {
     putString("stream","RECONCILED "+JSONObject().put("localRef",task.id.take(8)).put("action",action)
      .put("remoteDate",observedDate).put("completed",after.completed).put("state",dao.get(task.id)!!.state)+"\n")
    })
   }
   MicWidget.refresh(context)
   if(dao.pending().isEmpty())context.getSystemService(android.app.NotificationManager::class.java).cancel(1)
  }
  Scheduling.request(context)
 }
 @Test fun inspectPendingRemoteFields() = runBlocking {
  val instrumentation = InstrumentationRegistry.getInstrumentation()
  assumeTrue(InstrumentationRegistry.getArguments().getString("pendingReadback") == "true")
  val context = ApplicationProvider.getApplicationContext<Context>()
  val tasks = Store.get(context).tasks().observe().first().filter { it.state != States.SYNCED }
  val api = RtmClient(Vault(context).read())
  val account = api.account()
  val zone = api.zone()
  fun report(value: JSONObject) = instrumentation.sendStatus(0, Bundle().apply {
   putString("stream", "PENDING_READBACK " + value.toString() + "\n")
  })
  report(JSONObject().put("pendingCount", tasks.size).put("rtmZone", zone.id)
   .put("phoneZone", ZoneId.systemDefault().id))
  for (task in tasks) {
   val result = JSONObject().put("localRef", task.id.take(8)).put("state", task.state)
    .put("originalDue", task.due).put("captureZone", task.zone)
    .put("accountMatches", task.accountId == account)
   if (task.accountId != account) {
    report(result.put("lookup", "skipped: original account required")); continue
   }
   if (task.seriesId.isBlank() || task.taskId.isBlank() || task.remoteList.isBlank()) {
    report(result.put("lookup", "skipped: no saved remote identifiers")); continue
   }
   try {
    val remote = api.read(task)
    report(result.put("foundBySavedIds", true).put("titleMatches", remote.title == task.title)
     .put("listMatches", remote.list == task.listId).put("priority", remote.priority)
     .put("deleted", remote.deleted).put("completed", remote.completed)
     .put("rawDue", remote.due).put("hasDueTime", remote.hasTime)
     .put("dateInRtmZone", SyncEngine.remoteDate(remote.due, zone))
     .put("dateInCaptureZone", SyncEngine.remoteDate(remote.due, ZoneId.of(task.zone))))
   } catch (e: ApiFailure) {
    report(result.put("lookupError", e.safeMessage).put("failureKind", e.kind))
   }
  }
 }
}
