package com.petecodex.voicetask.api
import com.petecodex.voicetask.outbox.Task
import com.petecodex.voicetask.sync.*
import okhttp3.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.SocketTimeoutException
import java.security.MessageDigest
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

fun array(value: Any?): List<JSONObject> = when(value) {
 is JSONArray -> (0 until value.length()).map { value.getJSONObject(it) }
 is JSONObject -> listOf(value)
 else -> emptyList()
}
private object RtmRateGate {
 private var next = 0L
 @Synchronized fun acquire() {
  val remaining = next - System.nanoTime()
  if (remaining > 0) TimeUnit.NANOSECONDS.sleep(remaining)
  next = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(1050)
 }
}
internal fun rtmHttpClient(dns: Dns = Dns.SYSTEM): OkHttpClient = OkHttpClient.Builder()
 .dns(dns).retryOnConnectionFailure(true).followRedirects(false).followSslRedirects(false)
 .connectTimeout(45,TimeUnit.SECONDS).readTimeout(90,TimeUnit.SECONDS).writeTimeout(45,TimeUnit.SECONDS)
 .callTimeout(240,TimeUnit.SECONDS).build()

/** Allow connection-route recovery but prohibit any second write of a request body. */
private class SingleUseBody(private val delegate: RequestBody) : RequestBody() {
 private val written = java.util.concurrent.atomic.AtomicBoolean(false)
 override fun contentType() = delegate.contentType()
 override fun contentLength() = delegate.contentLength()
 override fun isOneShot() = true
 override fun writeTo(sink: okio.BufferedSink) {
  check(written.compareAndSet(false,true)) { "Request body cannot be replayed." }
  delegate.writeTo(sink)
 }
}
class RtmClient(private val credentials: JSONObject,
 private val endpoint: String = "https://api.rememberthemilk.com/services/rest/",
 private val client: OkHttpClient = rtmHttpClient()) : RtmGateway, RecoveryGateway {
 companion object {
  fun signature(secret: String, parameters: Map<String,String>): String =
   MessageDigest.getInstance("MD5").digest((secret + parameters.toSortedMap().entries.joinToString("") { it.key + it.value })
    .toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it.toInt() and 255) }
 }
 fun call(method: String, args: Map<String,String> = emptyMap(), auth: Boolean = true): JSONObject {
  if (credentials.optString("key").isBlank() || credentials.optString("secret").isBlank())
   throw ApiFailure("Configure the RTM API key and shared secret.")
  val p = sortedMapOf("method" to method, "api_key" to credentials.getString("key"), "format" to "json", "v" to "2")
  if (auth) {
   val token = credentials.optString("token")
   if (token.isBlank()) throw ApiFailure("Connect Remember The Milk.")
   p["auth_token"] = token
  }
  p.putAll(args)
  p["api_sig"] = signature(credentials.getString("secret"),p)
  var dispatched = false
  val local = client.newBuilder().eventListener(object : EventListener() {
   override fun requestBodyStart(call: Call) { dispatched = true }
  }).build()
  val form = FormBody.Builder().apply { p.forEach { (k,v) -> add(k,v) } }.build()
  try {
   if (endpoint.startsWith("https://api.rememberthemilk.com/")) {
    try { RtmRateGate.acquire() } catch (_: InterruptedException) {
     Thread.currentThread().interrupt()
     throw ApiFailure("Request interrupted before dispatch.",true,false)
    }
   }
   local.newCall(Request.Builder().url(endpoint).post(SingleUseBody(form)).build()).execute().use { response ->
    val raw = response.body?.string().orEmpty()
    val rsp = try { JSONObject(raw).getJSONObject("rsp") } catch (_: org.json.JSONException) { null }
    val code=rsp?.optJSONObject("err")?.optString("code")?.takeIf { it.isNotBlank() && it.length<=6 && it.all(Char::isDigit) }
    // Only an explicit, well-formed RTM failure proves that the add was rejected.
    if(rsp?.optString("stat")=="fail" && code!=null)
     throw ApiFailure("RTM rejected " + method.removePrefix("rtm.") + " (code " + code + ").",code=="105",false)
    if (!response.isSuccessful) {
     val after = response.header("Retry-After")?.let { value ->
      value.toLongOrNull()?.times(1000) ?: runCatching {
       ZonedDateTime.parse(value,DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() - System.currentTimeMillis()
      }.getOrDefault(0)
     }?.coerceAtLeast(0) ?: 0
     throw ApiFailure("RTM " + method.removePrefix("rtm.") + " returned HTTP " + response.code + ".",
      response.code==429 || response.code>=500,dispatched,after)
    }
    if(rsp==null || rsp.optString("stat")!="ok")
     throw ApiFailure("RTM " + method.removePrefix("rtm.") + " returned an unreadable confirmation.",true,dispatched)
    return rsp
   }
  } catch (e: ApiFailure) { throw e }
  catch (_: SocketTimeoutException) { throw ApiFailure("Network timeout during RTM " + method.removePrefix("rtm.") +
   (if(dispatched) "; request body may have reached RTM." else "; request body was not sent."),true,dispatched) }
  catch (_: IOException) { throw ApiFailure("Network interrupted during RTM " + method.removePrefix("rtm.") +
   (if(dispatched) "; request body may have reached RTM." else "; request body was not sent."),true,dispatched) }
 }

 fun beginAuth(): String {
  val frob = call("rtm.auth.getFrob",auth=false).getString("frob")
  val p = sortedMapOf("api_key" to credentials.getString("key"),"perms" to "write","frob" to frob)
  val url = HttpUrl.Builder().scheme("https").host("www.rememberthemilk.com").addPathSegments("services/auth/")
  p.forEach { (k,v) -> url.addQueryParameter(k,v) }
  url.addQueryParameter("api_sig",signature(credentials.getString("secret"),p))
  credentials.put("frob",frob)
  return url.build().toString()
 }
 fun completeAuth(): JSONObject {
  val auth = call("rtm.auth.getToken",mapOf("frob" to credentials.getString("frob")),false).getJSONObject("auth")
  if (auth.getString("perms") !in listOf("write","delete")) throw ApiFailure("Write authorization required.")
  val result = JSONObject(credentials.toString()).put("token",auth.getString("token")).put("account",auth.getJSONObject("user").getString("id"))
  result.remove("frob"); return result
 }
 override fun account(): String {
  val auth = call("rtm.auth.checkToken").getJSONObject("auth")
  if (auth.getString("perms") !in listOf("write","delete")) throw ApiFailure("Write authorization required.")
  return auth.getJSONObject("user").getString("id")
 }
 override fun zone(): ZoneId {
  val settings = call("rtm.settings.getList").getJSONObject("settings")
  return try { ZoneId.of(settings.getString("timezone")) } catch (_: Exception) {
   throw ApiFailure("RTM timezone could not be verified.")
  }
 }
 data class RtmList(val id: String, val name: String, val inbox: Boolean)
 fun lists(): List<RtmList> = array(call("rtm.lists.getList").getJSONObject("lists").opt("list"))
  .filter { it.optString("smart") != "1" && it.optString("deleted") != "1" && it.optString("archived") != "1" &&
   (it.optString("locked") != "1" || it.optString("position") == "-1") }
  .map { RtmList(it.getString("id"),it.getString("name"),it.optString("position") == "-1") }
 override fun resolveList(selected: String): String {
  val lists = lists()
  return (if (selected.isBlank()) lists.singleOrNull { it.inbox } else lists.singleOrNull { it.id == selected })
   ?.id ?: throw ApiFailure("Destination list is unavailable. Choose a normal list.")
 }
 override fun timeline(): String = call("rtm.timelines.create").getString("timeline")
 override fun add(task: Task, timeline: String): Remote {
  val rsp = call("rtm.tasks.add",mapOf("timeline" to timeline,"list_id" to task.listId,"name" to task.title,
   "parse" to "0","external_id" to task.id))
  return try { parseLists(rsp.opt("list")).single() } catch (_: Exception) {
   throw ApiFailure("Create response missing identifiers.",dispatched=true)
  }
 }
 private fun ids(t: Task, timeline: String) = mapOf("timeline" to timeline,"list_id" to t.remoteList,"taskseries_id" to t.seriesId,"task_id" to t.taskId)
 override fun priority(task: Task, timeline: String) { call("rtm.tasks.setPriority",ids(task,timeline) + ("priority" to "1")) }
 override fun due(task: Task, timeline: String) {
  // RTM expects a UTC instant even for a date-only task. A bare ISO date is
  // interpreted at UTC midnight and can become the previous day west of UTC.
  // Keep the frozen calendar date, expressed as midnight in the RTM account zone.
  val midnight = java.time.LocalDate.parse(task.due).atStartOfDay(zone()).toInstant().toString()
  call("rtm.tasks.setDueDate",ids(task,timeline) +
   mapOf("due" to midnight,"has_due_time" to "0","parse" to "0"))
 }
 override fun read(task: Task): Remote {
  // Fetch recent modifications first; identity is ALWAYS verified by stored opaque IDs.
  val cutoff=runCatching {
   java.time.LocalDateTime.parse(task.capturedAt).atZone(ZoneId.of(task.zone)).toInstant()
    .minus(java.time.Duration.ofDays(1)).toString()
  }.getOrNull()
  fun fetch(extra: Map<String,String>): Remote? = parseLists(call("rtm.tasks.getList",mapOf("list_id" to task.remoteList)+extra)
   .getJSONObject("tasks").opt("list")).singleOrNull { it.series == task.seriesId && it.task == task.taskId }
  val titleFilter="name:" + JSONObject.quote(task.title) + " AND (status:incomplete OR status:completed) AND includeArchived:true"
  fetch(mapOf("filter" to titleFilter))?.let { return it }
  if(cutoff!=null) fetch(mapOf("last_sync" to cutoff))?.let { return it }
  // Wrong phone clock or older explicitly linked task: fall back without guessing identity.
  return fetch(emptyMap()) ?: throw ApiFailure("RTM has not returned the stored task identifiers.",true,kind="REMOTE_NOT_FOUND")
 }
 override fun search(task: Task): List<Remote> {
  // Search every list and both completion states. Results are candidates, never automatic identity.
  val filter="name:" + JSONObject.quote(task.title) + " AND (status:incomplete OR status:completed) AND includeArchived:true"
  val matches=parseLists(call("rtm.tasks.getList",mapOf("filter" to filter)).getJSONObject("tasks").opt("list"))
   .filter { it.title==task.title && !it.deleted }
  if(matches.isEmpty()) return emptyList()
  val names=array(call("rtm.lists.getList").getJSONObject("lists").opt("list"))
   .associate { it.getString("id") to it.optString("name","RTM list") }
  return matches.map { it.copy(listName=names[it.list] ?: "RTM list") }
 }
 private fun taskObjects(value: Any?): List<JSONObject> = when(value) {
  null, JSONObject.NULL -> emptyList()
  is JSONObject -> listOf(value)
  is JSONArray -> (0 until value.length()).map { value.optJSONObject(it) ?: throw ApiFailure("RTM returned malformed task data.",true) }
  else -> throw ApiFailure("RTM returned malformed task data.",true)
 }
 private fun parseLists(value: Any?): List<Remote> = taskObjects(value).flatMap { list ->
  taskObjects(list.opt("taskseries")).flatMap { s -> taskObjects(s.opt("task")).map { t ->
   Remote(list.getString("id"),s.getString("id"),t.getString("id"),s.getString("name"),
    t.optString("priority"),t.optString("due"),t.optString("has_due_time") == "1",s.optString("external_id"),t.optString("deleted").isNotBlank(),t.optString("added"),t.optString("completed").isNotBlank())
  } }
 }
}
