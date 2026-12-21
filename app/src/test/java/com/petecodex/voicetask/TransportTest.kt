package com.petecodex.voicetask
import com.petecodex.voicetask.api.RtmClient
import com.petecodex.voicetask.sync.ApiFailure
import okhttp3.mockwebserver.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class TransportTest {
 @Test fun dateOnlyDueUsesAccountMidnightInUtcAcrossZones() {
  val cases=listOf(
   Triple("America/Chicago","2026-12-17","2026-12-17T06:00:00Z"),
   Triple("America/Chicago","2026-07-17","2026-07-17T05:00:00Z"),
   Triple("America/New_York","2026-03-08","2026-03-08T05:00:00Z"),
   Triple("Asia/Bangkok","2026-12-17","2026-12-16T17:00:00Z")
  )
  for((zone,date,expected) in cases) MockWebServer().use { server ->
   server.enqueue(MockResponse().setBody(JSONObject().put("rsp",JSONObject().put("stat","ok")
    .put("settings",JSONObject().put("timezone",zone))).toString()))
   server.enqueue(MockResponse().setBody("""{"rsp":{"stat":"ok"}}"""))
   val task=com.petecodex.voicetask.outbox.Task.capture("uuid","Literal tomorrow !2 #tag","account","inbox")
    .copy(due=date,zone="Pacific/Honolulu",remoteList="inbox",seriesId="series",taskId="task")
   RtmClient(credentials(),server.url("/").toString()).due(task,"timeline")
   assertTrue(server.takeRequest().body.readUtf8().contains("rtm.settings.getList"))
   val form=server.takeRequest().body.readUtf8().split("&").associate { item ->
    val pair=item.split("=",limit=2)
    java.net.URLDecoder.decode(pair[0],"UTF-8") to java.net.URLDecoder.decode(pair[1],"UTF-8")
   }
   assertEquals(expected,form["due"]);assertEquals("0",form["parse"]);assertEquals("0",form["has_due_time"])
   assertEquals("series",form["taskseries_id"]);assertEquals("task",form["task_id"])
   assertEquals(date,com.petecodex.voicetask.sync.SyncEngine.remoteDate(expected,java.time.ZoneId.of(zone)))
   assertEquals(2,server.requestCount)
  }
 }
 @Test fun missingAccountTimezoneCannotWriteAnUnverifiedDueDate() {
  MockWebServer().use { server ->
   server.enqueue(MockResponse().setBody("""{"rsp":{"stat":"ok","settings":{"timezone":"invalid/zone"}}}"""))
   val task=com.petecodex.voicetask.outbox.Task.capture("uuid","Task","account","inbox")
    .copy(remoteList="inbox",seriesId="series",taskId="task")
   assertThrows(ApiFailure::class.java) { RtmClient(credentials(),server.url("/").toString()).due(task,"timeline") }
   assertEquals(1,server.requestCount)
   assertTrue(server.takeRequest().body.readUtf8().contains("rtm.settings.getList"))
  }
 }
 @Test fun interruptedDownloadIsClassifiedAsNetworkFailure() {
  MockWebServer().use { server ->
   server.enqueue(MockResponse().setBody("{").setHeader("Content-Length","1000").setSocketPolicy(SocketPolicy.DISCONNECT_AT_END))
   val error=assertThrows(ApiFailure::class.java){RtmClient(credentials(),server.url("/").toString()).call("rtm.tasks.getList")}
   assertTrue(error.transient);assertTrue(error.dispatched)
   assertTrue(error.safeMessage.startsWith("Network"))
   assertEquals(1,server.requestCount)
  }
 }
 @Test fun hotelWifiPauseLongerThanThirtySecondsIsTolerated() {
  MockWebServer().use { server ->
   server.enqueue(MockResponse().setBody("""{"rsp":{"stat":"ok"}}""").setBodyDelay(35,java.util.concurrent.TimeUnit.SECONDS))
   val result=RtmClient(credentials(),server.url("/").toString()).call("rtm.tasks.getList")
   assertEquals("ok",result.getString("stat"));assertEquals(1,server.requestCount)
  }
 }

 @Test fun verificationUsesNarrowTitleFilterAndOpaqueIds() {
  MockWebServer().use { server ->
   server.enqueue(MockResponse().setBody("""{"rsp":{"stat":"ok","tasks":{"list":{"id":"inbox","taskseries":{"id":"series","name":"Task","task":{"id":"remote-task","priority":"1","due":"2026-11-29","has_due_time":"0","deleted":""}}}}}}"""))
   val task=com.petecodex.voicetask.outbox.Task.capture("uuid","Task","account","inbox").copy(remoteList="inbox",seriesId="series",taskId="remote-task")
   val remote=RtmClient(credentials(),server.url("/").toString()).read(task)
   assertEquals("remote-task",remote.task)
   assertTrue(server.takeRequest().body.readUtf8().contains("filter="))
  }
 }
 @Test fun missingFilteredIdFallsBackToRecentChanges() {
  MockWebServer().use { server ->
   server.enqueue(MockResponse().setBody("""{"rsp":{"stat":"ok","tasks":{"list":[]}}}"""))
   server.enqueue(MockResponse().setBody("""{"rsp":{"stat":"ok","tasks":{"list":{"id":"inbox","taskseries":{"id":"series","name":"Task","task":{"id":"remote-task","priority":"1","due":"2026-11-29","has_due_time":"0","deleted":""}}}}}}"""))
   val task=com.petecodex.voicetask.outbox.Task.capture("uuid","Task","account","inbox").copy(remoteList="inbox",seriesId="series",taskId="remote-task")
   assertEquals("remote-task",RtmClient(credentials(),server.url("/").toString()).read(task).task)
   assertTrue(server.takeRequest().body.readUtf8().contains("filter="))
   assertTrue(server.takeRequest().body.readUtf8().contains("last_sync="))
  }
 }

 @Test fun connectionRouteFailureFallsBackBeforeSendingBody() {
  MockWebServer().use { server ->
   server.start(java.net.InetAddress.getByName("127.0.0.1"),0)
   server.enqueue(MockResponse().setBody("""{"rsp":{"stat":"ok"}}"""))
   val dns=object:okhttp3.Dns {
    override fun lookup(hostname:String)=listOf(java.net.InetAddress.getByName("127.0.0.2"),java.net.InetAddress.getByName("127.0.0.1"))
   }
   val url=server.url("/").newBuilder().host("fixture.invalid").build().toString()
   val client=RtmClient(credentials(),url,com.petecodex.voicetask.api.rtmHttpClient(dns))
   client.call("rtm.tasks.add")
   assertEquals(1,server.requestCount)
  }
 }
 @Test fun retryableHttpResponseCannotReplayAnAddBody() {
  for(code in listOf(408,503)) {
   MockWebServer().use { server ->
    server.enqueue(MockResponse().setResponseCode(code).setHeader("Retry-After","0"))
    server.enqueue(MockResponse().setBody("""{"rsp":{"stat":"ok"}}"""))
    val error=assertThrows(ApiFailure::class.java) { RtmClient(credentials(),server.url("/").toString()).call("rtm.tasks.add") }
    assertTrue(error.dispatched);assertEquals(1,server.requestCount)
   }
  }
 }

 @Test fun literalAddUsesStableExternalIdAndNoSmartAdd() {
  MockWebServer().use { server ->
   server.enqueue(MockResponse().setBody("""{"rsp":{"stat":"ok","list":{"id":"inbox","taskseries":{"id":"series","name":"tomorrow !2 #tag","task":{"id":"task","priority":"N","due":"","has_due_time":"0"}}}}}"""))
   val api=RtmClient(credentials(),server.url("/").toString())
   val task=com.petecodex.voicetask.outbox.Task.capture("stable-uuid","tomorrow !2 #tag","account","inbox")
   val remote=api.add(task,"timeline")
   assertEquals("series",remote.series)
   val request=server.takeRequest()
   val form=request.body.readUtf8().split("&").associate { item ->
    val pair=item.split("=",limit=2)
    java.net.URLDecoder.decode(pair[0],"UTF-8") to java.net.URLDecoder.decode(pair[1],"UTF-8")
   }
   assertEquals("0",form["parse"]); assertEquals("stable-uuid",form["external_id"])
   assertEquals("tomorrow !2 #tag",form["name"]); assertEquals("inbox",form["list_id"])
   assertFalse(request.requestUrl.toString().contains("fixture-token"))
  }
 }

 private fun credentials() = JSONObject().put("key","fixture-key").put("secret","fixture-secret").put("token","fixture-token")
 @Test fun serverDisconnectAfterRequestHasAmbiguousOutcome() {
  MockWebServer().use { server ->
   server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST))
   val api=RtmClient(credentials(),server.url("/").toString())
   val error=assertThrows(ApiFailure::class.java) { api.call("rtm.tasks.add",mapOf("name" to "literal #tag !2 tomorrow")) }
   assertTrue(error.dispatched); assertEquals(1,server.requestCount)
  }
 }
 @Test fun malformedResponseIsDispatchedAndSanitized() {
  MockWebServer().use { server ->
   server.enqueue(MockResponse().setBody("not json fixture-token"))
   val error=assertThrows(ApiFailure::class.java) { RtmClient(credentials(),server.url("/").toString()).call("rtm.tasks.add") }
   assertTrue(error.dispatched); assertFalse(error.safeMessage.contains("fixture-token"))
  }
 }
 @Test fun explicitAuthRejectionIsPermanent() {
  MockWebServer().use { server ->
   server.enqueue(MockResponse().setBody("""{"rsp":{"stat":"fail","err":{"code":"98","msg":"fixture-token"}}}"""))
   val error=assertThrows(ApiFailure::class.java) { RtmClient(credentials(),server.url("/").toString()).call("rtm.tasks.add") }
   assertFalse(error.transient); assertFalse(error.dispatched); assertFalse(error.safeMessage.contains("fixture-token"))
  }
 }
 @Test fun rateLimitPreservesRetryAfter() {
  MockWebServer().use { server ->
   server.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After","120"))
   val error=assertThrows(ApiFailure::class.java) { RtmClient(credentials(),server.url("/").toString()).call("rtm.tasks.add") }
   assertTrue(error.dispatched); assertTrue(error.transient); assertEquals(120000,error.retryAfter)
  }
 }
 @Test fun malformedOutcomeWithoutStatCannotBeTreatedAsExplicitRejection() {
  MockWebServer().use { server ->
   server.enqueue(MockResponse().setBody("{\"rsp\":{}}"))
   val error=assertThrows(ApiFailure::class.java) { RtmClient(credentials(),server.url("/").toString()).call("rtm.tasks.add") }
   assertTrue(error.dispatched);assertTrue(error.transient)
  }
 }
 @Test fun validRtmServiceRejectionIsConclusiveEvenWithHttp503() {
  MockWebServer().use { server ->
   server.enqueue(MockResponse().setResponseCode(503).setBody("{\"rsp\":{\"stat\":\"fail\",\"err\":{\"code\":\"105\"}}}"))
   val error=assertThrows(ApiFailure::class.java) { RtmClient(credentials(),server.url("/").toString()).call("rtm.tasks.add") }
   assertFalse(error.dispatched);assertTrue(error.transient);assertTrue(error.safeMessage.contains("tasks.add"))
  }
 }
 @Test fun missingKnownRemoteIdsIsRetryableAndNeverAdds() {
  MockWebServer().use { server ->
   repeat(3) {server.enqueue(MockResponse().setBody("{\"rsp\":{\"stat\":\"ok\",\"tasks\":{\"list\":[]}}}"))}
   val task=com.petecodex.voicetask.outbox.Task.capture("uuid","Task","account","inbox").copy(remoteList="inbox",seriesId="series",taskId="task")
   val error=assertThrows(ApiFailure::class.java) { RtmClient(credentials(),server.url("/").toString()).read(task) }
   assertTrue(error.transient);assertEquals("REMOTE_NOT_FOUND",error.kind);assertEquals(3,server.requestCount)
   repeat(3){assertTrue(server.takeRequest().body.readUtf8().contains("rtm.tasks.getList"))}
  }
 }
 @Test fun recoverySearchIncludesCompletedAndArchivedListsWithoutAWrite() {
  MockWebServer().use { server ->
   val remote=JSONObject().put("id","remote").put("completed","2026-11-29T00:00:00Z").put("added","2026-11-28T00:00:00Z")
   val series=JSONObject().put("id","series").put("name","Task").put("task",remote)
   server.enqueue(MockResponse().setBody(JSONObject().put("rsp",JSONObject().put("stat","ok").put("tasks",JSONObject().put("list",JSONObject().put("id","work").put("taskseries",series)))).toString()))
   server.enqueue(MockResponse().setBody("{\"rsp\":{\"stat\":\"ok\",\"lists\":{\"list\":{\"id\":\"work\",\"name\":\"Work\"}}}}"))
   val task=com.petecodex.voicetask.outbox.Task.capture("uuid","Task","account","inbox")
   val match=RtmClient(credentials(),server.url("/").toString()).search(task).single()
   assertEquals("work",match.list);assertEquals("Work",match.listName);assertTrue(match.completed)
   val request=java.net.URLDecoder.decode(server.takeRequest().body.readUtf8(),"UTF-8")
   assertTrue(request.contains("status:completed"));assertTrue(request.contains("includeArchived:true"));assertFalse(request.contains("list_id="))
   assertTrue(server.takeRequest().body.readUtf8().contains("rtm.lists.getList"))
  }
 }

 @Test fun malformedSearchCannotBeMistakenForNoMatches() {
  MockWebServer().use { server ->
   server.enqueue(MockResponse().setBody("{\"rsp\":{\"stat\":\"ok\",\"tasks\":{\"list\":\"unexpected\"}}}"))
   val task=com.petecodex.voicetask.outbox.Task.capture("uuid","Task","account","inbox")
   assertThrows(ApiFailure::class.java) { RtmClient(credentials(),server.url("/").toString()).search(task) }
   assertEquals(1,server.requestCount)
  }
 }

}
