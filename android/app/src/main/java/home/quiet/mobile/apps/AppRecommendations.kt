package home.quiet.mobile.apps

import home.quiet.mobile.rules.*

enum class RecommendationKind(val title: String) { OPTIONAL("可按需停用"), KEEP("建议保留"), INVESTIGATE("待调查"), CHECK("需核对详情"), DISABLED("当前已停用") }
data class RecommendationInput(val packageName: String, val system: Boolean, val version: Long?, val enabled: Int?)
data class AppRecommendation(val packageName: String, val kind: RecommendationKind, val purpose: String, val impact: String,
    val reason: String, val source: String, val recovery: String = "执行前保存原启用状态；按记录恢复，不卸载应用或清除数据。")

/** List hints never grant write eligibility. The existing single-app executor rechecks everything. */
object AppRecommendations {
    fun evaluate(input: RecommendationInput, profile: FirmwareProfile?, retained: Set<RetainedFunction>, detail: AppDetails? = null): AppRecommendation {
        val spec = profile?.packages?.singleOrNull { it.packageName == input.packageName && input.version != null && input.version in it.minimumVersion..it.maximumVersion }
        val packages=profile?.packages.orEmpty().associateBy { it.packageName }
        val dependencies=mutableSetOf<String>()
        val queue=ArrayDeque(packages.values.filter { it.functions.any(retained::contains) }.map { it.packageName })
        while(queue.isNotEmpty()) {
            val pkg=queue.removeFirst()
            if(dependencies.add(pkg))queue.addAll(packages[pkg]?.dependencies.orEmpty())
        }
        val verified = detail?.takeIf { it.state.packageName == input.packageName && it.state.versionCode == input.version && it.state.enabled == input.enabled && it.state.system == input.system && it.state.installed }
        val signedRule = spec?.takeIf { verified?.archive?.signers?.sorted() == it.signers.sorted() }
        val keep = input.packageName in home.quiet.mobile.desktop.DesktopPlanner.criticalPackages || input.packageName in dependencies ||
            spec?.functions?.any(retained::contains) == true || verified?.let { it.archive?.homeComponents?.isNotEmpty() == true || it.eligibility.reasons.any { r -> !r.contains("预装处理规则") } } == true
        val kind = when {
            keep -> RecommendationKind.KEEP
            input.enabled in 2..4 -> RecommendationKind.DISABLED
            input.system && spec == null -> RecommendationKind.INVESTIGATE
            verified == null -> RecommendationKind.CHECK
            input.system && signedRule == null -> RecommendationKind.INVESTIGATE
            AppAction.DISABLE in verified.eligibility.allowed -> RecommendationKind.OPTIONAL
            else -> RecommendationKind.KEEP
        }
        return AppRecommendation(input.packageName, kind, spec?.purpose ?: if (input.system) "用途尚未确认" else "用户安装的应用，具体用途需确认",
            spec?.impact ?: "停用后此应用的界面与后台功能将不可用；不能据此保证提速。",
            when (kind) {
                RecommendationKind.KEEP -> if (input.packageName in dependencies || spec?.functions?.any(retained::contains) == true) "涉及你选择保留的功能或其已知依赖。" else "桌面、关键组件或操作条件尚不满足，继续保留。"
                RecommendationKind.INVESTIGATE -> "缺少此固件、版本与签名的已审核依据，不能凭名称或 AI 解释停用。"
                RecommendationKind.CHECK -> "先核对签名、系统角色和当前状态，再决定是否处理。"
                RecommendationKind.DISABLED -> "已停用不表示由本助手处理，恢复需核对原记录。"
                RecommendationKind.OPTIONAL -> "操作资格已核对；仅在你确认不再需要此应用时选择停用。"
            }, if (spec != null) "规则 ${profile.revision}  ${profile.evidence}" else "当前用户应用信息与本机保护策略")
    }
}
