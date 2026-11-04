package home.quiet.mobile

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import home.quiet.mobile.ai.*
import home.quiet.mobile.data.SecretStore
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.asn1.x509.*
import org.bouncycastle.cert.jcajce.*
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import org.json.JSONObject
import org.json.JSONArray
import java.io.*
import java.math.BigInteger
import java.net.InetAddress
import java.security.*
import java.security.cert.X509Certificate
import java.util.*
import java.util.concurrent.*
import javax.net.ssl.*
import org.junit.Assert.*
import org.junit.Test

/** Self-contained TLS/SSE fixtures on this phone; no paid provider or television. */
class AiClientTest {
    private val context=ApplicationProvider.getApplicationContext<Context>()
    private class Peer(private val status:Int=200,private val maxRequests:Int=1,private val stream:(String)->String):AutoCloseable {
        val key="fixture-only-${UUID.randomUUID()}";private val pair=KeyPairGenerator.getInstance("RSA").apply{initialize(2048)}.generateKeyPair()
        private val cert=JcaX509CertificateConverter().getCertificate(JcaX509v3CertificateBuilder(X500Name("CN=127.0.0.1"),BigInteger.ONE,Date(System.currentTimeMillis()-60000),Date(System.currentTimeMillis()+3600000),X500Name("CN=127.0.0.1"),pair.public)
            .addExtension(Extension.subjectAlternativeName,false,GeneralNames(GeneralName(GeneralName.iPAddress,"127.0.0.1"))).build(JcaContentSignerBuilder("SHA256withRSA").build(pair.private)))
        private val server=SSLContext.getInstance("TLS").apply{val keys=KeyStore.getInstance(KeyStore.getDefaultType()).apply{load(null);setKeyEntry("fixture",pair.private,"test".toCharArray(),arrayOf(cert))};val km=KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply{init(keys,"test".toCharArray())};init(km.keyManagers,null,SecureRandom())}.serverSocketFactory.createServerSocket(0,1,InetAddress.getByName("127.0.0.1")) as SSLServerSocket
        val factory=SSLContext.getInstance("TLS").apply{val keys=KeyStore.getInstance(KeyStore.getDefaultType()).apply{load(null);setCertificateEntry("fixture",cert)};val tm=TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply{init(keys)};init(null,tm.trustManagers,SecureRandom())}.socketFactory
        val config=AiConfig("https://127.0.0.1:${server.localPort}/v1","fixture-model")
        private val executor=Executors.newSingleThreadExecutor();private var failure:Throwable?=null
        @Volatile var body:JSONObject?=null;@Volatile var requests=0
        init{server.soTimeout=10000;executor.submit{try{repeat(maxRequests){(server.accept() as SSLSocket).use{socket->socket.soTimeout=5000;socket.startHandshake();val input=socket.inputStream
            fun line():String{val b=ByteArrayOutputStream();while(true){val n=input.read();require(n>=0 && b.size()<8192);if(n==10)break;if(n!=13)b.write(n)};return b.toString("UTF-8")}
            assertEquals("POST /v1/chat/completions HTTP/1.1",line());val headers=mutableMapOf<String,String>();while(true){val l=line();if(l.isEmpty())break;headers[l.substringBefore(':').lowercase()]=l.substringAfter(':').trim()};assertEquals("Bearer $key",headers["authorization"])
            val bytes=ByteArray(headers.getValue("content-length").toInt());DataInputStream(input).readFully(bytes);body=JSONObject(String(bytes));requests++
            val response=stream(key).toByteArray();socket.outputStream.write("HTTP/1.1 $status Result\r\nContent-Type: text/event-stream; charset=utf-8\r\nContent-Length: ${response.size}\r\n${if(status==302) "Location: https://example.com/never-follow\r\n" else ""}Connection: close\r\n\r\n".toByteArray());socket.outputStream.write(response);socket.outputStream.flush()
        }}}catch(e:Throwable){failure=e}}}
        override fun close(){server.close();executor.shutdown();executor.awaitTermination(5,TimeUnit.SECONDS);failure?.let{throw AssertionError("Local AI counterpart",it)}}
    }
    private fun delta(text:String)= "data: "+JSONObject().put("choices",JSONArray().put(JSONObject().put("index",0).put("delta",JSONObject().put("content",text)).put("finish_reason",JSONObject.NULL))).toString()+"\n\n"
    private fun end(reason:String="stop")="data: "+JSONObject().put("choices",JSONArray().put(JSONObject().put("index",0).put("delta",JSONObject()).put("finish_reason",reason))).put("usage",JSONObject().put("prompt_tokens",8).put("completion_tokens",12)).toString()+"\n\ndata: [DONE]\n\n"
    private fun client(peer:Peer):AiClient{val vault=SecretStore(context);vault.put(peer.config.credentialName,peer.key.toByteArray());return AiClient(peer.config,vault,peer.factory)}
    @Test fun realSseDeltasUseSelectedContextAndNoDeviceToolsOrCredentialInPrompt(){
        val global=HttpsURLConnection.getDefaultSSLSocketFactory()
        Peer{delta("先核对设备。")+delta("再查看安装计划。")+end()}.use{peer->
            val updates=mutableListOf<String>();client(peer).use{c->val result=c.ask("如何安装？","当前未连接电视",{},updates::add);assertTrue(result.complete);assertEquals("先核对设备。再查看安装计划。",result.text);assertTrue(result.usage.contains("12"))}
            assertEquals(2,updates.size);val body=requireNotNull(peer.body);assertEquals(1024,body.getInt("max_tokens"));assertTrue(body.getBoolean("stream"));assertFalse(body.has("tools"));assertFalse(body.toString().contains(peer.key));assertEquals(1,peer.requests)
        };assertSame(global,HttpsURLConnection.getDefaultSSLSocketFactory())
    }
    @Test fun streamEndingWithoutDoneStaysPartialAndEchoedCredentialIsRedacted(){
        Peer{key->delta("已收到部分文字 $key")}.use{peer->client(peer).use{c->val seen=mutableListOf<String>();val result=c.ask("问题","仅本次资料",{},seen::add);assertFalse(result.complete);assertTrue(result.text.contains("部分文字"));assertFalse(result.text.contains(peer.key));assertTrue(seen.none{it.contains(peer.key)})}}
    }
    @Test fun redirectsAreRejectedAndNeverReplayTheCredentialToAnotherOrigin(){
        Peer(302){""}.use{peer->client(peer).use{c->try{c.ask("问题","无设备资料");fail("redirect")}catch(e:IllegalArgumentException){assertFalse(e.message.orEmpty().contains(peer.key))}};assertEquals(1,peer.requests)}
        assertNotEquals(AiConfig("https://example.com/v1","a").credentialName,AiConfig("https://another.example/v1","a").credentialName)
        for(url in listOf("http://example.com/v1","https://secret@example.com/v1","https://example.com/v1?key=secret"))try{AiConfig(url,"a");fail("credential URL")}catch(_:IllegalArgumentException){}
    }
    @Test fun cancellationStopsParsingAndModelToolCallsNeverExecute(){
        Peer{delta("第一段")+delta("后续")+end()}.use{peer->client(peer).use{c->var calls=0;try{c.ask("问题","无设备资料",{}){calls++;c.close()};fail("cancelled")}catch(_:Exception){};assertEquals(1,calls)}}
        Peer{"data: {\"choices\":[{\"index\":0,\"delta\":{\"tool_calls\":[{\"function\":{\"name\":\"shell\"}}]},\"finish_reason\":\"tool_calls\"}]}\n\ndata: [DONE]\n\n"}.use{peer->client(peer).use{c->try{c.ask("问题","无设备资料");fail("No text")}catch(e:IllegalArgumentException){assertTrue(e.message.orEmpty().contains("未执行"))}}}
    }
    private fun toolDelta(id:String?=null,name:String?=null,args:String="",index:Int=0):String {
        val function=JSONObject().put("arguments",args)
        if(name!=null)function.put("name",name)
        val call=JSONObject().put("index",index).put("function",function)
        if(id!=null)call.put("id",id).put("type","function")
        return "data: "+JSONObject().put("choices",JSONArray().put(JSONObject().put("index",0).put("delta",JSONObject().put("tool_calls",JSONArray().put(call))))).toString()+"\n\n"
    }
    @Test fun toolModeAssemblesFragmentsAndAdvertisesTypedTools(){
        Peer{toolDelta("call_1","read_installation","{")+toolDelta(args="}")+end("tool_calls")}.use{peer->client(peer).use{c->
            val result=c.askTurn("帮我安装","已预览资料",true)
            assertEquals(InstallTool.ReadInstallation,result.toolCall?.tool)
            assertTrue(result.complete)
        };val body=peer.body!!;assertFalse(body.getBoolean("parallel_tool_calls"));assertEquals(InstallTool.entries.size,body.getJSONArray("tools").length());assertFalse(body.toString().contains(peer.key))}
    }
    @Test fun incompleteAndMismatchedToolStreamsNeverBecomeExecutable(){
        val cases=listOf(
            toolDelta("call_1","read_installation","{}"),
            toolDelta("call_1","read_installation","{}")+end("stop"),
            toolDelta("call_1","read_installation","{}",1)+end("tool_calls"),
            toolDelta("call_1","shell","{}")+end("tool_calls"),
            toolDelta("call_1","install_quiet_tv","{\"package\":\"vendor.home\"}")+end("tool_calls"),
            toolDelta("call_1","verify_usage","{\"result\":\"PASS\"}")+end("tool_calls")
        )
        for(stream in cases)Peer{stream}.use{peer->client(peer).use{c->assertThrows(Exception::class.java){c.askTurn("问题","已预览资料",true)}}}
    }
    @Test fun typedToolsRejectCommandsTargetsAndTrailingJson(){
        for(tool in InstallTool.entries) {
            val valid=when(tool){InstallTool.Search->"{\"query\":\"Android HOME\"}";InstallTool.ReadSource->"{\"url\":\"https://developer.android.com/tools/adb\"}"
                InstallTool.ProposeDesktop->"{\"route\":\"standard_home\",\"reason\":\"调查结果\",\"sources\":[]}"
                InstallTool.ProposeApp->"{\"reason\":\"调查结果\",\"sources\":[]}";else->" {} "}
            assertEquals(tool,InstallTools.parse("call_1",tool.wireName,valid).tool)
            for(args in listOf("{\"command\":\"reboot\"}","{\"host\":\"192.0.2.1\"}","{\"route\":\"delete\"}","[]","{} trailing"))
                assertThrows(Exception::class.java){InstallTools.parse("call_1",tool.wireName,args)}
        }
        assertThrows(Exception::class.java){InstallTools.parse("call_1","disable_launcher","{}")}
    }

