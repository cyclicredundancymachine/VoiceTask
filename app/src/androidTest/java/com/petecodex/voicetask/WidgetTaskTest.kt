package com.petecodex.voicetask
import android.content.Context
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.petecodex.voicetask.capture.*
import com.petecodex.voicetask.outbox.Store
import com.petecodex.voicetask.recognition.*
import com.petecodex.voicetask.widget.MicWidget
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlinx.coroutines.runBlocking

@RunWith(AndroidJUnit4::class)
class WidgetTaskTest {
 @Test fun widgetCaptureCannotBringSettingsIntoItsTask() {
  val context=ApplicationProvider.getApplicationContext<Context>()
  assumeTrue("Preserve an existing user draft.",Store.get(context).tasks().draft()==null)
  val original=RecognitionEngines.factory
  RecognitionEngines.factory={ _,_,_ -> object:VoiceRecognizer {
   private val handler=android.os.Handler(android.os.Looper.getMainLooper())
   override fun start(onFinal:(String)->Unit,onFailure:(String)->Unit) {handler.postDelayed({onFinal("Pick up the package tomorrow")},150)}
   override fun cancel() {handler.removeCallbacksAndMessages(null)}
   override fun close() {cancel()}
  } }
  try {
   ActivityScenario.launch(SettingsActivity::class.java).use { settings ->
    var settingsTask=-1
    settings.onActivity { settingsTask=it.taskId }
    ActivityScenario.launch<CaptureActivity>(MicWidget.captureIntent(context)).use { capture ->
     androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().waitForIdleSync()
     android.os.SystemClock.sleep(350)
     if(androidx.test.platform.app.InstrumentationRegistry.getArguments().getString("previewScreenshot")=="true") {
      val bounds=android.graphics.Rect()
      capture.onActivity { activity ->
       val view=activity.findViewById<android.view.ViewGroup>(android.R.id.content).getChildAt(0)
       val location=IntArray(2);view.getLocationOnScreen(location)
       bounds.set(location[0],location[1],location[0]+view.width,location[1]+view.height)
      }
      val screen=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
      requireNotNull(screen)
      val image=android.graphics.Bitmap.createBitmap(screen,bounds.left,bounds.top,bounds.width(),bounds.height())
      java.io.FileOutputStream(java.io.File(context.filesDir,"capture-pill.png")).use { image.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it) }
      image.recycle();screen.recycle()
     }
     capture.onActivity {
      assertNotEquals("Capture must not reuse Settings' task.",settingsTask,it.taskId)
      val floating=android.util.TypedValue()
      assertTrue(it.theme.resolveAttribute(android.R.attr.windowIsFloating,floating,true))
      assertNotEquals("Capture must remain a dialog.",0,floating.data)
      assertEquals(context.packageName+".capture",it.packageManager.getActivityInfo(it.componentName,0).taskAffinity)
      it.onBackPressedDispatcher.onBackPressed()
     }
    }
   }
  } finally {
   RecognitionEngines.factory=original
   runBlocking(DraftWrites.dispatcher) {
    val dao=Store.get(context).tasks()
    dao.draft()?.takeIf { it.text=="Pick up the package tomorrow" || it.text.isEmpty() }?.let {dao.clearDraft(it.id)}
   }
  }
 }
}
