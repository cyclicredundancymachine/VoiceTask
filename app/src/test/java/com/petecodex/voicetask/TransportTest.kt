package com.petecodex.voicetask
import com.petecodex.voicetask.api.RtmClient
import com.petecodex.voicetask.sync.ApiFailure
import okhttp3.mockwebserver.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class TransportTest {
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

 @Test fun verificationUsesRecentChangesAndOpaqueIds() {
  MockWebServer().use { server ->
   server.enqueue(MockResponse().setBody("""{"rsp":{"stat":"ok","tasks":{"list":{"id":"inbox","taskseries":{"id":"series","name":"Task","task":{"id":"remote-task","priority":"1","due":"2026-11-29","has_due_time":"0","deleted":""}}}}}}"""))
   val task=com.petecodex.voicetask.outbox.Task.capture("uuid","Task","account","inbox").copy(remoteList="inbox",seriesId="series",taskId="remote-task")
   val remote=RtmClient(credentials(),server.url("/").toString()).read(task)
   assertEquals("remote-task",remote.task)
   assertTrue(server.takeRequest().body.readUtf8().contains("last_sync="))
  }
 }
 @Test fun missingIdInRecentChangesFallsBackToFullList() {
  MockWebServer().use { server ->
   server.enqueue(MockResponse().setBody("""{"rsp":{"stat":"ok","tasks":{"list":[]}}}"""))
   server.enqueue(MockResponse().setBody("""{"rsp":{"stat":"ok","tasks":{"list":{"id":"inbox","taskseries":{"id":"series","name":"Task","task":{"id":"remote-task","priority":"1","due":"2026-11-29","has_due_time":"0","deleted":""}}}}}}"""))
   val task=com.petecodex.voicetask.outbox.Task.capture("uuid","Task","account","inbox").copy(remoteList="inbox",seriesId="series",taskId="remote-task")
   assertEquals("remote-task",RtmClient(credentials(),server.url("/").toString()).read(task).task)
   assertTrue(server.takeRequest().body.readUtf8().contains("last_sync="))
   assertFalse(server.takeRequest().body.readUtf8().contains("last_sync="))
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
}