    @Test fun optionalAgentCanResearchAnUnknownRouteAndContinueAfterUnavailableToolsWithoutATelevision() {
        val round=java.util.concurrent.atomic.AtomicInteger()
        fun call(id:String,name:String,args:String)="data: "+JSONObject().put("choices",JSONArray().put(JSONObject().put("index",0).put("delta",JSONObject().put("tool_calls",JSONArray().put(JSONObject().put("index",0).put("id",id).put("type","function").put("function",JSONObject().put("name",name).put("arguments",args))))).put("finish_reason","tool_calls"))).toString()+"\n\ndata: [DONE]\n\n"
        Peer(maxRequests=3){when(round.incrementAndGet()) {
            1->call("search_one","search_web","{\"query\":\"Android TV HOME supported route\"}")
            2->call("guard_two","propose_desktop_route","{\"route\":\"guard\",\"reason\":\"调查守护路线\",\"sources\":[]}")
            else->delta("搜索尚未配置，守护接口尚未适配，保留原桌面与待核对状态。")+end()
        }}.use{peer->
            val app=context.applicationContext as QuietApplication
            val vault=SecretStore(context);vault.put(peer.config.credentialName,peer.key.toByteArray())
            lateinit var model:home.quiet.mobile.task.AssistantViewModel
            val instrumentation=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()
            instrumentation.runOnMainSync {model=home.quiet.mobile.task.AssistantViewModel(app){config,store->AiClient(config,store,peer.factory)}}
            fun await(predicate:()->Boolean) {val until=System.nanoTime()+15_000_000_000L;while(!predicate()){check(System.nanoTime()<until){"Agent fixture timed out: phase=${model.state.value.ai.session?.phase} message=${model.state.value.ai.message} requests=${peer.requests}"};Thread.sleep(25)}}
            try {
                await{model.state.value.ready};instrumentation.waitForIdleSync()
                @Suppress("UNCHECKED_CAST")
                val flow=home.quiet.mobile.task.AssistantViewModel::class.java.getDeclaredField("mutable").let{it.isAccessible=true;it.get(model) as kotlinx.coroutines.flow.MutableStateFlow<home.quiet.mobile.task.AssistantState>}
                val target=home.quiet.mobile.adb.DeviceSnapshot("agent-fixture-${UUID.randomUUID()}","qa","受控任务",31,"12","arm64-v8a",0,home.quiet.mobile.adb.Endpoint("127.0.0.1",5555),1,true)
                instrumentation.runOnMainSync {
                    flow.value=flow.value.copy(device=target,ai=AiState(config=peer.config,hasKey=true))
                    model.startSkill(BuiltInSkill.Desktop,flow.value)
                }
                await{model.state.value.ai.session?.phase=="FINISHED" && !model.state.value.ai.busy}
                val session=requireNotNull(model.state.value.ai.session)
                assertEquals(3,peer.requests);assertTrue(session.history.contains("SEARCH_NOT_CONFIGURED"));assertTrue(session.history.contains("UNSUPPORTED_OR_PROTECTED"))
                assertFalse(model.state.value.busy);assertNull(model.state.value.ai.handoff)
                assertTrue(app.database.assistantDao().tasks().none{it.deviceKey==target.key})
                val saved=app.database.assistantDao().item("agent-session:${target.key}")
                assertEquals(session.id,AgentSession.parse(saved.json).id)
                assertFalse(saved.json.contains(peer.key));assertFalse(peer.body.toString().contains(peer.key))
            } finally {
                instrumentation.runOnMainSync {model.stopAi();home.quiet.mobile.task.AssistantViewModel::class.java.getDeclaredMethod("onCleared").apply{isAccessible=true}.invoke(model)}
            }
        }
    }

