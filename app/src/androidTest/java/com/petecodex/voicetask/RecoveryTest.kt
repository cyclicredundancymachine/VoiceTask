package com.petecodex.voicetask
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.room.Room
import android.content.Context
import com.petecodex.voicetask.outbox.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RecoveryTest {
 @Test fun commitBeforeEnqueueSurvivesDatabaseReopenAndDuplicateAcceptance() {
  val context=ApplicationProvider.getApplicationContext<Context>()
  val name="recovery-test-" + java.util.UUID.randomUUID() + ".db"
  fun open()=Room.databaseBuilder(context,Store::class.java,name).allowMainThreadQueries().build()
  val task=Task.capture("uuid","Retain me","account","list")
  var db=open()
  try {
   db.tasks().draft(Draft(task.id,task.title)); db.tasks().accept(task); db.close()
   db=open(); db.tasks().accept(task)
   assertEquals(1,db.tasks().pending().size); assertNull(db.tasks().draft())
   assertEquals(1,db.tasks().claim(task.id,System.currentTimeMillis()))
   assertEquals(0,db.tasks().claim(task.id,System.currentTimeMillis()))
   assertFalse(db.tasks().editUnsent(task.id,"racing edit"))
   assertEquals(0,db.tasks().deleteUnlocked(task.id))
   db.tasks().update(db.tasks().get(task.id)!!.copy(state=States.ADDING))
   db.close(); db=open(); db.tasks().recover()
   assertEquals(States.UNCERTAIN,db.tasks().get(task.id)!!.state)
   assertEquals(0,db.tasks().claim(task.id,System.currentTimeMillis()))
  } finally { db.close(); context.deleteDatabase(name) }
 }
 @Test fun accountBindingCannotSilentlyChange() {
  val context=ApplicationProvider.getApplicationContext<Context>()
  val db=Room.inMemoryDatabaseBuilder(context,Store::class.java).allowMainThreadQueries().build()
  try {
   val task=Task.capture("uuid","Keep account","original","list")
   db.tasks().insert(task)
   assertFalse(db.tasks().retrySafe("uuid","different","list",true))
   assertEquals("original",db.tasks().get("uuid")!!.accountId)
  } finally { db.close() }
 }
}
