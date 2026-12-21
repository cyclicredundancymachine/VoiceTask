package com.petecodex.voicetask
import com.petecodex.voicetask.outbox.*
import com.petecodex.voicetask.sync.*
import com.petecodex.voicetask.capture.PreviewGate
import com.petecodex.voicetask.api.RtmClient
import org.junit.Assert.*
import org.junit.Test
import java.time.*

class SyncEngineTest {
 private class Memory(var task: Task) : TaskStore {
  val history = mutableListOf<Task>()
  override fun get(id: String) = task
  override fun save(task: Task) { this.task = task; history.add(task) }
 }
 private class Fake : RtmGateway {
  var adds = 0; var priorities = 0; var dues = 0
  var owner = "account"; var addFailure: ApiFailure? = null; var updateFailure: ApiFailure? = null; var listFailure: ApiFailure? = null; var dueFailure: ApiFailure? = null
  var remote = Remote("inbox","series","task","Buy milk","1","2026-11-28",false)
  var duringAdd: (() -> Unit)? = null
  var readFailure: ApiFailure?=null
  override fun account() = owner
  override fun zone(): ZoneId = ZoneId.of("Asia/Bangkok")
  override fun resolveList(selected: String): String { listFailure?.let { throw it }; return "inbox" }
  override fun timeline() = "timeline"
  override fun add(task: Task,timeline: String): Remote {
   adds++; duringAdd?.invoke(); addFailure?.let { throw it }; return remote
  }
  override fun priority(task: Task,timeline: String) { priorities++; updateFailure?.let { throw it } }
  override fun due(task: Task,timeline: String) { dues++; dueFailure?.let { throw it } }
  override fun read(task: Task): Remote { readFailure?.let { throw it }; return remote }
 }
 private fun task() = Task.capture("uuid","Buy milk","account","inbox",ZonedDateTime.of(2026,11,28,23,59,0,0,ZoneId.of("Asia/Bangkok")))
 @Test fun successPersistsIdentifiersBeforeUpdates() {
  val m=Memory(task()); val f=Fake()
  f.duringAdd = { assertEquals(States.ADDING,m.task.state) }
  assertTrue(SyncEngine(m,f).run("uuid")); assertEquals(States.SYNCED,m.task.state)
  assertTrue(m.history.any { it.state == States.CREATED && it.taskId == "task" && !it.priorityDone })
 }
 @Test fun preDispatchDnsFailureRetriesWithoutLosingTask() {
  val m=Memory(task()); val f=Fake(); f.addFailure=ApiFailure("DNS",true,false)
  SyncEngine(m,f) { 1000 }.run("uuid")
  assertEquals(States.QUEUED,m.task.state); assertEquals(31000,m.task.retryAt)
  assertEquals("2026-11-28",m.task.due)
 }
 @Test fun timeoutAfterDispatchNeverAddsAgain() {
  val m=Memory(task()); val f=Fake(); f.addFailure=ApiFailure("timeout",true,true)
  val engine=SyncEngine(m,f); engine.run("uuid"); engine.run("uuid")
  assertEquals(States.UNCERTAIN,m.task.state); assertEquals(1,f.adds)
 }
 @Test fun malformedSuccessfulCreateIsUncertain() {
  val m=Memory(task()); val f=Fake(); f.remote=f.remote.copy(series="")
  SyncEngine(m,f).run("uuid"); assertEquals(States.UNCERTAIN,m.task.state)
 }
 @Test fun interruptedAfterRemoteAddRemainsUncertain() {
  val m=Memory(task()); val f=Fake(); f.duringAdd={ throw IllegalStateException("process interruption") }
  SyncEngine(m,f).run("uuid"); assertEquals(States.UNCERTAIN,m.task.state)
  assertEquals("",m.task.taskId)
 }
 @Test fun partialUpdateResumesUsingRemoteIds() {
  val m=Memory(task()); val f=Fake(); f.updateFailure=ApiFailure("offline",true,true)
  val engine=SyncEngine(m,f); engine.run("uuid"); assertEquals(States.CREATED,m.task.state)
  assertEquals("task",m.task.taskId)
  f.updateFailure=null; engine.run("uuid"); assertEquals(1,f.adds); assertEquals(States.SYNCED,m.task.state)
 }
 @Test fun wrongAccountNeverCreates() {
  val m=Memory(task()); val f=Fake(); f.owner="different"
  SyncEngine(m,f).run("uuid"); assertEquals(0,f.adds); assertEquals(States.BLOCKED,m.task.state)
 }
 @Test fun invalidTokenBlocksAndRetains() {
  val m=Memory(task()); val f=Fake(); f.addFailure=ApiFailure("RTM rejected request (code 98).")
  SyncEngine(m,f).run("uuid"); assertEquals(States.BLOCKED,m.task.state); assertEquals("Buy milk",m.task.title)
 }
 @Test fun explicitRateLimitHonorsServerDelay() {
  val m=Memory(task()); val f=Fake(); f.addFailure=ApiFailure("rate limit",true,false,120000)
  SyncEngine(m,f) { 1000 }.run("uuid"); assertEquals(121000,m.task.retryAt)
 }
 @Test fun uncertainHttpRateLimitDoesNotBlindlyCreate() {
  val m=Memory(task()); val f=Fake(); f.addFailure=ApiFailure("HTTP 429",true,true)
  SyncEngine(m,f).run("uuid"); assertEquals(States.UNCERTAIN,m.task.state)
 }
 @Test fun verificationMismatchCannotClaimSuccess() {
  val m=Memory(task()); val f=Fake(); f.remote=f.remote.copy(priority="2")
  assertFalse(SyncEngine(m,f).run("uuid")); assertEquals(States.BLOCKED,m.task.state)
 }
 @Test fun dateMismatchExplainsExistingTaskWithoutAnotherCreation() {
  val m=Memory(task());val f=Fake();f.remote=f.remote.copy(due="2026-11-27")
  val engine=SyncEngine(m,f)
  assertFalse(engine.run("uuid"));assertFalse(engine.run("uuid"))
  assertEquals(States.BLOCKED,m.task.state);assertEquals(1,f.adds)
  assertEquals("task",m.task.taskId);assertEquals("2026-11-28",m.task.due)
  assertTrue(m.task.error.contains("expected 2026-11-28, found 2026-11-27"))
  assertTrue(m.task.error.contains("already exists"))
 }
 @Test fun dueTimeCannotClaimDateOnlySuccess() {
  val m=Memory(task()); val f=Fake(); f.remote=f.remote.copy(hasTime=true)
  SyncEngine(m,f).run("uuid"); assertEquals(States.BLOCKED,m.task.state)
 }
 @Test fun dateFrozenAcrossMidnightAndZoneChange() {
  val t=task(); assertEquals("2026-11-28",t.due); assertEquals("Asia/Bangkok",t.zone)
  val m=Memory(t); val f=Fake(); SyncEngine(m,f).run(t.id); assertEquals(t.due,m.task.due)
  assertEquals("2026-11-28",SyncEngine.remoteDate("2026-11-27T17:00:00Z",ZoneId.of("Asia/Bangkok")))
 }
 @Test fun blankCaptureRejected() {
  assertThrows(IllegalArgumentException::class.java) { Task.capture("uuid","  ","account","inbox") }
 }
 @Test fun retryBackoffCapsForever() {
  assertEquals(listOf(30000L,60000L,120000L,300000L,900000L,900000L),(1..6).map { RetryPolicy.delay(it) })
  assertEquals(900000,RetryPolicy.delay(100000))
 }
 @Test fun saveAndTimerRaceCommitsExactlyOnce() {
  val g=PreviewGate(); assertTrue(g.accept("x",false,true)); assertFalse(g.accept("x",true,true))
 }
 @Test fun editingAndBackgroundPreventAutomaticSubmission() {
  val g=PreviewGate(); g.interrupt(); assertFalse(g.accept("x",true,true)); assertFalse(g.accept("x",false,false))
  assertTrue(g.accept("x",false,true))
 }
 @Test fun emptyPreviewNeverAccepted() { assertFalse(PreviewGate().accept(" ",false,true)) }
 @Test fun deletedListBlocksBeforeAdd() {
  val m=Memory(task());val f=Fake();f.listFailure=ApiFailure("List unavailable")
  SyncEngine(m,f).run("uuid");assertEquals(0,f.adds);assertEquals(States.BLOCKED,m.task.state)
 }
 @Test fun dueRetryPreservesCompletedPriorityStep() {
  val m=Memory(task());val f=Fake();f.dueFailure=ApiFailure("Interrupted due update",true,true)
  val engine=SyncEngine(m,f);engine.run("uuid");assertTrue(m.task.priorityDone);assertFalse(m.task.dueDone)
  f.dueFailure=null;assertTrue(engine.run("uuid"));assertEquals(1,f.adds);assertEquals(1,f.priorities);assertEquals(2,f.dues)
 }
 @Test fun deletedRemoteTaskCannotBeMarkedSynced() {
  val m=Memory(task());val f=Fake();f.remote=f.remote.copy(deleted=true)
  assertFalse(SyncEngine(m,f).run("uuid"));assertEquals(States.BLOCKED,m.task.state)
 }
 @Test fun officialSignatureVector() {
  assertEquals("82044aae4dd676094f23f1ec152159ba",RtmClient.signature("BANANAS",mapOf("yxz" to "foo","feg" to "bar","abc" to "baz")))
 }
 @Test fun delayedReadbackRetriesStoredIdsWithoutAnotherCreation() {
  val m=Memory(task());val f=Fake().apply { readFailure=ApiFailure("Not visible yet",true,kind="REMOTE_NOT_FOUND") }
  val engine=SyncEngine(m,f){1000};engine.run("uuid")
  assertEquals(States.CREATED,m.task.state);assertEquals(1,m.task.verificationMisses);assertEquals(31000,m.task.retryAt)
  f.readFailure=null;assertTrue(engine.run("uuid"));assertEquals(1,f.adds);assertEquals(0,m.task.verificationMisses)
 }
 @Test fun repeatedMissingRemoteTaskRequiresReviewWithoutRecreation() {
  val m=Memory(task());val f=Fake().apply { readFailure=ApiFailure("Missing",true,kind="REMOTE_NOT_FOUND") }
  val engine=SyncEngine(m,f)
  repeat(5){engine.run("uuid")};assertEquals(States.BLOCKED,m.task.state);assertEquals(5,m.task.verificationMisses);assertEquals(1,f.adds)
 }
 @Test fun uncertainCreatePreservesSanitizedFailureCause() {
  val m=Memory(task());val f=Fake().apply { addFailure=ApiFailure("Network timeout during RTM tasks.add",true,true) }
  SyncEngine(m,f).run("uuid")
  assertEquals(States.UNCERTAIN,m.task.state);assertTrue(m.task.error.contains("Network timeout during RTM tasks.add"))
 }

 @Test fun sendReportsActualNetworkPhases() {
  val phases=mutableListOf<String>();val m=Memory(task());val f=Fake()
  assertTrue(SyncEngine(m,f,progress={phases.add(it)}).run("uuid"))
  assertTrue(phases.first().contains("account"));assertTrue(phases.any { it.contains("Sending") })
  assertTrue(phases.last().contains("Verifying"));assertEquals(1,m.task.attempts)
 }

}
