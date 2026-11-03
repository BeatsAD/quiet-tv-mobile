package home.quiet.mobile.adb

import org.junit.Assert.*
import org.junit.Test

class DevicePolicyTest {
    private val pkg = "example.personal.app"
    private val personalList = """
        Current Device Policy Manager state:
          Enabled Device Admins (User 0, provisioningState: 0):
            mPasswordOwner=-1
            PersonalAppsSuspensionHelper
              Packages subject to suspension: 1 app
                0: example.personal.app
          Constants:
            DAS_DIED_SERVICE_RECONNECT_BACKOFF_SEC: 3600
    """.trimIndent()

    @Test fun ordinaryPersonalAppsAreNotDeviceAdmins() {
        assertFalse(devicePolicyProtectsPackage(personalList, pkg))
    }

    @Test fun enabledAdminRemainsProtectedWhenAlsoInPersonalList() {
        val dump = personalList.replace("    mPasswordOwner=-1", "    $pkg/.AdminReceiver:\n      uid=10023\n    mPasswordOwner=-1")
        assertTrue(devicePolicyProtectsPackage(dump, pkg))
    }

    @Test fun ownerAndRemovingAdminReferencesRemainProtected() {
        assertTrue(devicePolicyProtectsPackage("Device Owner:\n  admin=ComponentInfo{$pkg/.Owner}\n$personalList", pkg))
        assertTrue(devicePolicyProtectsPackage("$personalList\n  Removing Device Admins (User 0): [$pkg/.Admin]", pkg))
    }

    @Test fun diagnosticSectionCannotHideTheNextAdminOrUnknownPolicy() {
        val dump = personalList.replace("  Constants:", "    $pkg/.AdminReceiver:\n      uid=10023\n  Constants:")
        assertTrue(devicePolicyProtectsPackage(dump, pkg))
        assertTrue(devicePolicyProtectsPackage(personalList.replace("PersonalAppsSuspensionHelper", "UnknownFirmwarePolicy"), pkg))
        assertTrue(devicePolicyProtectsPackage(personalList.replace("    PersonalAppsSuspensionHelper", "PersonalAppsSuspensionHelper"), pkg))
    }
}
