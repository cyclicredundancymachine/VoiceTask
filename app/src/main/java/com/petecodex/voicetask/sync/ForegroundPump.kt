package com.petecodex.voicetask.sync

import kotlinx.coroutines.*

/** Coalesce nudges without losing one that arrives as a drain is finishing. */
class ForegroundPump(private val scope: CoroutineScope, private val canRun: ()->Boolean,
 private val drain: suspend ()->Unit, private val failed: (Throwable)->Unit = {}) {
 private var pending=false
 private var running=false
 @Synchronized fun nudge() {
  if(!scope.isActive) return
  pending=true
  if(running) return
  running=true
  scope.launch {
   while(take()) {
    try { if(canRun()) drain() }
    catch(e: CancellationException) { synchronized(this@ForegroundPump) { running=false };throw e }
    catch(e: Exception) { runCatching { failed(e) } }
   }
  }
 }

 @Synchronized private fun take(): Boolean {
  if(!pending) { running=false;return false }
  pending=false;return true
 }
}
