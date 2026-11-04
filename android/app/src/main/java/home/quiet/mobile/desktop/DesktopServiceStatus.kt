package home.quiet.mobile.desktop

import home.quiet.mobile.adb.PackageState
import org.json.JSONObject

/** Parsed only after the existing TLS pin, binding and peer checks. Advertising a route never grants permission to execute it. */
data class DesktopServiceStatus(val revision: String, val route: DesktopRoute?, val enabled: Boolean,
    val supportedRoutes: Set<DesktopRoute>, val observedHome: String?, val effectiveHome: String?, val originalEnabled: Int?, val bootId: String?) {
    companion object {
        fun parse(j: JSONObject, deviceKey: String, user: Int): DesktopServiceStatus {
            require(j.getInt("desktopSchema")==1 && j.getString("deviceKey")==deviceKey && j.getInt("androidUser")==user)
            val routes=j.getJSONArray("supportedRoutes");require(routes.length()<=DesktopRoute.entries.size)
            val supported=(0 until routes.length()).map{i->DesktopRoute.entries.single{it.wire==routes.getString(i)}}.toSet()
            require(supported.size==routes.length())
            val route=if(j.isNull("route"))null else DesktopRoute.entries.single{it.wire==j.getString("route")}
            val enabled=j.getBoolean("enabled");require(!enabled || route in supported)
            fun component(key:String)=if(j.isNull(key))null else PackageState.component(j.getString(key))
            val original=if(j.isNull("originalEnabled"))null else j.getInt("originalEnabled").also{require(it in 0..4)}
            require(!(enabled && route==DesktopRoute.GUARD && original !in 0..1)) { "守护依赖的原桌面未保持启用" }
            val revision=j.getString("configurationRevision").also{require(it.matches(Regex("[A-Za-z0-9_-]{1,80}")))}
            val boot=if(j.isNull("bootId"))null else j.getString("bootId").also{require(it.matches(Regex("[a-f0-9-]{36}")))}
            return DesktopServiceStatus(revision,route,enabled,supported,component("observedHome"),component("effectiveHome"),original,boot)
        }
    }
}
