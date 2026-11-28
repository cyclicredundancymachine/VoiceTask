package com.petecodex.voicetask.recognition
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.speech.*

interface VoiceRecognizer {
 fun start(onFinal: (String) -> Unit, onFailure: (String) -> Unit)
 fun cancel()
 fun close()
}
internal object RecognitionEngines {
 @Volatile var factory: (Context, Boolean, android.content.ComponentName?) -> VoiceRecognizer =
  { context, offline, service -> AndroidRecognizer(context,offline,service) }
}
class AndroidRecognizer(private val context: Context, private val offlineOnly: Boolean, private val service: android.content.ComponentName? = null) : VoiceRecognizer {
 private var recognizer: SpeechRecognizer? = null
 override fun start(onFinal: (String) -> Unit, onFailure: (String) -> Unit) {
  close()
  if (offlineOnly && (Build.VERSION.SDK_INT < 31 || !SpeechRecognizer.isOnDeviceRecognitionAvailable(context))) {
   onFailure("No verified on-device recognizer is available. Install an English (US) offline model, then Retry, or enter text.")
   return
  }
  if (!offlineOnly && !SpeechRecognizer.isRecognitionAvailable(context)) {
   onFailure("No speech service is available. Install a recognition service or enter text."); return
  }
  try {
   recognizer = if (offlineOnly && Build.VERSION.SDK_INT >= 31) SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
    else if (service != null) SpeechRecognizer.createSpeechRecognizer(context,service)
    else SpeechRecognizer.createSpeechRecognizer(context)
   recognizer!!.setRecognitionListener(object : RecognitionListener {
    override fun onResults(results: Bundle) {
     val text = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
     if (text.isBlank()) onFailure("No final speech result. Retry or enter text.") else onFinal(text)
    }
    override fun onError(error: Int) { onFailure("Speech recognition unavailable (code " + error + "). Retry or enter text.") }
    override fun onReadyForSpeech(params: Bundle?) {}
    override fun onBeginningOfSpeech() {}
    override fun onRmsChanged(rmsdB: Float) {}
    override fun onBufferReceived(buffer: ByteArray?) {}
    override fun onEndOfSpeech() {}
    override fun onPartialResults(partialResults: Bundle?) {} // Never commit partial results
    override fun onEvent(eventType: Int, params: Bundle?) {}
   })
   recognizer!!.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
    putExtra(RecognizerIntent.EXTRA_LANGUAGE,"en-US")
    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS,false)
    putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE,offlineOnly)
    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS,1)
   })
  } catch (_: RuntimeException) { onFailure("Speech engine could not start. Retry or enter text.") }
 }
 override fun cancel() { recognizer?.cancel() }
 override fun close() { recognizer?.destroy(); recognizer = null }
}
