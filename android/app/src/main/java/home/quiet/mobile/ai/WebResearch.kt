package home.quiet.mobile.ai

import android.text.Html
import home.quiet.mobile.data.SecretStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.Closeable
import java.net.InetAddress
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import javax.net.ssl.HttpsURLConnection

object PublicWebPolicy {
    private val sourceHosts=setOf("developer.android.com","developer.android.google.cn","source.android.com","source.android.google.cn",
        "android.googlesource.com","cs.android.com","github.com","raw.githubusercontent.com","support.google.com",
        "www.sony.com","www.sony.com.cn","www.mi.com","www.skyworth.com","www.coocaa.com")
    fun validate(url:String,sourcePage:Boolean=false):URI {
        require(url.length<=2048 && url.none{it.code<33 || it.code==127})
        val uri=URI(url);val host=uri.host?.lowercase() ?: error("无效来源地址")
        require(uri.scheme=="https" && uri.userInfo==null && uri.fragment==null && uri.port in setOf(-1,443) &&
            host.contains('.') && host.none{it==':' || it=='['} && !host.matches(Regex("[0-9.]+")) &&
            !host.endsWith(".local") && !host.endsWith(".localhost") && !host.endsWith(".internal")) { "来源必须是公开HTTPS网页" }
        if(sourcePage) require(host in sourceHosts) { "此来源当前仅提供搜索摘要，尚未开放正文读取" }
        return uri
    }
    fun publicAddress(address:InetAddress)=!address.isAnyLocalAddress && !address.isLoopbackAddress && !address.isLinkLocalAddress &&
        !address.isSiteLocalAddress && !address.isMulticastAddress && address.address.let { bytes ->
            if(bytes.size==16) (bytes[0].toInt() and 0xfe)!=0xfc else
                !((bytes[0].toInt() and 255)==100 && (bytes[1].toInt() and 255) in 64..127)
        }
}

/** Search credentials only go to Brave. Source pages receive no API credentials, cookies or redirects. */
class WebResearch internal constructor(private val credential:()->ByteArray?,private val open:(URL)->HttpsURLConnection,
    private val resolve:(String)->Array<InetAddress>):Closeable {
    constructor(vault:SecretStore):this({vault.read(CREDENTIAL)},{it.openConnection() as HttpsURLConnection},InetAddress::getAllByName)
    @Volatile private var closed=false
    @Volatile private var connection:HttpsURLConnection?=null
    fun search(query:String,active:()->Unit):JSONObject {
        require(query.isNotBlank() && query.length<=300)
        val secret=credential() ?: return JSONObject().put("status","SEARCH_NOT_CONFIGURED").put("message","未配置联网检索凭据，可继续本地诊断")
        val key=try{secret.toString(Charsets.UTF_8)}finally{secret.fill(0)}
        require(key.length in 8..4096 && key.all{it.code in 33..126})
        val url="https://api.search.brave.com/res/v1/web/search?count=5&extra_snippets=true&q="+URLEncoder.encode(query,"UTF-8")
        val raw=get(url,key,active)
        val web=JSONObject(raw).optJSONObject("web")?.optJSONArray("results") ?: JSONArray()
        val results=JSONArray()
        for(i in 0 until minOf(5,web.length())) {
            val item=web.getJSONObject(i);val link=item.optString("url").substringBefore('#')
            if(runCatching{PublicWebPolicy.validate(link)}.isSuccess) results.put(JSONObject().put("url",link)
                .put("title",plain(item.optString("title")).take(240)).put("snippet",plain(item.optString("description")).take(1800))
                .put("published",item.optString("page_age").take(80)).put("fetched",item.optString("page_fetched").take(80)))
        }
        return JSONObject().put("status","REFERENCE_ONLY").put("retrievedAt",System.currentTimeMillis()).put("results",results)
    }
    fun source(url:String,allowed:List<String>,active:()->Unit):JSONObject {
        require(url in allowed) { "只能读取本次搜索返回的来源" }
        PublicWebPolicy.validate(url,true)
        return JSONObject().put("status","REFERENCE_ONLY").put("url",url).put("retrievedAt",System.currentTimeMillis())
            .put("text",plain(get(url,null,active)).take(10000))
    }
    private fun get(url:String,key:String?,active:()->Unit):String {
        check(!closed);active()
        val uri=URI(url)
        require(resolve(uri.host).let{it.isNotEmpty() && it.all(PublicWebPolicy::publicAddress)}) { "不能读取非公开网络地址" }
        val c=open(URL(url));connection=c
        try {
            c.instanceFollowRedirects=false;c.useCaches=false;c.connectTimeout=10000;c.readTimeout=15000
            c.setRequestProperty("Accept",if(key!=null)"application/json" else "text/html, text/plain")
            c.setRequestProperty("Accept-Encoding","identity")
            if(key!=null)c.setRequestProperty("X-Subscription-Token",key)
            active();require(c.responseCode==200){"联网资料未获取  HTTP ${c.responseCode}"}
            require(c.getHeaderField("Content-Encoding").let{it==null || it=="identity"})
            require(c.contentType.orEmpty().substringBefore(';').lowercase() in if(key!=null)setOf("application/json") else setOf("text/html","text/plain")) { "来源没有返回支持的文本格式" }
            return c.inputStream.use { input ->
                val out=java.io.ByteArrayOutputStream();val buffer=ByteArray(4096);val deadline=System.nanoTime()+30_000_000_000L
                while(true){active();check(!closed && System.nanoTime()<deadline);val n=input.read(buffer);if(n<0)break;require(out.size()+n<=262144){"来源正文超出读取限制"};out.write(buffer,0,n)}
                out.toString("UTF-8").let{if(key==null)it else it.replace(key,"[访问凭据已隐藏]")}
            }
        } finally {c.disconnect();if(connection===c)connection=null}
    }
    override fun close(){closed=true;connection?.disconnect();connection=null}
    companion object {
        const val CREDENTIAL="ai-search:brave"
        fun plain(html:String)=Html.fromHtml(html.replace(Regex("(?is)<(script|style)[^>]*>.*?</\\1>")," "),Html.FROM_HTML_MODE_LEGACY).toString()
            .filter{it.code>=32 || it=='\n' || it=='\t'}
    }
}
