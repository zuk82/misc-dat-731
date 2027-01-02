@file:OptIn(kotlinx.coroutines.InternalCoroutinesApi::class)
package com.example.asu.chat
import com.example.asu.core.SearchPublication as P
import java.util.concurrent.*
import kotlinx.coroutines.*
import kotlinx.coroutines.internal.MainDispatcherFactory
import kotlin.coroutines.CoroutineContext
private val ui=Executors.newSingleThreadExecutor()
class Factory20:MainDispatcherFactory {
 override val loadPriority=Int.MAX_VALUE
 override fun createDispatcher(allFactories:List<MainDispatcherFactory>)=object:MainCoroutineDispatcher(){
  override val immediate get()=this
  override fun dispatch(context:CoroutineContext,block:Runnable){ ui.execute(block) }
 }
}
fun main(args:Array<String>){
 val origin=Executors.newSingleThreadExecutor()
 val dispatch=origin.asCoroutineDispatcher()
 println("case\tchannel\toffers\ttakes\tsend\tA\tB\tC\tevents_us")
 try {
 for(id in args){
 val data=mutableMapOf("A" to 1,"B" to 1,"C" to 1)
 val h=SearchHandoff{true}
 val log=CopyOnWriteArrayList<String>()
 val start=System.nanoTime()
 fun mark(s:String){ log.add("$s="+(System.nanoTime()-start)/1000) }
 var offers=0
 var takes=0
 val listener=object:ChatOrchestratorListener by NoopChatListener{
 override fun onSearchReady(speech:Boolean,take:()->String?):Boolean {
 val n=++offers
 mark("offer$n")
 if(id=="lost")return false
 if((n==1 && id !in listOf("clean","after")) || id in listOf("twice","second","unknown")){
 val key=when(id){"second","relevant"->"A";else->if(n==1)"B" else "C"}
 P.transactionStarted()
 P.plannerWrite { data[key]=data.getValue(key)+1;mark("writer$key") }
 mark("release")
 P.transactionEnded(id!="failed");mark("txEnd")
 }
 val body=take()
 if(body!=null){takes++;mark("take")}
 val ack=body!=null && id!="after"
 mark("ack$ack")
 return ack
 }
 }
 val ok=runBlocking(dispatch){
 h.send{ unchanged->
 mark("return")
 if(data["A"]!=1 && id=="relevant") SearchHandoff.Outcome.STOP else {
 val wait=when{
 id=="slow" && offers==0->1665L
 id=="fast" && offers==0->20L
 id=="H1" && offers==1->1650L
 else->0L}
 val gate=CountDownLatch(1)
 if(wait>0) origin.execute{gate.await();Thread.sleep(wait);mark("dispatcher")}
 val wrapper=object:ChatOrchestratorListener by listener{
 override fun onSearchReady(speech:Boolean,take:()->String?):Boolean{
 if(wait>0) Thread.sleep(10)
 return listener.onSearchReady(speech,take).also{gate.countDown()}
 }}
 h.offer(wrapper,false,"A",unchanged).also{mark("outcome$it")}
 }
 }
 }
 mark("end")
 println(listOf(id,"A/CHAT",offers,takes,ok,data["A"],data["B"],data["C"],log.joinToString(",")).joinToString("\t"))
 }
 }finally{dispatch.close();ui.shutdownNow()}
}