    @Test fun nativeReadbackReturnsToTheSameAgentAndPausePreventsAutomaticContinuation() {
        for(paused in listOf(false,true)) {
            val round=java.util.concurrent.atomic.AtomicInteger()
            Peer(maxRequests=if(paused)1 else 2){if(round.incrementAndGet()==1)toolDelta("configure_one","configure_desktop","{}")+end("tool_calls") else delta("配置回执已核对，实体操作仍待验证。")+end()}.use{peer->
                val app=context.applicationContext as QuietApplication;SecretStore(context).put(peer.config.credentialName,peer.key.toByteArray())
                val instrumentation=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()
                lateinit var model:home.quiet.mobile.task.AssistantViewModel
                instrumentation.runOnMainSync{model=home.quiet.mobile.task.AssistantViewModel(app){c,v->AiClient(c,v,peer.factory)}}
                fun await(predicate:()->Boolean){val until=System.nanoTime()+15_000_000_000L;while(!predicate()){check(System.nanoTime()<until){"Native continuation fixture timeout: ${model.state.value.ai.message}"};Thread.sleep(25)}}
                try {
                    await{model.state.value.ready};instrumentation.waitForIdleSync()
                    @Suppress("UNCHECKED_CAST")
                    val flow=home.quiet.mobile.task.AssistantViewModel::class.java.getDeclaredField("mutable").let{it.isAccessible=true;it.get(model) as kotlinx.coroutines.flow.MutableStateFlow<home.quiet.mobile.task.AssistantState>}
                    val target=home.quiet.mobile.adb.DeviceSnapshot("agent-receipt-fixture-${UUID.randomUUID()}","qa","受控回执",31,"12","arm64-v8a",0,home.quiet.mobile.adb.Endpoint("127.0.0.1",5555),1,true)
                    val setup=home.quiet.mobile.task.DesktopSetup(target.key,"home.quiet.tv",272,"receipt","vendor/.Home","home.quiet.tv/.HomeActivity","vendor/.Home",false)
                    instrumentation.runOnMainSync {flow.value=flow.value.copy(device=target,installRead=true,setup=setup,ai=AiState(config=peer.config,hasKey=true));model.startSkill(BuiltInSkill.Desktop,flow.value)}
                    await{flow.value.ai.session?.phase=="WAITING_ACTION" && !flow.value.ai.busy}
                    val before=flow.value.ai.session!!
                    val id=app.database.assistantDao().insertTask(home.quiet.mobile.data.TaskEntry().apply{deviceKey=target.key;androidUser=0;kind="CONFIGURE_HOME";state="COMPLETED";sent=true;writeOperation=true;detail="受控回执，未连接电视"})
                    instrumentation.runOnMainSync {
                        flow.value=flow.value.copy(operationRevision=before.waitRevision+1,ai=flow.value.ai.copy(session=before.copy(phase="WAITING_NATIVE",nativeTaskId=id)))
                        if(paused)model.stopAi()
                    }
                    kotlinx.coroutines.runBlocking {kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main){
                        kotlin.coroutines.suspendCoroutine<Unit>{continuation->
                            val method=home.quiet.mobile.task.AssistantViewModel::class.java.declaredMethods.single{it.name=="finishAgentNative"}.apply{isAccessible=true}
                            val result=method.invoke(model,before,id,continuation)
                            if(result!==kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED)continuation.resumeWith(Result.success(Unit))
                        }
                    }}
                    if(paused){instrumentation.waitForIdleSync();assertEquals("PAUSED",flow.value.ai.session?.phase);assertEquals(1,peer.requests)}
                    else {await{flow.value.ai.session?.phase=="FINISHED" && !flow.value.ai.busy};assertEquals(2,peer.requests)}
                    assertEquals(before.id,flow.value.ai.session?.id);assertTrue(flow.value.ai.session!!.history.contains("COMPLETED"));assertNull(flow.value.ai.session?.pending)
                } finally {instrumentation.runOnMainSync{model.stopAi();home.quiet.mobile.task.AssistantViewModel::class.java.getDeclaredMethod("onCleared").apply{isAccessible=true}.invoke(model)}}
            }
        }
    }

}
