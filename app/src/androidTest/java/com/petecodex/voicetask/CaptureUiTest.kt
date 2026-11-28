package com.petecodex.voicetask
import android.Manifest
import android.content.*
import android.os.*
import android.view.*
import android.widget.*
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import com.petecodex.voicetask.api.Vault
import com.petecodex.voicetask.capture.*
import com.petecodex.voicetask.outbox.*
import com.petecodex.voicetask.recognition.*
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CaptureUiTest {
 @get:Rule val permission: GrantPermissionRule = GrantPermissionRule.grant(Manifest.permission.RECORD_AUDIO)
 private val context: Context get() = ApplicationProvider.getApplicationContext()
 private val dao get() = Store.get(context).tasks()
 private lateinit var original: (Context,Boolean,ComponentName?) -> VoiceRecognizer
 private val title = "fixture UI " + java.util.UUID.randomUUID()
 @Before fun setup() {
  val cm=context.getSystemService(android.net.ConnectivityManager::class.java)!!
  val offlineOptIn=androidx.test.platform.app.InstrumentationRegistry.getArguments().getString("offlineUiTests")=="true" &&
   cm.activeNetwork==null
  assumeTrue("Use an isolated installation or explicitly offline test session.",dao.pending().isEmpty() && dao.draft()==null &&
   (Vault(context).read().optString("token").isBlank() || offlineOptIn))
  original = RecognitionEngines.factory
  RecognitionEngines.factory = { _,_,_ -> object : VoiceRecognizer {
   private val handler=Handler(Looper.getMainLooper())
   override fun start(onFinal: (String)->Unit,onFailure: (String)->Unit) { handler.postDelayed({onFinal(title)},200) }
   override fun cancel(){handler.removeCallbacksAndMessages(null)}
   override fun close(){cancel()}
  } }
 }
 @After fun cleanup() {
  if(!::original.isInitialized) return
  RecognitionEngines.factory=original
  runBlocking(DraftWrites.dispatcher) {
   dao.pending().filter { it.title.startsWith("fixture UI ") }.forEach { dao.deleteUnlocked(it.id) }
   dao.draft()?.takeIf { it.text.startsWith("fixture UI ") }?.let { dao.clearDraft(it.id) }
  }
 }
 private fun launch(): ActivityScenario<CaptureActivity> = ActivityScenario.launch(Intent(context,CaptureActivity::class.java))
 private fun views(v: View): List<View> = listOf(v) + if(v is ViewGroup) (0 until v.childCount).flatMap { views(v.getChildAt(it)) } else emptyList()
 private fun waitFor(timeout: Long = 3000, predicate: ()->Boolean) {
  val end=SystemClock.elapsedRealtime()+timeout
  while(SystemClock.elapsedRealtime()<end) { if(predicate()) return; SystemClock.sleep(50) }
  assertTrue("Timed out awaiting expected state",predicate())
 }
 private fun preview(s: ActivityScenario<CaptureActivity>) {
  waitFor { var ready=false; s.onActivity { a -> ready=views(a.window.decorView).filterIsInstance<EditText>().any { it.text.toString()==title } }; ready }
 }
 @Test fun untouchedPreviewAutoAcceptsExactlyOnce() {
  launch().use { s ->
   preview(s); waitFor(6500) { dao.pending().any { it.title==title } }
   SystemClock.sleep(300); assertEquals(1,dao.pending().count { it.title==title })
  }
 }
 @Test fun editingCancelsTimerThenSaveAcceptsOnce() {
  launch().use { s ->
   preview(s)
   s.onActivity { a -> views(a.window.decorView).filterIsInstance<EditText>().single().apply { requestFocus(); setText(title+" edited") } }
   SystemClock.sleep(5300); assertTrue(dao.pending().isEmpty())
   s.onActivity { a -> views(a.window.decorView).filterIsInstance<Button>().single { it.text=="Save" }.performClick() }
   waitFor { dao.pending().any { it.title==title+" edited" } }; assertEquals(1,dao.pending().size)
  }
 }
 @Test fun backgroundAndRotationRetainDraftWithoutAutoSubmission() {
  launch().use { s ->
   preview(s); s.moveToState(Lifecycle.State.CREATED); s.moveToState(Lifecycle.State.RESUMED); s.recreate()
   SystemClock.sleep(5300); assertTrue(dao.pending().isEmpty()); assertEquals(title,dao.draft()?.text)
  }
 }
 @Test fun backCancelsWithoutTask() {
  launch().use { s ->
   preview(s); s.onActivity { it.onBackPressedDispatcher.onBackPressed() }
   waitFor { dao.draft()==null }; assertTrue(dao.pending().isEmpty())
  }
 }
}
