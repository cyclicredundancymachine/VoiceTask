package com.petecodex.voicetask.capture
import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.*
import android.text.*
import android.view.*
import android.view.inputmethod.InputMethodManager
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import com.petecodex.voicetask.api.Vault
import com.petecodex.voicetask.outbox.*
import com.petecodex.voicetask.recognition.*
import com.petecodex.voicetask.sync.Scheduling
import com.petecodex.voicetask.widget.MicWidget
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID
import java.time.ZonedDateTime

object DraftWrites {
 val dispatcher = java.util.concurrent.Executors.newSingleThreadExecutor().asCoroutineDispatcher()
 val scope = CoroutineScope(SupervisorJob() + dispatcher)
 val mutex = Mutex()
 fun submit(block: () -> Unit) { scope.launch { mutex.withLock { block() } } }
}
class CaptureActivity : ComponentActivity() {
 private lateinit var text: EditText
 private lateinit var progress: ProgressBar
 private lateinit var save: Button
 private var id = UUID.randomUUID().toString()
 private var gate = PreviewGate()
 private var timer: CountDownTimer? = null
 private var recognizer: VoiceRecognizer? = null
 private var loading = true
 private var active = false
 private var finished = false
 private var listening = false
 private var generation = 0
 private val micPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
  if (allowed) { if(text.text.isBlank()) gate = PreviewGate(); listen() } else problem("Microphone permission denied. You can enter text or Retry.")
 }
 @android.annotation.SuppressLint("ClickableViewAccessibility") // Listener returns false; native EditText retains touch/selection and performClick.
 override fun onCreate(savedInstanceState: Bundle?) {
  super.onCreate(savedInstanceState)
  val box = CaptureStyle.container(this)
  text = EditText(this).apply {
   minLines = 1; maxLines = 6; hint = "Listening…"; isFocusableInTouchMode = true
   importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
  }
  CaptureStyle.input(text)
  box.addView(text,LinearLayout.LayoutParams(-1,-2))
  progress = ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal).apply { max = 5000 }
  CaptureStyle.progress(progress)
  box.addView(progress,LinearLayout.LayoutParams(-1,CaptureStyle.dp(this,4)).apply { topMargin=CaptureStyle.dp(this@CaptureActivity,10);bottomMargin=CaptureStyle.dp(this@CaptureActivity,12) })
  val buttons = LinearLayout(this)
  fun button(label: String, action: () -> Unit): Button = Button(this).apply {
   this.text = label; isAllCaps = false; setOnClickListener { action() }
   CaptureStyle.button(this,label)
   buttons.addView(this,LinearLayout.LayoutParams(0,CaptureStyle.dp(this@CaptureActivity,48),1f).apply { if(buttons.childCount>0)marginStart=CaptureStyle.dp(this@CaptureActivity,8) })
  }
  button("Discard") { discard() }
  button("Retry") { retry() }
  save = button("Save") { commit(false) }.apply { isEnabled = false }
  box.addView(buttons); setContentView(box)
  window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
  window.setDimAmount(0.16f)
  window.setLayout(minOf(resources.displayMetrics.widthPixels-CaptureStyle.dp(this,32),CaptureStyle.dp(this,420)),WindowManager.LayoutParams.WRAP_CONTENT)
  window.setSoftInputMode(window.attributes.softInputMode or WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
  text.clearFocus(); box.isFocusableInTouchMode = true; box.requestFocus()
  text.setOnClickListener { edit() }
  text.setOnTouchListener { view,event ->
   if (event.action == MotionEvent.ACTION_DOWN) edit()
   if (event.action == MotionEvent.ACTION_UP) view.performClick()
   false
  }
  text.onFocusChangeListener = View.OnFocusChangeListener { _, focused -> if(focused && !loading) edit() }
  text.addTextChangedListener(object : TextWatcher {
   override fun beforeTextChanged(s: CharSequence?,start: Int,count: Int,after: Int) {}
   override fun onTextChanged(s: CharSequence?,start: Int,before: Int,count: Int) {
    if(!loading) { gate.interrupt(); stopTimer(); persist(); save.isEnabled = !s.isNullOrBlank() }
   }
   override fun afterTextChanged(s: Editable?) {}
  })
  onBackPressedDispatcher.addCallback(this,object : OnBackPressedCallback(true) {
   override fun handleOnBackPressed() { discard() }
  })
  lifecycleScope.launch {
   val draft = withContext(DraftWrites.dispatcher) { DraftWrites.mutex.withLock { Store.get(this@CaptureActivity).tasks().draft() } }
   if (draft != null) {
    id = draft.id; showText(draft.text); gate.interrupt(); progress.visibility = View.GONE
   } else if (savedInstanceState != null) {
    id = savedInstanceState.getString("id") ?: id; showText(savedInstanceState.getString("text").orEmpty()); gate.interrupt()
   } else {
    loading = false
    if(!active) { gate.interrupt(); text.hint = "Retry or enter task"; return@launch }
    if(checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) listen()
    else micPermission.launch(Manifest.permission.RECORD_AUDIO)
   }
  }
 }
 private fun showText(value: String) {
  loading = true; text.setText(value); text.clearFocus(); loading = false; save.isEnabled = value.isNotBlank()
 }
 private fun persist() {
  if (loading || finished) return
  val draft = Draft(id,text.text.toString())
  DraftWrites.submit { Store.get(applicationContext).tasks().draft(draft) }
 }
 private fun stopTimer() { timer?.cancel(); timer = null; progress.visibility = View.GONE }
 private fun edit() {
  if (loading || finished) return
  gate.interrupt(); stopTimer()
  if (listening) { generation++; recognizer?.cancel(); listening = false }
  text.requestFocus()
  (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(text,InputMethodManager.SHOW_IMPLICIT)
 }
 private fun retry() {
  if (finished) return
  stopTimer(); generation++; recognizer?.close()
  val previousId = id
  DraftWrites.submit { Store.get(applicationContext).tasks().clearDraft(previousId) }
  gate = PreviewGate(); showText(""); id = UUID.randomUUID().toString()
  if(checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) listen()
  else micPermission.launch(Manifest.permission.RECORD_AUDIO)
 }
 private fun listen() {
  if (finished) return
  val prefs = getSharedPreferences("settings",MODE_PRIVATE)
  val offline = prefs.getBoolean("offline",true)
  val component = prefs.getString("service",null)?.let { android.content.ComponentName.unflattenFromString(it) }
  recognizer = RecognitionEngines.factory(this,offline,component)
  listening = true; text.hint = "Listening…"; val current = ++generation
  recognizer!!.start({ result ->
   if (current == generation && active && !finished) {
    listening = false; showText(result); persist()
    if (!gate.manual) startTimer()
   }
  },{ message -> if(current == generation && !finished) { listening = false; problem(message) } })
 }
 private fun problem(message: String) {
  gate.interrupt(); stopTimer(); text.hint = "Enter task"
  Toast.makeText(this,message,Toast.LENGTH_LONG).show()
 }
 private fun startTimer() {
  progress.visibility = View.VISIBLE; progress.progress = 5000
  timer = object : CountDownTimer(5000,50) {
   override fun onTick(left: Long) { progress.progress = left.toInt() }
   override fun onFinish() { commit(true) }
  }.start()
 }
 private fun commit(automatic: Boolean) {
  val title = text.text.toString()
  if (!gate.accept(title,automatic,active)) return
  val captured = ZonedDateTime.now()
  finished = true; stopTimer(); save.isEnabled = false; generation++; recognizer?.cancel()
  val captureId = id
  DraftWrites.scope.launch {
   try {
    val credentials = runCatching { Vault(applicationContext).read() }.getOrNull()
    val account = credentials?.optString("account").orEmpty()
    val list = credentials?.optString("list").orEmpty()
    val task = Task.capture(captureId,title,account,list,captured)
    DraftWrites.mutex.withLock { Store.get(applicationContext).tasks().accept(task) }
    runCatching { Scheduling.request(applicationContext) }
    runCatching { MicWidget.refresh(applicationContext,Store.get(applicationContext).tasks().pending()) }
    withContext(Dispatchers.Main) { Toast.makeText(applicationContext,"Saved locally",Toast.LENGTH_SHORT).show(); finish() }
   } catch (_: Exception) {
    withContext(Dispatchers.Main) {
     finished = false; gate = PreviewGate().apply { interrupt() }; save.isEnabled = true
     Toast.makeText(applicationContext,"Could not save. Keep this screen open, free storage, and try Save again.",Toast.LENGTH_LONG).show()
    }
   }
  }
 }
 private fun discard() {
  if (finished) return
  finished = true; generation++; stopTimer(); recognizer?.cancel()
  val discardId = id
  DraftWrites.submit { Store.get(applicationContext).tasks().clearDraft(discardId) }
  finish()
 }
 override fun onResume() { super.onResume(); active = true }
 override fun onPause() {
  active = false; gate.interrupt(); stopTimer(); generation++; recognizer?.cancel()
  if(listening) text.hint = "Capture interrupted. Retry or enter task"
  listening = false; persist()
  super.onPause()
 }
 override fun onSaveInstanceState(outState: Bundle) {
  gate.interrupt(); stopTimer(); persist()
  outState.putString("id",id); outState.putString("text",text.text.toString()); super.onSaveInstanceState(outState)
 }
 override fun onDestroy() { recognizer?.close(); timer?.cancel(); super.onDestroy() }
}
