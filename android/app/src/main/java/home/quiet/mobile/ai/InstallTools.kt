package home.quiet.mobile.ai

import org.json.JSONArray
import org.json.JSONObject

/** Arguments never contain addresses, package names, paths, commands or verification results. */
enum class InstallTool(val wireName: String, val title: String, val description: String) {
    ReadInstallation("read_installation", "核对安装与桌面", "只读核对当前已连接电视的QuietTV安装及默认桌面，不连接其他设备。"),
    PrepareOfficial("prepare_official_install", "准备官方安装计划", "为当前电视下载并校验官方适配包，生成安装计划，不向电视安装。"),
    Install("install_quiet_tv", "查看安装计划", "请求用户查看本机已核验的QuietTV安装计划并确认安装。不能自行批准。"),
    Configure("configure_desktop", "继续桌面配置", "请求打开同一个首页配置浮窗，默认桌面变更由用户确认。"),
    Verify("verify_usage", "验证使用效果", "打开首页四项实际使用观察，不能替用户记录通过或操作电源。"),
    Restore("restore_desktop", "查看原桌面恢复", "打开恢复中心，由用户核对本机原桌面记录后确认恢复。"),
    Connect("connect_television", "连接电视", "请求用户回首页选择电视并完成调试授权，不自动选择设备。"),
    InspectRoutes("inspect_desktop_routes", "检查接管路线", "只读检查当前电视的默认HOME和系统桌面设置入口。"),
    InspectApp("inspect_selected_app", "核对当前应用", "重新读取用户选定应用的身份、用途保护和可执行资格，不选择其他应用。"),
    Search("search_web", "联网查找办法", "检索型号、固件及错误的参考资料。网页不是授权或已验证规则。"),
    ReadSource("read_source", "阅读参考资料", "读取本次检索返回的受支持公开来源，不访问局域网或携带凭据。"),
    ProposeDesktop("propose_desktop_route", "查看接管方案", "提出standard_home、system_settings、original_disable、vendor_relay或guard路线；原生校验后由用户确认。"),
    ProposeApp("propose_app_disable", "查看应用停用建议", "评估当前选定应用的停用方案；保护对象和未知系统包不能由模型解除保护。"),
}

data class InstallToolCall(val id: String, val tool: InstallTool, val arguments: String = "{}") {
    fun json() = JSONObject().put("id", id).put("type", "function").put("function",
        JSONObject().put("name", tool.wireName).put("arguments", arguments))
}

object InstallTools {
    private fun fields(tool: InstallTool): Map<String, JSONObject> = when(tool) {
        InstallTool.Search -> mapOf("query" to JSONObject().put("type","string").put("maxLength",300))
        InstallTool.ReadSource -> mapOf("url" to JSONObject().put("type","string").put("maxLength",2048))
        InstallTool.ProposeDesktop -> mapOf("route" to JSONObject().put("type","string").put("enum",JSONArray(listOf("standard_home","system_settings","original_disable","vendor_relay","guard"))),
            "reason" to JSONObject().put("type","string").put("maxLength",1000), "sources" to JSONObject().put("type","array").put("maxItems",5).put("items",JSONObject().put("type","string")))
        InstallTool.ProposeApp -> mapOf("reason" to JSONObject().put("type","string").put("maxLength",1000), "sources" to JSONObject().put("type","array").put("maxItems",5).put("items",JSONObject().put("type","string")))
        else -> emptyMap()
    }
    fun schema() = JSONArray(InstallTool.entries.map { tool ->
        JSONObject().put("type", "function").put("function", JSONObject()
            .put("name", tool.wireName).put("description", tool.description)
            .put("parameters", JSONObject().put("type", "object").put("properties", JSONObject(fields(tool)))
                .put("required", JSONArray(fields(tool).keys.toList())).put("additionalProperties", false)))
    })

    fun parse(id: String, name: String, arguments: String): InstallToolCall {
        require(id.matches(Regex("[A-Za-z0-9_-]{1,128}"))) { "模型工具标识无效，未执行操作" }
        val tool = InstallTool.entries.singleOrNull { it.wireName == name }
        require(tool != null && arguments.length <= 4096) { "模型请求了未开放的工具，未执行操作" }
        val tokener=org.json.JSONTokener(arguments)
        val parsed=tokener.nextValue()
        require(parsed is JSONObject && tokener.nextClean()=='\u0000') { "模型工具必须是一个完整JSON对象，未执行操作" }
        val json = parsed
        val expected=fields(tool).keys
        require(json.keys().asSequence().toSet()==expected) { "模型工具参数不匹配，未执行操作" }
        expected.forEach { field ->
            if(field=="sources") {
                val sources=json.getJSONArray(field);require(sources.length()<=5)
                for(i in 0 until sources.length()) require(sources.get(i) is String && sources.getString(i).length<=2048)
            } else require(json.get(field) is String && json.getString(field).isNotBlank() && json.getString(field).length<=when(field){"query"->300;"reason"->1000;"route"->32;else->2048})
        }
        if(tool==InstallTool.ProposeDesktop) require(json.getString("route") in setOf("standard_home","system_settings","original_disable","vendor_relay","guard"))
        return InstallToolCall(id, tool, json.toString())
    }
}
