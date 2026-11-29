package com.petecodex.voicetask.outbox

import android.content.Context
import androidx.room.*
import kotlinx.coroutines.flow.Flow
import java.time.ZonedDateTime
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.petecodex.voicetask.sync.*

object States {
 const val QUEUED = "QUEUED"
 const val ADDING = "ADDING"
 const val UNCERTAIN = "UNCERTAIN"
 const val CREATED = "CREATED"
 const val BLOCKED = "BLOCKED"
 const val SYNCED = "SYNCED"
}
@Entity(tableName = "outbox")
data class Task(
 @PrimaryKey val id: String,
 val title: String,
 val capturedAt: String,
 val zone: String,
 val due: String,
 val priority: Int = 1,
 val listId: String = "",
 val accountId: String = "",
 val state: String = States.QUEUED,
 val attempts: Int = 0,
 val retryAt: Long = 0,
 val error: String = "",
 val remoteList: String = "",
 val seriesId: String = "",
 val taskId: String = "",
 val priorityDone: Boolean = false,
 val dueDone: Boolean = false,
 val claimed: Boolean = false,
 val attentionNotified: Boolean = false,
 @ColumnInfo(defaultValue="0") val verificationMisses: Int = 0
) {
 @get:Ignore
 val mayExist: Boolean get() = state == States.ADDING || state == States.UNCERTAIN || seriesId.isNotBlank()
 companion object {
  fun capture(id: String, title: String, account: String, list: String, now: ZonedDateTime = ZonedDateTime.now()): Task {
   require(title.isNotBlank())
   return Task(id, title.trim(), now.toLocalDateTime().toString(), now.zone.id, now.toLocalDate().toString(),
    listId = list, accountId = account,
    state = if (account.isBlank()) States.BLOCKED else States.QUEUED,
    error = if (account.isBlank()) "Connect and explicitly assign this task to an account." else "")
  }
 }
}
@Entity(tableName = "drafts")
data class Draft(@PrimaryKey val id: String, val text: String)
@Entity(tableName="recovery_events", foreignKeys=[ForeignKey(entity=Task::class,parentColumns=["id"],childColumns=["taskId"],onDelete=ForeignKey.CASCADE)], indices=[Index("taskId")])
data class RecoveryEvent(@PrimaryKey(autoGenerate=true) val id: Long=0, val taskId: String, val at: Long,
 val action: String, val detail: String)
