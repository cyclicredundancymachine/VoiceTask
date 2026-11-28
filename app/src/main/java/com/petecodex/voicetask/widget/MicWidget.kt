package com.petecodex.voicetask.widget
import android.app.PendingIntent
import android.appwidget.*
import android.content.*
import androidx.core.graphics.toColorInt
import android.view.View
import android.widget.RemoteViews
import com.petecodex.voicetask.R
import com.petecodex.voicetask.capture.CaptureActivity
import com.petecodex.voicetask.outbox.*
import kotlinx.coroutines.*

class MicWidget : AppWidgetProvider() {
 override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
  val result = goAsync()
  CoroutineScope(Dispatchers.IO).launch {
   try { refresh(context,Store.get(context).tasks().pending()) } finally { result.finish() }
  }
 }
 companion object {
  internal fun captureIntent(context: Context) = Intent(context,CaptureActivity::class.java)
   .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
  fun refresh(context: Context, pending: List<Task>) {
   val views = RemoteViews(context.packageName,R.layout.mic_widget)
   val open = PendingIntent.getActivity(context,1,captureIntent(context),
    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
   views.setOnClickPendingIntent(R.id.widget_root,open)
   views.setViewVisibility(R.id.badge,if(pending.isEmpty()) View.GONE else View.VISIBLE)
   views.setTextViewText(R.id.badge,pending.size.toString())
   views.setTextColor(R.id.badge,(if(pending.any { it.state in setOf(States.BLOCKED,States.UNCERTAIN) }) "#B3261E" else "#996000").toColorInt())
   val manager = AppWidgetManager.getInstance(context)
   manager.updateAppWidget(manager.getAppWidgetIds(ComponentName(context,MicWidget::class.java)),views)
  }
 }
}
