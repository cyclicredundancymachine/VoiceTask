package com.petecodex.voicetask

import android.content.Context
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.petecodex.voicetask.outbox.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OutboxRecoveryTest {
 @Suppress("DEPRECATION")
 @get:Rule val migration=MigrationTestHelper(InstrumentationRegistry.getInstrumentation(),Store::class.java.canonicalName!!,FrameworkSQLiteOpenHelperFactory())
 private val context: Context get()=ApplicationProvider.getApplicationContext()
 private fun withDb(block: (Store)->Unit) {
  val db=Room.inMemoryDatabaseBuilder(context,Store::class.java).allowMainThreadQueries().build()
  try { block(db) } finally { db.close() }
 }
 private fun fixture()=Task.capture("fixture","Keep this task","account","inbox").copy(state=States.UNCERTAIN,error="Interrupted create")
 @Test fun versionOneMigrationRetainsUncertainTaskAndFrozenDate() {
  val name="migration-"+java.util.UUID.randomUUID()+".db"
  try {
   migration.createDatabase(name,1).apply {
    execSQL("INSERT INTO outbox (id,title,capturedAt,zone,due,priority,listId,accountId,state,attempts,retryAt,error,remoteList,seriesId,taskId,priorityDone,dueDone,claimed,attentionNotified) VALUES ('old','Retained uncertain','2026-11-28T23:59','Asia/Bangkok','2026-11-28',1,'inbox','account','UNCERTAIN',2,0,'Network interrupted','','','',0,0,0,0)")
    close()
   }
   migration.runMigrationsAndValidate(name,2,true,Store.MIGRATION_1_2).close()
   val db=Room.databaseBuilder(context,Store::class.java,name).addMigrations(Store.MIGRATION_1_2).allowMainThreadQueries().build()
   try {
    val actual=db.tasks().get("old")!!
    assertEquals(States.UNCERTAIN,actual.state);assertEquals("2026-11-28",actual.due)
    assertEquals(0,actual.verificationMisses);assertEquals("Network interrupted",actual.error)
   } finally { db.close() }
  } finally { context.deleteDatabase(name) }
 }
 @Test fun uncertainLocalDeletionWorksAndCascadesRecoveryAudit() {
  withDb { db ->
   val dao=db.tasks();val task=fixture();dao.insert(task)
   dao.event(RecoveryEvent(taskId=task.id,at=1,action="FIXTURE",detail=task.error))
   assertTrue(dao.deleteReviewed(task));assertNull(dao.get(task.id));assertTrue(dao.events(task.id).isEmpty())
  }
 }
 @Test fun changedOrClaimedTaskCannotBeDeletedFromStaleDialog() {
  withDb { db ->
   val dao=db.tasks();val task=fixture();dao.insert(task)
   dao.update(task.copy(title="User changed it"));assertFalse(dao.deleteReviewed(task));assertNotNull(dao.get(task.id))
   dao.update(task.copy(claimed=true));assertFalse(dao.deleteReviewed(task));assertNotNull(dao.get(task.id))
  }
 }
 @Test fun approvedRecoveryAndAuditCommitAtomicallyOnce() {
  withDb { db ->
   val dao=db.tasks();val task=fixture();dao.insert(task)
   val replacement=task.copy(state=States.QUEUED,error="Explicitly approved")
   assertTrue(dao.recoverReviewed(task,replacement,"USER_APPROVED_RESEND"))
   assertFalse(dao.recoverReviewed(task,replacement,"USER_APPROVED_RESEND"))
   assertEquals(1,dao.events(task.id).size);assertEquals(task.error,dao.events(task.id).single().detail)
   assertEquals(task.due,dao.get(task.id)!!.due)
  }
 }
 @Test fun staleAttentionPassCannotUndoRecoveryOrResurrectDeletedTask() {
  withDb { db ->
   val dao=db.tasks();val old=fixture();dao.insert(old)
   val linked=old.copy(state=States.CREATED,remoteList="inbox",seriesId="series",taskId="remote")
   assertTrue(dao.recoverReviewed(old,linked,"USER_LINKED_EXISTING"))
   assertEquals(0,dao.markAttention(old.id));assertEquals(States.CREATED,dao.get(old.id)!!.state)
   assertTrue(dao.deleteReviewed(linked));assertEquals(0,dao.markAttention(old.id));assertNull(dao.get(old.id))
  }
 }

}
