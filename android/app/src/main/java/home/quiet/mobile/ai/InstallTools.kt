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
}

data class InstallToolCall(val id: String, val tool: InstallTool) {
    fun json() = JSONObject().put("id", id).put("type", "function").put("function",
        JSONObject().put("name", tool.wireName).put("arguments", "{}"))
}

class InstallToolBudget {
    private val ids=mutableSetOf<String>()
    private val tools=mutableSetOf<InstallTool>()
    fun accept(call:InstallToolCall):Boolean {
        if(ids.size>=4 || call.id in ids || call.tool in tools)return false
        ids.add(call.id);tools.add(call.tool)
        return true
    }
}

object InstallTools {
    fun schema() = JSONArray(InstallTool.entries.map { tool ->
        JSONObject().put("type", "function").put("function", JSONObject()
            .put("name", tool.wireName).put("description", tool.description)
            .put("parameters", JSONObject().put("type", "object").put("properties", JSONObject())
                .put("required", JSONArray()).put("additionalProperties", false)))
    })

    fun parse(id: String, name: String, arguments: String): InstallToolCall {
        require(id.matches(Regex("[A-Za-z0-9_-]{1,128}"))) { "模型工具标识无效，未执行操作" }
        val tool = InstallTool.entries.singleOrNull { it.wireName == name }
        require(tool != null && arguments.length <= 1024 && arguments.matches(Regex("\\s*\\{\\s*\\}\\s*"))) { "模型请求了未开放的工具，未执行操作" }
        val json = JSONObject(arguments)
        require(json.length() == 0) { "模型工具不接受自定义参数，未执行操作" }
        return InstallToolCall(id, tool)
    }
}
