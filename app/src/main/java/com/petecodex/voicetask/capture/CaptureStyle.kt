package com.petecodex.voicetask.capture
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.*
import android.view.Gravity
import android.widget.*
import androidx.core.graphics.toColorInt

internal object CaptureStyle {
 fun dp(context:Context,value:Int)=(value*context.resources.displayMetrics.density).toInt()
 private fun shape(context:Context,fill:String,radius:Int,stroke:String?=null)=GradientDrawable().apply {
  setColor(fill.toColorInt());cornerRadius=dp(context,radius).toFloat()
  if(stroke!=null)setStroke(dp(context,1),stroke.toColorInt())
 }
 fun container(context:Context)=LinearLayout(context).apply {
  orientation=LinearLayout.VERTICAL
  setPadding(dp(context,16),dp(context,16),dp(context,16),dp(context,16))
  background=GradientDrawable(GradientDrawable.Orientation.TL_BR,intArrayOf("#F3FCF7".toColorInt(),"#E2F2E9".toColorInt())).apply {
   cornerRadius=dp(context,36).toFloat();setStroke(dp(context,1),"#CBE3D6".toColorInt())
  }
  elevation=dp(context,14).toFloat()
 }
 fun input(view:EditText) {
  val context=view.context
  view.textSize=20f;view.setTextColor("#183D30".toColorInt());view.setHintTextColor("#668778".toColorInt())
  view.typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL)
  view.minHeight=dp(context,72);view.gravity=Gravity.CENTER_VERTICAL
  view.setPadding(dp(context,20),dp(context,14),dp(context,20),dp(context,14))
  view.background=shape(context,"#FAFDFB",28,"#C8E1D3")
  view.setLineSpacing(dp(context,3).toFloat(),1f)
 }
 fun button(view:Button,label:String) {
  val context=view.context
  val primary=label=="Save"
  val fill=when(label){"Save"->"#167A57";"Discard"->"#F8EAE6";else->"#D6EBDD"}
  val ink=when(label){"Save"->"#FFFFFF";"Discard"->"#994B40";else->"#28523E"}
  view.isAllCaps=false;view.textSize=14f
  view.typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL)
  view.setPadding(dp(context,8),0,dp(context,8),0);view.minWidth=0;view.minimumWidth=0
  view.minHeight=dp(context,48);view.minimumHeight=dp(context,48)
  view.setTextColor(ColorStateList(arrayOf(intArrayOf(-android.R.attr.state_enabled),intArrayOf()),intArrayOf("#88A394".toColorInt(),ink.toColorInt())))
  val content=StateListDrawable().apply {
   addState(intArrayOf(-android.R.attr.state_enabled),shape(context,if(primary)"#CADFD1" else fill,24))
   addState(intArrayOf(),shape(context,fill,24))
  }
  view.background=RippleDrawable(ColorStateList.valueOf("#223E7457".toColorInt()),content,shape(context,"#FFFFFF",24))
  view.stateListAnimator=null
 }
 fun progress(view:ProgressBar) {
  val context=view.context
  val track=shape(context,"#D0E5D8",3)
  val fill=GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,intArrayOf("#167A57".toColorInt(),"#79BF91".toColorInt())).apply {
   cornerRadius=dp(context,3).toFloat()
  }
  view.progressDrawable=LayerDrawable(arrayOf(track,ClipDrawable(fill,Gravity.START,ClipDrawable.HORIZONTAL))).apply {
   setId(0,android.R.id.background);setId(1,android.R.id.progress)
  }
 }
}
