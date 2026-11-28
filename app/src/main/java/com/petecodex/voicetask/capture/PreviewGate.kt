package com.petecodex.voicetask.capture
/** Pure transition gate shared by UI and tests. All callers serialize on the main thread. */
class PreviewGate {
 var manual = false; private set
 var accepted = false; private set
 fun interrupt() { manual = true }
 fun accept(text: String, automatic: Boolean, active: Boolean): Boolean {
  if (accepted || text.isBlank() || !active || (automatic && manual)) return false
  accepted = true; return true
 }
}
