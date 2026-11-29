package com.petecodex.voicetask.sync

import com.petecodex.voicetask.outbox.*

interface RecoveryGateway {
 fun account(): String
 fun search(task: Task): List<Remote>
 fun read(task: Task): Remote
}
interface RecoveryStore {
 fun get(id: String): Task?
 fun commit(expected: Task, replacement: Task, action: String): Boolean
}
data class RecoverySearch(val original: Task, val matches: List<Remote>)
object RecoveryRules {
 fun sameAttempt(a: Task, b: Task): Boolean = !a.claimed && !b.claimed &&
  a.id==b.id && a.title==b.title && a.accountId==b.accountId && a.listId==b.listId &&
  a.due==b.due && a.capturedAt==b.capturedAt && a.zone==b.zone && a.state==b.state &&
  a.attempts==b.attempts && a.verificationMisses==b.verificationMisses && a.remoteList==b.remoteList && a.seriesId==b.seriesId && a.taskId==b.taskId
 fun reviewable(t: Task) = !t.claimed && (t.state==States.UNCERTAIN || (t.state==States.BLOCKED && t.mayExist))
}
/** Lookups never create tasks. A title match only becomes identity after explicit user selection. */
class TaskRecovery(private val store: RecoveryStore, private val api: RecoveryGateway) {
 private fun current(t: Task): Task {
  val actual=store.get(t.id) ?: throw ApiFailure("This local task has already been removed.")
  if(!RecoveryRules.reviewable(actual) || !RecoveryRules.sameAttempt(actual,t))
   throw ApiFailure("This task changed or is being sent. Reopen its recovery options.")
  if(actual.accountId.isBlank() || api.account()!=actual.accountId)
   throw ApiFailure("Reconnect the original RTM account before checking this task.")
  return actual
 }
 fun search(id: String): RecoverySearch {
  val task=store.get(id) ?: throw ApiFailure("This local task has already been removed.")
  current(task)
  val matches=api.search(task).filter { !it.deleted && it.title==task.title }
   .distinctBy { Triple(it.list,it.series,it.task) }
  return RecoverySearch(task,matches)
 }
 fun link(result: RecoverySearch, selected: Remote) {
  val task=current(result.original)
  if(result.matches.none { it.list==selected.list && it.series==selected.series && it.task==selected.task })
   throw ApiFailure("Choose a task from the latest RTM results.")
  val linked=task.copy(listId=selected.list,remoteList=selected.list,seriesId=selected.series,taskId=selected.task)
  val remote=api.read(linked)
  if(remote.deleted || remote.title!=task.title || remote.list!=selected.list ||
   remote.series!=selected.series || remote.task!=selected.task)
   throw ApiFailure("The selected RTM task changed. Check RTM again.")
  if(!store.commit(task,linked.copy(state=States.CREATED,claimed=false,priorityDone=false,dueDone=false,
    retryAt=0,error="",attentionNotified=false,verificationMisses=0),"USER_LINKED_EXISTING"))
   throw ApiFailure("This task changed. Reopen its recovery options.")
 }
 fun resendAfterReview(result: RecoverySearch, duplicateRiskAccepted: Boolean) {
  if(!duplicateRiskAccepted) throw ApiFailure("Confirm that you checked RTM and accept the possible duplicate.")
  val task=current(result.original)
  if(result.matches.isNotEmpty() || api.search(task).any { !it.deleted && it.title==task.title })
   throw ApiFailure("RTM now has a matching task. Check the results before sending again.")
  val queued=task.copy(state=States.QUEUED,claimed=false,remoteList="",seriesId="",taskId="",
   priorityDone=false,dueDone=false,retryAt=0,attentionNotified=false,verificationMisses=0,
   error="Resend explicitly approved after RTM review; original due date retained.")
  if(!store.commit(task,queued,"USER_APPROVED_RESEND"))
   throw ApiFailure("This task changed. Reopen its recovery options.")
 }
}
