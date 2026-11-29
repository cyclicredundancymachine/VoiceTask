package com.petecodex.voicetask

import com.petecodex.voicetask.sync.*
import com.petecodex.voicetask.outbox.*
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import java.time.*
import java.util.concurrent.atomic.AtomicInteger

class ForegroundPumpTest {
 @Test fun foregroundNudgeRunsWithoutWaitingForAnyBackgroundScheduler()=runBlocking {
  val scope=CoroutineScope(SupervisorJob()+Dispatchers.Default)
  val ran=CompletableDeferred<Unit>()
  try { ForegroundPump(scope,{true},{ran.complete(Unit)}).nudge();withTimeout(3000){ran.await()} }
  finally {scope.cancel()}
 }
 @Test fun requestAtDrainHandoffGetsAnotherPass()=runBlocking {
  val scope=CoroutineScope(SupervisorJob()+Dispatchers.Default)
  val started=CompletableDeferred<Unit>();val release=CompletableDeferred<Unit>();val second=CompletableDeferred<Unit>()
  val passes=AtomicInteger()
  val pump=ForegroundPump(scope,{true},{if(passes.incrementAndGet()==1){started.complete(Unit);release.await()}else second.complete(Unit)})
  try {
   pump.nudge();withTimeout(3000){started.await()};pump.nudge();release.complete(Unit)
   withTimeout(3000){second.await()};assertEquals(2,passes.get())
  } finally {scope.cancel()}
 }
 @Test fun repeatedPressesCoalesceWithoutConcurrentDrains()=runBlocking {
  val scope=CoroutineScope(SupervisorJob()+Dispatchers.Default)
  val started=CompletableDeferred<Unit>();val release=CompletableDeferred<Unit>();val second=CompletableDeferred<Unit>()
  val active=AtomicInteger();val max=AtomicInteger();val passes=AtomicInteger()
  val pump=ForegroundPump(scope,{true},{
   val current=active.incrementAndGet();max.updateAndGet { maxOf(it,current) }
   try { if(passes.incrementAndGet()==1){started.complete(Unit);release.await()}else second.complete(Unit) }
   finally {active.decrementAndGet()}
  })
  try {
   pump.nudge();withTimeout(3000){started.await()};repeat(20){pump.nudge()};release.complete(Unit)
   withTimeout(3000){second.await()};assertEquals(2,passes.get());assertEquals(1,max.get())
  } finally {scope.cancel()}
 }
 @Test fun offlineNudgeDoesNotAttemptButNetworkNudgeResumes()=runBlocking {
  val scope=CoroutineScope(SupervisorJob()+Dispatchers.Default)
  val checked=CompletableDeferred<Unit>();val ran=CompletableDeferred<Unit>();val online=java.util.concurrent.atomic.AtomicBoolean(false)
  val pump=ForegroundPump(scope,{checked.complete(Unit);online.get()},{ran.complete(Unit)})
  try {
   pump.nudge();withTimeout(3000){checked.await()};assertFalse(ran.isCompleted)
   online.set(true);pump.nudge();withTimeout(3000){ran.await()}
  } finally {scope.cancel()}
 }
 @Test fun failedPassDoesNotWedgeLaterRequests()=runBlocking {
  val scope=CoroutineScope(SupervisorJob()+Dispatchers.Default)
  val failed=CompletableDeferred<Unit>();val recovered=CompletableDeferred<Unit>();val passes=AtomicInteger()
  val pump=ForegroundPump(scope,{true},{if(passes.incrementAndGet()==1)error("fixture failure")else recovered.complete(Unit)},{failed.complete(Unit)})
  try {
   pump.nudge();withTimeout(3000){failed.await()};pump.nudge();withTimeout(3000){recovered.await()}
  } finally {scope.cancel()}
 }
 @Test fun repeatedForegroundNudgesDoNotCreateDuplicateRemoteTasks()=runBlocking {
  val scope=CoroutineScope(SupervisorJob()+Dispatchers.Default)
  val task=Task.capture("uuid","Task","account","inbox",ZonedDateTime.of(2026,11,29,12,0,0,0,ZoneId.of("UTC")))
  val adds=AtomicInteger();val passes=AtomicInteger();val first=CompletableDeferred<Unit>();val release=CompletableDeferred<Unit>();val done=CompletableDeferred<Unit>()
  val store=object:TaskStore { @Volatile var current=task;override fun get(id:String)=current;override fun save(task:Task){current=task} }
  val gateway=object:RtmGateway {
   override fun account()="account"
   override fun zone()=ZoneId.of("UTC")
   override fun resolveList(selected:String)="inbox"
   override fun timeline()="timeline"
   override fun add(task:Task,timeline:String):Remote {adds.incrementAndGet();return read(task)}
   override fun priority(task:Task,timeline:String){}
   override fun due(task:Task,timeline:String){}
   override fun read(task:Task)=Remote("inbox","series","remote","Task","1","2026-11-29",false)
  }
  val engine=SyncEngine(store,gateway)
  val pump=ForegroundPump(scope,{true},{
   if(passes.incrementAndGet()==1){first.complete(Unit);release.await()}
   engine.run("uuid");if(passes.get()>=2)done.complete(Unit)
  })
  try {
   pump.nudge();withTimeout(3000){first.await()};repeat(3){pump.nudge()};release.complete(Unit)
   withTimeout(3000){done.await()};assertEquals(1,adds.get());assertEquals(States.SYNCED,store.current.state)
  } finally {scope.cancel()}
 }
}
