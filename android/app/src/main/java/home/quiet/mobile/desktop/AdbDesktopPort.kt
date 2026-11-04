package home.quiet.mobile.desktop

import home.quiet.mobile.adb.*
import home.quiet.mobile.release.InstalledApkReader

class AdbDesktopPort(private val session: AdbClient, private val device: DeviceSnapshot,
    private val archives: InstalledApkReader, private val active: () -> Unit) : DesktopPort {
    override fun assertTarget(key: String, user: Int) {
        active(); require(key == device.key && user == device.user && device.uniqueIdentity); session.assertCurrentUser(user)
    }
    override fun home() = session.defaultHome(device.user, device.api)
    override fun readPackage(pkg: String): HomePackage {
        active(); val state = session.packageState(pkg, device.user) ?: error("桌面应用不存在")
        val archive = archives.read(session, device, state, active, identityOnly = true)
        val roles = session.roleProtection(pkg, device.user)
        return HomePackage(pkg, state.versionCode, archive.signers, state.installed, state.enabled, archive.homeComponents,
            roles.first, (archive.roles + roles.second).distinct())
    }
    override fun setEnabled(pkg: String, value: Int) { assertTarget(device.key, device.user); session.setApplicationEnabled(pkg, value, device.user, device.api) }
    override fun launchQuiet(component: String) { assertTarget(device.key,device.user);session.startApplication(component,device.user,device.api) }
    override fun setHome(component: String) { assertTarget(device.key, device.user); require(session.canSetHome(device.api)); session.setHome(component, device.user) }
}
