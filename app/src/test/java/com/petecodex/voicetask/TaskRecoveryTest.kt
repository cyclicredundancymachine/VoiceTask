package com.petecodex.voicetask

import com.petecodex.voicetask.outbox.*
import com.petecodex.voicetask.sync.*
import org.junit.Assert.*
import org.junit.Test
import java.time.*

class TaskRecoveryTest {
 private fun task()=Task.capture("uuid","Buy milk","account","inbox",
  ZonedDateTime.of(2026,11,28,23,59,0,0,ZoneId.of("Asia/Bangkok"))).copy(state=States.UNCERTAIN,attempts=2,error="Network timeout during tasks.add")
 private val remote=Remote("work","series","remote","Buy milk","N","",false,listName="Work")
 private class Memory(var value: Task?): RecoveryStore {
  var commits=0;var action=""
  override fun get(id: String)=value?.takeIf { it.id==id }
  override fun commit(expected: Task,replacement: Task,action: String): Boolean {
   val current=value ?: return false
   if(!RecoveryRules.sameAttempt(current,expected))return false
   value=replacement;commits++;this.action=action;return true
  }
 }
 private class Fake: RecoveryGateway {
  var owner="account";var matches=listOf<Remote>();var observed: Remote?=null
  var searchError: ApiFailure?=null;var searches=0;var reads=0
  override fun account()=owner
  override fun search(task: Task): List<Remote> { searches++;searchError?.let { throw it };return matches }
  override fun read(task: Task): Remote { reads++;return observed ?: error("Missing fixture") }
 }
 @Test fun checkingEmptyResultsNeverRequeuesOrCreates() {
  val m=Memory(task());val f=Fake();val result=TaskRecovery(m,f).search("uuid")
  assertTrue(result.matches.isEmpty());assertEquals(States.UNCERTAIN,m.value!!.state);assertEquals(0,m.commits)
 }
 @Test fun titleMatchesAreOnlyCandidatesUntilUserConfirms() {
  val m=Memory(task());val f=Fake().apply { matches=listOf(remote) }
  assertEquals(1,TaskRecovery(m,f).search("uuid").matches.size)
  assertEquals(States.UNCERTAIN,m.value!!.state);assertEquals(0,m.commits)
 }
 @Test fun wrongAccountCannotSearchOrMutate() {
  val m=Memory(task());val f=Fake().apply { owner="other" }
  assertThrows(ApiFailure::class.java) { TaskRecovery(m,f).search("uuid") }
  assertEquals(0,f.searches);assertEquals(0,m.commits)
 }
 @Test fun deletedAndDifferentTitlesAreNotMatches() {
  val m=Memory(task());val f=Fake().apply { matches=listOf(remote.copy(deleted=true),remote.copy(title="Buy milk tomorrow")) }
  assertTrue(TaskRecovery(m,f).search("uuid").matches.isEmpty())
 }
 @Test fun confirmedLinkUsesRevalidatedOpaqueIdsAndPreservesOriginalDate() {
  val original=task();val m=Memory(original);val f=Fake().apply { matches=listOf(remote);observed=remote }
  val recovery=TaskRecovery(m,f);recovery.link(recovery.search("uuid"),remote)
  val actual=m.value!!
  assertEquals(States.CREATED,actual.state);assertEquals("work",actual.listId);assertEquals("remote",actual.taskId)
  assertEquals(original.id,actual.id);assertEquals(original.due,actual.due);assertEquals(original.capturedAt,actual.capturedAt)
  assertEquals(original.zone,actual.zone);assertEquals(original.accountId,actual.accountId)
  assertFalse(actual.priorityDone);assertFalse(actual.dueDone);assertEquals("USER_LINKED_EXISTING",m.action)
 }
 @Test fun unlistedSelectionCannotBeLinked() {
  val m=Memory(task());val f=Fake();val recovery=TaskRecovery(m,f)
  assertThrows(ApiFailure::class.java) { recovery.link(recovery.search("uuid"),remote) }
  assertEquals(0,f.reads);assertEquals(0,m.commits)
 }
 @Test fun changedRemoteTitleOrIdsCannotBeLinked() {
  for(changed in listOf(remote.copy(title="Different"),remote.copy(task="other"),remote.copy(deleted=true))) {
   val m=Memory(task());val f=Fake().apply { matches=listOf(remote);observed=changed };val recovery=TaskRecovery(m,f)
   assertThrows(ApiFailure::class.java) { recovery.link(recovery.search("uuid"),remote) };assertEquals(0,m.commits)
  }
 }
 @Test fun staleLocalRecordCannotBeOverwrittenByRecovery() {
  val m=Memory(task());val f=Fake().apply { matches=listOf(remote);observed=remote };val recovery=TaskRecovery(m,f)
  val result=recovery.search("uuid");m.value=m.value!!.copy(attempts=3)
  assertThrows(ApiFailure::class.java) { recovery.link(result,remote) };assertEquals(0,m.commits)
 }
 @Test fun localDeletionDuringLookupCannotBeUndone() {
  val m=Memory(task());val f=Fake().apply { matches=listOf(remote);observed=remote };val recovery=TaskRecovery(m,f)
  val result=recovery.search("uuid");m.value=null
  assertThrows(ApiFailure::class.java) { recovery.link(result,remote) };assertNull(m.value)
 }
 @Test fun resendRequiresExplicitAcknowledgment() {
  val m=Memory(task());val f=Fake();val recovery=TaskRecovery(m,f)
  assertThrows(ApiFailure::class.java) { recovery.resendAfterReview(recovery.search("uuid"),false) }
  assertEquals(States.UNCERTAIN,m.value!!.state);assertEquals(0,m.commits)
 }
 @Test fun newlyVisibleRemoteTaskPreventsResend() {
  val m=Memory(task());val f=Fake();val recovery=TaskRecovery(m,f);val result=recovery.search("uuid")
  f.matches=listOf(remote)
  assertThrows(ApiFailure::class.java) { recovery.resendAfterReview(result,true) };assertEquals(0,m.commits)
 }
 @Test fun failedFreshSearchNeverAuthorizesResend() {
  val m=Memory(task());val f=Fake();val recovery=TaskRecovery(m,f);val result=recovery.search("uuid")
  f.searchError=ApiFailure("offline",true)
  assertThrows(ApiFailure::class.java) { recovery.resendAfterReview(result,true) };assertEquals(0,m.commits)
 }
 @Test fun approvedResendIsQueuedOnceAndKeepsOriginalUuidAccountAndDate() {
  val original=task();val m=Memory(original);val f=Fake();val recovery=TaskRecovery(m,f);val result=recovery.search("uuid")
  recovery.resendAfterReview(result,true)
  val actual=m.value!!
  assertEquals(States.QUEUED,actual.state);assertEquals(original.id,actual.id);assertEquals(original.due,actual.due)
  assertEquals(original.capturedAt,actual.capturedAt);assertEquals(original.accountId,actual.accountId)
  assertEquals(original.attempts,actual.attempts);assertEquals("USER_APPROVED_RESEND",m.action)
  assertThrows(ApiFailure::class.java) { recovery.resendAfterReview(result,true) };assertEquals(1,m.commits)
 }
 @Test fun accountSwitchAfterLookupPreventsResend() {
  val m=Memory(task());val f=Fake();val recovery=TaskRecovery(m,f);val result=recovery.search("uuid");f.owner="other"
  assertThrows(ApiFailure::class.java) { recovery.resendAfterReview(result,true) };assertEquals(0,m.commits)
 }
}
