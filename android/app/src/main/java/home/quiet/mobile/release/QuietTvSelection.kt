package home.quiet.mobile.release

import home.quiet.mobile.adb.sameHome

enum class ReleaseStatus { AVAILABLE, CURRENT, NEWER_LOCAL, UNKNOWN_PROFILE, IDENTITY_CONFLICT, NO_COMPATIBLE }
data class ReleaseSelection(val status: ReleaseStatus, val artifact: ReleaseArtifact? = null) {
    val message get() = when(status) {
        ReleaseStatus.AVAILABLE -> "已找到适配安装包"
        ReleaseStatus.CURRENT -> "当前已是此发布通道的可用版本，无需重新安装"
        ReleaseStatus.NEWER_LOCAL -> "电视版本高于此发布通道，保留现有版本"
        ReleaseStatus.UNKNOWN_PROFILE -> "现有包的兼容档位尚不能确认，请选择同形态的可信本地 APK"
        ReleaseStatus.IDENTITY_CONFLICT -> "QuietTV 发行者签名不匹配，停止覆盖升级"
        ReleaseStatus.NO_COMPATIBLE -> "没有匹配当前系统、架构和包形态的安装包，可选择可信本地 APK"
    }
}

object QuietTvIdentity {
    val packages = setOf("home.quiet.tv", "com.coocaa.quiettv")
    fun publisher(apk: ApkArtifact, catalog: SignedCatalog) = apk.packageName in packages && apk.signers.isNotEmpty() &&
        catalog.artifacts.any { it.packageName == apk.packageName && it.signers.sorted() == apk.signers.sorted() }
    fun requireTrusted(apk: ApkArtifact, catalog: SignedCatalog) {
        require(apk.packageName in packages) { "首页仅安装 QuietTV，请选择正确的 QuietTV APK" }
        require(publisher(apk,catalog)) { "此文件的发行者尚未获受信 QuietTV 清单认可，请获取可信安装包" }
        require(!apk.splitRequired && apk.defaultHomeComponents.size == 1 && apk.defaultHomeComponents.all { it.substringBefore('/') == apk.packageName }) {
            "QuietTV 的正常桌面入口不明确，请选择已适配的完整安装包"
        }
    }
    /** Explicitly known public standard shape; relay/OEM and future shapes need their own evidence. */
    fun profile(apk: ApkArtifact, catalog: SignedCatalog): Pair<String,String>? {
        if(!publisher(apk,catalog)) return null
        catalog.artifacts.filter { it.packageName==apk.packageName && it.code==apk.versionCode && it.sha256==apk.sha256 && it.signers==apk.signers }
            .map { it.compatibility to it.homeMode }.distinct().singleOrNull()?.let { return it }
        if(apk.packageName!="home.quiet.tv" || apk.defaultHomeComponents.size!=1 ||
            !sameHome(apk.defaultHomeComponents.single(),"home.quiet.tv/.HomeActivity")) return null
        return (when { apk.minimumSdk>=21 -> "standard"; apk.minimumSdk==19 -> "legacy19"; apk.minimumSdk==14 -> "legacy14"; else -> return null }) to "standard"
    }
}

fun SignedCatalog.select(api: Int, abis: List<String>, installed: ApkArtifact? = null, channel: String = "test"): ReleaseSelection {
    if(installed!=null && !QuietTvIdentity.publisher(installed,this)) return ReleaseSelection(ReleaseStatus.IDENTITY_CONFLICT)
    val profile = if(installed==null) (when { api>=21 -> "standard"; api>=19 -> "legacy19"; else -> "legacy14" }) to "standard"
        else QuietTvIdentity.profile(installed,this) ?: return ReleaseSelection(ReleaseStatus.UNKNOWN_PROFILE)
    val candidates=artifacts.filter { a -> a.channel==channel && a.packageName==(installed?.packageName ?: "home.quiet.tv") &&
        a.minSdk<=api && (a.abis.isEmpty() || a.abis.any(abis::contains)) && a.homeMode==profile.second &&
        (installed==null || a.signers==installed.signers) && (a.compatibility==profile.first ||
            a.compatibility in setOf("legacy14","legacy19") && profile.first in setOf("legacy14","legacy19")) }
    val best=candidates.maxWithOrNull(compareBy<ReleaseArtifact>({ version(it.versionName)?.get(0) ?: 0 },
        { version(it.versionName)?.get(1) ?: 0 },{ version(it.versionName)?.get(2) ?: 0 },
        { if (it.compatibility == profile.first) 1 else 0 }, { it.code }))
        ?: return ReleaseSelection(ReleaseStatus.NO_COMPATIBLE)
    if(installed==null) return ReleaseSelection(ReleaseStatus.AVAILABLE,best)
    val old=version(installed.versionName) ?: return ReleaseSelection(ReleaseStatus.UNKNOWN_PROFILE)
    val next=version(best.versionName) ?: return ReleaseSelection(ReleaseStatus.UNKNOWN_PROFILE)
    val order=(0..3).map{next[it].compareTo(old[it])}.firstOrNull{it!=0} ?: 0
    if(best.code<installed.versionCode || order<0) return ReleaseSelection(ReleaseStatus.NEWER_LOCAL)
    if(best.code==installed.versionCode) return ReleaseSelection(ReleaseStatus.CURRENT)
    return ReleaseSelection(ReleaseStatus.AVAILABLE,best)
}
/** Local selection also cannot replace a newer semantic test version with an older public build. */
fun requireQuietTvUpgrade(candidate:ApkArtifact,installed:ApkArtifact) {
    require(candidate.packageName==installed.packageName && candidate.versionCode>=installed.versionCode) { "安装包身份或构建号不符合覆盖条件" }
    if(candidate.versionName==installed.versionName)return
    val before=version(installed.versionName)
    val after=version(candidate.versionName)
    require(before!=null && after!=null) { "版本名称无法比较，停止覆盖，请先核对版本来源" }
    val order=(0..3).map{after[it].compareTo(before[it])}.firstOrNull{it!=0} ?: 0
    require(order>=0) { "安装包软件版本低于电视现有版本，停止降级" }
}
private fun version(value: String): List<Long>? {
    val parts=value.split('.')
    if(parts.size !in 3..4 || parts.any{it.toLongOrNull()==null || it.toLong()<0}) return null
    return List(4){parts.getOrNull(it)?.toLong() ?: 0}
}
