package com.petecodex.voicetask.sync

import com.petecodex.voicetask.outbox.*
import java.time.*

data class Remote(val list: String, val series: String, val task: String, val title: String,
 val priority: String, val due: String, val hasTime: Boolean, val externalId: String = "", val deleted: Boolean = false, val added: String = "",
 val completed: Boolean = false, val listName: String = "")
class ApiFailure(val safeMessage: String, val transient: Boolean = false, val dispatched: Boolean = false,
 val retryAfter: Long = 0, val kind: String = "") : Exception(safeMessage)
interface RtmGateway {
 fun account(): String
 fun zone(): ZoneId
 fun resolveList(selected: String): String
 fun timeline(): String
 fun add(task: Task, timeline: String): Remote
 fun priority(task: Task, timeline: String)
 fun due(task: Task, timeline: String)
 fun read(task: Task): Remote
}
interface TaskStore {
 fun get(id: String): Task?
 fun save(task: Task)
}
object RetryPolicy {
 fun delay(attempt: Int): Long = longArrayOf(30,60,120,300,900)[(attempt - 1).coerceIn(0,4)] * 1000
}
class SyncEngine(private val store: TaskStore, private val api: RtmGateway, private val progress: (String)->Unit = {}, private val now: () -> Long = System::currentTimeMillis) {
 fun run(id: String): Boolean {
  var t = store.get(id) ?: return false
  if (t.state !in setOf(States.QUEUED, States.CREATED)) return false
  t = t.copy(attempts = t.attempts + 1)
  store.save(t)
  try {
   progress("Checking the RTM account…")
   if (t.accountId.isBlank() || api.account() != t.accountId)
    throw ApiFailure("Account mismatch. Reconnect the original account.")
   progress("Preparing RTM synchronization…")
   val timeline = api.timeline()
   if (t.state == States.QUEUED) {
    progress("Checking the destination list…")
    t = t.copy(listId = api.resolveList(t.listId))
    store.save(t)
    t = t.copy(state = States.ADDING)
    store.save(t) // durable boundary BEFORE add
    progress("Sending the task to RTM…")
    val remote = try { api.add(t, timeline) } catch (e: ApiFailure) {
     if (e.dispatched) {
      store.save(t.copy(state = States.UNCERTAIN, claimed = false,
       error = "RTM creation could not be confirmed. " + e.safeMessage + " Check RTM before sending again."))
      return false
     }
     t = t.copy(state = States.QUEUED)
     throw e
    } catch (_: Exception) {
     store.save(t.copy(state = States.UNCERTAIN, claimed = false, error = "Create response was not trustworthy. Review RTM."))
     return false
    }
    if (remote.list.isBlank() || remote.series.isBlank() || remote.task.isBlank()) {
     store.save(t.copy(state = States.UNCERTAIN, claimed = false, error = "Create returned incomplete identifiers. Review RTM."))
     return false
    }
    t = t.copy(state = States.CREATED, remoteList = remote.list, seriesId = remote.series, taskId = remote.task)
    store.save(t)
   }
   if (!t.priorityDone) {
    progress("Setting RTM priority…")
    api.priority(t, timeline)
    t = t.copy(priorityDone = true); store.save(t)
   }
   if (!t.dueDone) {
    progress("Setting the original due date…")
    api.due(t, timeline)
    t = t.copy(dueDone = true); store.save(t)
   }
   progress("Verifying the task in RTM…")
   val r = api.read(t)
   val date = remoteDate(r.due, api.zone())
   if (r.list != t.remoteList || r.list != t.listId || r.series != t.seriesId || r.task != t.taskId ||
    r.deleted || r.title != t.title || r.priority != "1" || r.hasTime)
    throw ApiFailure("Remote fields differ. Review the RTM task.")
   if (date != t.due)
    throw ApiFailure("RTM due date differs: expected ${t.due}, found ${date.ifBlank { "unreadable date" }}. The task already exists; review it rather than sending a new copy.")
   store.save(t.copy(state = States.SYNCED, claimed = false, error = "", retryAt = 0, verificationMisses = 0))
   return true
  } catch (e: ApiFailure) {
   if(e.kind=="REMOTE_NOT_FOUND" && t.seriesId.isNotBlank()) {
    val misses=t.verificationMisses+1
    store.save(t.copy(state=if(misses<5) States.CREATED else States.BLOCKED,claimed=false,
     verificationMisses=misses,error=if(misses<5) "RTM has not returned the created task yet. Verification will retry using its saved identifiers; no new copy will be created."
      else "RTM still cannot return this task after repeated checks. Use Check RTM or Delete locally; no automatic re-creation is allowed.",
     retryAt=if(misses<5) now()+RetryPolicy.delay(misses) else 0))
    return false
   }
   store.save(t.copy(state = if (e.transient) t.state else States.BLOCKED, claimed = false,
    error = e.safeMessage, retryAt = if (e.transient) now() + maxOf(RetryPolicy.delay(t.attempts),e.retryAfter) else 0))
  } catch (_: Exception) {
   store.save(t.copy(state = if (t.state == States.ADDING) States.UNCERTAIN else t.state,
    claimed = false, error = "Interrupted operation; retained locally.",
    retryAt = now() + RetryPolicy.delay(t.attempts)))
  }
  return false
 }
 companion object {
  fun remoteDate(value: String, zone: ZoneId): String = try {
   if (value.length == 10) LocalDate.parse(value).toString() else Instant.parse(value).atZone(zone).toLocalDate().toString()
  } catch (_: Exception) { "" }
 }
}