@Dao
abstract class OutboxDao {
 @Query("SELECT * FROM outbox ORDER BY capturedAt DESC") abstract fun observe(): Flow<List<Task>>
 @Query("SELECT * FROM outbox WHERE id = :id") abstract fun get(id: String): Task?
 @Query("SELECT * FROM outbox WHERE state != 'SYNCED' ORDER BY capturedAt") abstract fun pending(): List<Task>
 @Insert(onConflict = OnConflictStrategy.IGNORE) abstract fun insert(task: Task): Long
 @Update abstract fun update(task: Task)
 @Insert abstract fun event(event: RecoveryEvent)
 @Query("SELECT * FROM recovery_events WHERE taskId = :id ORDER BY id") abstract fun events(id: String): List<RecoveryEvent>
 @Transaction open fun recoverReviewed(expected: Task, replacement: Task, action: String): Boolean {
  val current=get(expected.id) ?: return false
  if(!RecoveryRules.reviewable(current) || !RecoveryRules.sameAttempt(current,expected)) return false
  require(replacement.id==current.id && replacement.title==current.title && replacement.accountId==current.accountId &&
   replacement.due==current.due && replacement.zone==current.zone && replacement.capturedAt==current.capturedAt)
  event(RecoveryEvent(taskId=current.id,at=System.currentTimeMillis(),action=action,detail=current.error))
  update(replacement); return true
 }
 @Transaction open fun deleteReviewed(expected: Task): Boolean {
  val current=get(expected.id) ?: return false
  if(!RecoveryRules.sameAttempt(current,expected)) return false
  return deleteUnlocked(current.id)==1
 }
 @Query("UPDATE outbox SET claimed = 1 WHERE id = :id AND claimed = 0 AND state IN ('QUEUED','CREATED') AND retryAt <= :now")
 abstract fun claim(id: String, now: Long): Int
 @Query("UPDATE outbox SET state = 'UNCERTAIN', error = 'Interrupted create: inspect RTM before resolving.', claimed = 0 WHERE state = 'ADDING'")
 abstract fun recoverAdds()
 @Query("UPDATE outbox SET attentionNotified = 1 WHERE id = :id AND state IN ('BLOCKED','UNCERTAIN') AND attentionNotified = 0")
 abstract fun markAttention(id: String): Int
 @Query("UPDATE outbox SET state = 'BLOCKED', claimed = 0, error = 'Encrypted credentials are unavailable. Configure and reconnect.' WHERE id = :id AND state IN ('QUEUED','CREATED')")
 abstract fun blockForCredentials(id: String): Int
 @Query("UPDATE outbox SET claimed = 0 WHERE claimed = 1") abstract fun releaseClaims()
 @Insert(onConflict = OnConflictStrategy.REPLACE) abstract fun draft(draft: Draft)
 @Query("SELECT * FROM drafts LIMIT 1") abstract fun draft(): Draft?
 @Query("DELETE FROM drafts WHERE id = :id") abstract fun clearDraft(id: String)
 @Transaction open fun accept(task: Task) { insert(task); clearDraft(task.id) }
 @Query("DELETE FROM outbox WHERE id = :id AND claimed = 0") abstract fun deleteUnlocked(id: String): Int
 @Transaction open fun editUnsent(id: String, title: String): Boolean {
  val t = get(id) ?: return false
  if (t.claimed || t.mayExist || title.isBlank()) return false
  update(t.copy(title = title.trim(), error = "", retryAt = 0))
  return true
 }
 @Transaction open fun retrySafe(id: String, account: String, list: String, assign: Boolean = false): Boolean {
  val t = get(id) ?: return false
  if (t.claimed || t.state == States.UNCERTAIN || t.state == States.ADDING || t.state == States.SYNCED) return false
  if (t.accountId != account && !(assign && t.accountId.isBlank())) return false
  update(t.copy(accountId = account, listId = if (t.listId.isBlank()) list else t.listId,
   state = if (t.seriesId.isBlank()) States.QUEUED else States.CREATED, retryAt = 0, error = "", attentionNotified = false, verificationMisses = 0,
   priorityDone = if(t.state == States.BLOCKED) false else t.priorityDone, dueDone = if(t.state == States.BLOCKED) false else t.dueDone))
  return true
 }
 @Transaction open fun rerouteUnsent(id: String, account: String, list: String): Boolean {
  val t = get(id) ?: return false
  if (t.claimed || t.mayExist || t.accountId != account || list.isBlank()) return false
  update(t.copy(listId=list,state=States.QUEUED,error="",retryAt=0,attentionNotified=false))
  return true
 }
 @Transaction open fun recover() { recoverAdds(); releaseClaims() }
}
@Database(entities = [Task::class, Draft::class, RecoveryEvent::class], version = 2, exportSchema = true)
abstract class Store : RoomDatabase() {
 abstract fun tasks(): OutboxDao
 companion object {
  val MIGRATION_1_2 = object: Migration(1,2) {
   override fun migrate(db: SupportSQLiteDatabase) {
    db.execSQL("ALTER TABLE outbox ADD COLUMN verificationMisses INTEGER NOT NULL DEFAULT 0")
    db.execSQL("CREATE TABLE IF NOT EXISTS recovery_events (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, taskId TEXT NOT NULL, at INTEGER NOT NULL, action TEXT NOT NULL, detail TEXT NOT NULL, FOREIGN KEY(taskId) REFERENCES outbox(id) ON UPDATE NO ACTION ON DELETE CASCADE)")
    db.execSQL("CREATE INDEX IF NOT EXISTS index_recovery_events_taskId ON recovery_events(taskId)")
   }
  }
  @Volatile private var instance: Store? = null
  fun get(context: Context): Store = instance ?: synchronized(this) {
   instance ?: Room.databaseBuilder(context.applicationContext, Store::class.java, "voice-task.db")
    .addMigrations(MIGRATION_1_2).build().also { instance = it }
  }
 }
}

class RoomRecoveryStore(private val dao: OutboxDao): RecoveryStore {
 override fun get(id: String)=dao.get(id)
 override fun commit(expected: Task,replacement: Task,action: String)=dao.recoverReviewed(expected,replacement,action)
}
