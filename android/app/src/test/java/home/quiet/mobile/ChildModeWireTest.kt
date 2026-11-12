package home.quiet.mobile

import home.quiet.mobile.personal.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID
import java.util.Base64

class ChildModeWireTest {
    private val peer=VerifiedServicePeer("a".repeat(64),0,"127.0.0.1","home.quiet.tv",10042,105,"b".repeat(64),listOf("c".repeat(64)))
    private fun offer()=JSONObject().put("kind","quiettv-service-binding").put("protocol",1).put("expiresAt",System.currentTimeMillis()+60000)
        .put("audience","child").put("packageName",peer.packageName).put("uid",peer.uid).put("versionCode",peer.versionCode).put("fingerprintSha256",peer.fingerprintHash)
        .put("signerSha256",JSONArray(peer.signers)).put("origin","https://127.0.0.1:34123").put("tvId",UUID.randomUUID().toString()).put("sessionId",UUID.randomUUID().toString())
        .put("certificateSpkiSha256","d".repeat(64)).put("oneTimeSecret",Base64.getEncoder().encodeToString(ByteArray(32){1}))
    private fun frame():JSONObject {
        val domains=JSONObject();val revisions=JSONObject()
        listOf("child","quiz","childUsage","parent").forEach{domains.put(it,JSONObject());revisions.put(it,"f".repeat(64))}
        return JSONObject().put("protocolVersion",2).put("complete",true).put("generation",UUID.randomUUID().toString()).put("lastSequence",7).put("domains",domains).put("revisions",revisions)
    }
    private fun rejects(block:()->Unit){try{block();fail("Must reject")}catch(e:IllegalArgumentException){}catch(e:SettingsRejected){}}
    @Test fun childOfferIsDistinctFromGeneralSettingsAndBoundToInstalledPeer(){
        val raw=offer().toString();ServiceOffer.parse(raw,peer,audience="child").use{assertEquals("child",it.audience)}
        rejects{ServiceOffer.parse(raw,peer,audience="personal")};rejects{ServiceOffer.parse(raw,peer.copy(androidUser=10,uid=1010042),audience="child")}
        rejects{ServiceOffer.parse(raw,peer.copy(signers=listOf("e".repeat(64))),audience="child")}
    }
    @Test fun expiredAndDifferentAddressOffersCannotConnect(){
        rejects{ServiceOffer.parse(offer().put("expiresAt",1).toString(),peer,audience="child")}
        rejects{ServiceOffer.parse(offer().put("origin","https://127.0.0.2:34123").toString(),peer,audience="child")}
    }
    @Test fun writeCapturesGenerationSequenceAndOnlyTheEditedDomainRevision(){
        val f=frame();val body=ChildModeClient.request(f.toString(),"quiz","question",JSONObject().put("prompt","题干"))
        assertEquals(7,body.length());assertEquals(8,body.getLong("sequence"));assertEquals(f.getString("generation"),body.getString("generation"))
        assertEquals(f.getJSONObject("revisions").getString("quiz"),body.getString("revision"));assertTrue(body.getString("requestId").matches(Regex("[a-f0-9-]{36}")))
        rejects{ChildModeClient.request(f.toString(),"appearance","anything",true)}
    }
    @Test fun partialStateCannotBeUsedAsWriteBaseline(){rejects{ChildModeClient.request(frame().put("complete",false).toString(),"child","childEnabled",true)}}
    @Test fun immutableReceiptMustReferToOriginalOperation(){
        val id=UUID.randomUUID().toString();val receipt=JSONObject().put("protocolVersion",2).put("operationRequestId",id).put("requestStatus","completed").put("committedState",JSONObject())
        ChildModeClient.requireReceipt(receipt,id);rejects{ChildModeClient.requireReceipt(receipt,UUID.randomUUID().toString())}
        rejects{ChildModeClient.requireReceipt(receipt.put("requestStatus","unknown"),id)}
        rejects{ChildModeClient.requireReceipt(receipt.put("requestStatus","rejected").put("message","题目已变化"),id)}
    }
}
