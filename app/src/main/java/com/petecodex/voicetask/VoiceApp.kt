package com.petecodex.voicetask
import android.app.Application
import com.petecodex.voicetask.sync.Scheduling
class VoiceApp : Application() {
 override fun onCreate() { super.onCreate(); Scheduling.initialize(this); Scheduling.recovery(this) }
}
