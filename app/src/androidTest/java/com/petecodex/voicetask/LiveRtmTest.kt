package com.petecodex.voicetask
import android.content.Context
import android.os.*
import android.speech.*
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.petecodex.voicetask.api.*
import com.petecodex.voicetask.outbox.*
import com.petecodex.voicetask.sync.*
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.runner.RunWith
import java.time.*
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/** Explicit opt-in: never creates remote tasks during normal connectedDebugAndroidTest. */
@RunWith(AndroidJUnit4::class)
class LiveRtmTest {
 private fun report(message:Any) { InstrumentationRegistry.getInstrumentation().sendStatus(0,Bundle().apply { putString("stream",message.toString()+"\n") }) }
 @Test fun verifyOneLiteralTaskAgainstAuthorizedRtmAccount() {
  assumeTrue(InstrumentationRegistry.getArguments().getString("liveRtm") == "true")
  val context=ApplicationProvider.getApplicationContext<Context>()
  val dao=Store.get(context).tasks()
  runBlocking {
   Scheduling.mutex.withLock {
    val credentials=Vault(context).read()
    assumeTrue(credentials.optString("token").isNotBlank())
    val api=RtmClient(credentials)
    assertEquals(credentials.getString("account"),api.account())
    val list=api.resolveList(credentials.optString("list"))
    val id=InstrumentationRegistry.getArguments().getString("taskUuid") ?: UUID.randomUUID().toString()
    val existing=dao.get(id)
    val task=existing ?: Task.capture(id,"Voice Task verification " + id.take(8) + " tomorrow !2 #tag",
     credentials.getString("account"),list)
    if(existing==null) dao.accept(task)
    val engine=SyncEngine(object:TaskStore {
     override fun get(id:String)=dao.get(id)
     override fun save(task:Task){dao.update(task)}
    },api)
    if(task.state != States.SYNCED && dao.claim(id,System.currentTimeMillis())==1) engine.run(id)
    val actual=dao.get(id)!!
    report("LIVE_LOCAL " + JSONObject().put("uuid",actual.id).put("state",actual.state).put("error",actual.error)
     .put("originalDue",actual.due).put("attempts",actual.attempts).put("priorityDone",actual.priorityDone).put("dueDone",actual.dueDone))
    assertEquals("Retained state: " + actual.state + " / " + actual.error,States.SYNCED,actual.state)
    val remote=api.read(actual)
    val zone=api.zone()
    val storedDate=if(remote.due.length==10) LocalDate.parse(remote.due) else Instant.parse(remote.due).atZone(zone).toLocalDate()
    assertEquals(actual.title,remote.title)
    assertEquals(actual.listId,remote.list)
    assertEquals("1",remote.priority)
    assertFalse(remote.hasTime)
    assertEquals(actual.due,storedDate.toString())
    report("LIVE_VERIFIED " + JSONObject().put("uuid",id).put("title",remote.title).put("list",remote.list)
     .put("series",remote.series).put("task",remote.task).put("priority",remote.priority).put("rawDue",remote.due)
     .put("hasDueTime",remote.hasTime).put("frozenDue",actual.due).put("phoneZone",actual.zone)
     .put("rtmZone",zone.id).put("externalIdEchoed",remote.externalId==id))
   }
  }
 }
 private fun rebootId(index:Int)=UUID.nameUUIDFromBytes(("VoiceTaskRebootFixture20261129-"+index).toByteArray(Charsets.UTF_8)).toString()
 @Test fun prepareRebootFixturesWithoutEnqueue() {
  assumeTrue(InstrumentationRegistry.getArguments().getString("rebootPrepare")=="true")
  val context=ApplicationProvider.getApplicationContext<Context>()
  val cm=context.getSystemService(android.net.ConnectivityManager::class.java)!!
  assertNull("Prepare only while disconnected.",cm.activeNetwork)
  val credentials=Vault(context).read()
  assertTrue(credentials.optString("account").isNotBlank())
  val dao=Store.get(context).tasks()
  for(index in 1..3) {
   val id=rebootId(index)
   if(dao.get(id)==null)dao.accept(Task.capture(id,"Voice Task reboot test "+index,credentials.getString("account"),credentials.optString("list")))
   val task=dao.get(id)!!
   report("REBOOT_QUEUED " + JSONObject().put("uuid",task.id).put("title",task.title).put("due",task.due).put("zone",task.zone)
    .put("state",task.state).put("attempts",task.attempts))
   assertEquals(States.QUEUED,task.state);assertEquals(0,task.attempts)
  }
  // Intentionally no enqueue: startup/reboot recovery must reconcile these durable records.
 }
 @Test fun verifyRebootFixtureRecovery() {
  assumeTrue(InstrumentationRegistry.getArguments().getString("rebootVerify")=="true")
  val context=ApplicationProvider.getApplicationContext<Context>()
  val dao=Store.get(context).tasks()
  val credentials=Vault(context).read()
  val api=RtmClient(credentials)
  if(InstrumentationRegistry.getArguments().getString("resumeSafe")=="true") runBlocking {
   Scheduling.mutex.withLock {
    val engine=SyncEngine(object:TaskStore {
     override fun get(id:String)=dao.get(id)
     override fun save(task:Task){dao.update(task)}
    },api)
    for(index in 1..3) {
     val t=dao.get(rebootId(index)) ?: continue
     if(t.state==States.CREATED) {
      dao.retrySafe(t.id,credentials.getString("account"),credentials.optString("list"))
      if(dao.claim(t.id,System.currentTimeMillis())==1)engine.run(t.id)
     }
    }
   }
  }
  val verifyRemote=InstrumentationRegistry.getArguments().getString("verifyRemote")=="true"
  val zone=if(verifyRemote)api.zone() else null
  if(verifyRemote)assertEquals(credentials.getString("account"),api.account())
  for(index in 1..3) {
   val task=dao.get(rebootId(index))
   assertNotNull("Reboot fixture must survive.",task)
   task!!
   report("REBOOT_RECOVERED " + JSONObject().put("uuid",task.id).put("title",task.title).put("due",task.due).put("state",task.state)
    .put("attempts",task.attempts).put("retryAt",task.retryAt).put("error",task.error))
   if(verifyRemote) {
    assertEquals(States.SYNCED,task.state)
    var remote:Remote?=null
    var last:ApiFailure?=null
    for(attempt in 1..3) {
     try { remote=api.read(task);break } catch(e:ApiFailure) {last=e;if(!e.transient)throw e}
    }
    if(remote==null)throw last ?: AssertionError("Missing response")
    assertEquals(task.title,remote.title);assertEquals(task.listId,remote.list);assertEquals("1",remote.priority)
    assertFalse(remote.hasTime);assertEquals(task.due,SyncEngine.remoteDate(remote.due,zone!!))
    report("REBOOT_REMOTE_VERIFIED " + JSONObject().put("uuid",task.id).put("series",remote.series).put("task",remote.task)
     .put("due",task.due).put("priority",remote.priority).put("dateOnly",!remote.hasTime))
   }
  }
 }
 @Test fun inspectOfflineCaptureReceipt() {
  assumeTrue(InstrumentationRegistry.getArguments().getString("captureProbe")=="true")
  val context=ApplicationProvider.getApplicationContext<Context>()
  val dao=Store.get(context).tasks()
  val phrase=InstrumentationRegistry.getArguments().getString("titleFilter") ?: "offline test"
  val records=runBlocking { dao.observe().first() }.filter { it.title.contains(phrase,ignoreCase=true) }
  report("OFFLINE_CAPTURE_COUNT " + records.size)
  assertTrue("No saved offline-test capture was found.",records.isNotEmpty())
  for(task in records) {
   report("OFFLINE_CAPTURE_LOCAL " + JSONObject().put("uuid",task.id).put("title",task.title).put("state",task.state)
    .put("due",task.due).put("zone",task.zone).put("attempts",task.attempts).put("error",task.error)
    .put("priorityDone",task.priorityDone).put("dueDone",task.dueDone))
   if(InstrumentationRegistry.getArguments().getString("verifyRemote")=="true") {
    assertEquals(States.SYNCED,task.state)
    val observedTransport=rtmHttpClient().newBuilder().addInterceptor { chain ->
     val response=chain.proceed(chain.request())
     val raw=response.peekBody(8L*1024*1024).string()
     val shape=JSONObject().put("http",response.code).put("type",response.header("Content-Type"))
      .put("length",raw.length).put("prefixKind",when { raw.trimStart().startsWith("{") -> "object";raw.trimStart().startsWith("<") -> "markup";else -> "other" })
     try {
      val parsed=JSONObject(raw)
      shape.put("rootKeys",parsed.keys().asSequence().toList().joinToString(",")).put("rspObject",parsed.opt("rsp") is JSONObject)
     } catch(e:org.json.JSONException) {
      shape.put("jsonError",e.javaClass.simpleName)
     }
     report("RTM_RESPONSE_SHAPE " + shape)
     response
    }.build()
    val api=RtmClient(Vault(context).read(),client=observedTransport)
    assertEquals(task.accountId,api.account())
    val remote=api.read(task)
    assertEquals(task.title,remote.title);assertEquals(task.listId,remote.list);assertEquals("1",remote.priority)
    assertFalse(remote.hasTime);assertEquals(task.due,SyncEngine.remoteDate(remote.due,api.zone()))
    report("OFFLINE_CAPTURE_REMOTE_VERIFIED " + JSONObject().put("uuid",task.id).put("series",remote.series).put("task",remote.task)
     .put("priority",remote.priority).put("rawDue",remote.due).put("dateOnly",!remote.hasTime).put("originalDue",task.due))
   }
  }
 }
 @Test fun inspectPublicEndpointConnectivity() {
  assumeTrue(InstrumentationRegistry.getArguments().getString("networkProbe") == "true")
  val context=ApplicationProvider.getApplicationContext<Context>()
  val cm=context.getSystemService(android.net.ConnectivityManager::class.java)!!
  val caps=cm.getNetworkCapabilities(cm.activeNetwork)
  report("NETWORK_STATE " + JSONObject().put("validated",caps?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED))
   .put("vpn",caps?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN)).put("metered",cm.isActiveNetworkMetered)
   .put("backgroundRestriction",cm.restrictBackgroundStatus))
  InstrumentationRegistry.getInstrumentation().runOnMainSync {
   context.startActivity(android.content.Intent(context,SettingsActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
  }
  for(mode in listOf("system","address-2-first","address-3-first","website")) {
   val events=mutableListOf<String>()
   val builder=okhttp3.OkHttpClient.Builder().retryOnConnectionFailure(false).connectTimeout(5,TimeUnit.SECONDS)
    .readTimeout(10,TimeUnit.SECONDS).callTimeout(12,TimeUnit.SECONDS)
    .eventListener(object:okhttp3.EventListener() {
     override fun dnsEnd(call:okhttp3.Call,domainName:String,inetAddressList:List<java.net.InetAddress>){
      events.add("dns:"+inetAddressList.joinToString(","){it.javaClass.simpleName})
     }
     override fun connectStart(call:okhttp3.Call,inetSocketAddress:java.net.InetSocketAddress,proxy:java.net.Proxy){
      events.add("connect:"+inetSocketAddress.address.javaClass.simpleName)
     }
     override fun connectFailed(call:okhttp3.Call,inetSocketAddress:java.net.InetSocketAddress,proxy:java.net.Proxy,protocol:okhttp3.Protocol?,ioe:java.io.IOException){
      events.add("failure:"+ioe.javaClass.simpleName)
     }
    })
   if(mode.startsWith("address-")) builder.dns(object:okhttp3.Dns {
    override fun lookup(hostname:String):List<java.net.InetAddress> {
     val addresses=okhttp3.Dns.SYSTEM.lookup(hostname);val shift=if(mode=="address-2-first") 1 else 2
     return addresses.drop(shift)+addresses.take(shift)
    }
   })
   try {
    builder.build().newCall(okhttp3.Request.Builder().url(if(mode=="website") "https://www.rememberthemilk.com/" else "https://api.rememberthemilk.com/services/rest/").build()).execute().use {
     report("NETWORK_PROBE " + JSONObject().put("mode",mode).put("http",it.code).put("events",events))
    }
   } catch(e:java.io.IOException) {
    report("NETWORK_PROBE " + JSONObject().put("mode",mode).put("failure",e.javaClass.simpleName).put("events",events))
   }
  }
 }
 @Test fun inspectOnDeviceEnglishRecognitionSupport() {
  assumeTrue(InstrumentationRegistry.getArguments().getString("speechProbe") == "true")
  if(Build.VERSION.SDK_INT < 33) return
  val context=ApplicationProvider.getApplicationContext<Context>()
  val available=SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
  report("ON_DEVICE_ENGINE_AVAILABLE " + available)
  assertTrue("No on-device recognizer installed.",available)
  val done=CountDownLatch(1)
  val support=AtomicReference<RecognitionSupport>()
  val error=AtomicInteger(-1)
  var recognizer:SpeechRecognizer?=null
  InstrumentationRegistry.getInstrumentation().runOnMainSync {
   recognizer=SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
   val intent=android.content.Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
    .putExtra(RecognizerIntent.EXTRA_LANGUAGE,"en-US")
   recognizer!!.checkRecognitionSupport(intent,context.mainExecutor,object:RecognitionSupportCallback {
    override fun onSupportResult(result:RecognitionSupport){support.set(result);done.countDown()}
    override fun onError(code:Int){error.set(code);done.countDown()}
   })
  }
  try {
   assertTrue("Recognition support callback timed out.",done.await(15,TimeUnit.SECONDS))
   val result=support.get()
   report("ON_DEVICE_SUPPORT " + JSONObject().put("error",error.get()).put("installed",result?.installedOnDeviceLanguages)
    .put("pending",result?.pendingOnDeviceLanguages).put("supported",result?.supportedOnDeviceLanguages))
  } finally { InstrumentationRegistry.getInstrumentation().runOnMainSync { recognizer?.destroy() } }
 }
}
