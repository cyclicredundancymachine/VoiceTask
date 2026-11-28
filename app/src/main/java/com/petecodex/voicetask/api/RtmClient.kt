package com.petecodex.voicetask.api
import com.petecodex.voicetask.outbox.Task
import com.petecodex.voicetask.sync.*
import okhttp3.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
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
 private val client: OkHttpClient = rtmHttpClient()) : RtmGateway {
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
   override fun requestHeadersStart(call: Call) { dispatched = true }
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
    if (!response.isSuccessful) {
     val after = response.header("Retry-After")?.let { s ->
      s.toLongOrNull()?.times(1000) ?: runCatching {
       ZonedDateTime.parse(s,DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() - System.currentTimeMillis()
      }.getOrDefault(0)
     }?.coerceAtLeast(0) ?: 0
     throw ApiFailure("RTM HTTP " + response.code + ".", response.code == 429 || response.code >= 500, dispatched, after)
    }
    val raw = response.body?.string().orEmpty()
    val rsp = try { JSONObject(raw).getJSONObject("rsp") }
     catch (_: org.json.JSONException) { throw ApiFailure("Waiting to retry: RTM returned an unreadable response. Your task is retained locally.",true,dispatched) }
    if (rsp.optString("stat") != "ok") {
     val code = rsp.optJSONObject("err")?.optString("code")?.takeIf { it.length <= 6 && it.all(Char::isDigit) } ?: "unknown"
     throw ApiFailure("RTM rejected request (code " + code + ").", code == "105", false)
    }
    return rsp
   }
  } catch (e: ApiFailure) { throw e }
  catch (_: IOException) { throw ApiFailure("Network unavailable or interrupted.",true,dispatched) }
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
 override fun due(task: Task, timeline: String) { call("rtm.tasks.setDueDate",ids(task,timeline) +
  mapOf("due" to task.due,"has_due_time" to "0","parse" to "0")) }
 override fun read(task: Task): Remote {
  // Fetch recent modifications first; identity is ALWAYS verified by stored opaque IDs.
  val cutoff=runCatching {
   java.time.LocalDateTime.parse(task.capturedAt).atZone(ZoneId.of(task.zone)).toInstant()
    .minus(java.time.Duration.ofDays(1)).toString()
  }.getOrNull()
  fun fetch(extra: Map<String,String>): Remote? = parseLists(call("rtm.tasks.getList",mapOf("list_id" to task.remoteList)+extra)
   .getJSONObject("tasks").opt("list")).singleOrNull { it.series == task.seriesId && it.task == task.taskId }
  if(cutoff!=null) fetch(mapOf("last_sync" to cutoff))?.let { return it }
  // Wrong phone clock or older explicitly linked task: fall back without guessing identity.
  return fetch(emptyMap()) ?: throw ApiFailure("Remote task not found. Review outbox.")
 }
 private fun parseLists(value: Any?): List<Remote> = array(value).flatMap { list ->
  array(list.opt("taskseries")).flatMap { s -> array(s.opt("task")).map { t ->
   Remote(list.getString("id"),s.getString("id"),t.getString("id"),s.getString("name"),
    t.optString("priority"),t.optString("due"),t.optString("has_due_time") == "1",s.optString("external_id"),t.optString("deleted").isNotBlank())
  } }
 }
}
