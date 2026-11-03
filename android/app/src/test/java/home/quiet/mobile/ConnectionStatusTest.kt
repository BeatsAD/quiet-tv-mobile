package home.quiet.mobile

import home.quiet.mobile.task.*
import org.junit.Assert.*
import org.junit.Test

class ConnectionStatusTest {
    @Test fun cancellingAnUnsentConnectionIsDifferentFromLosingAWorkingConnection() {
        assertEquals(ConnectionStatus.Disconnected, disconnectedStatus(intentional = true))
        assertEquals(ConnectionStatus.Interrupted, disconnectedStatus(intentional = false))
    }
    @Test fun aSentWriteKeepsItsUnknownResultAfterEitherKindOfDisconnect() {
        assertEquals(ConnectionStatus.Pending, disconnectedStatus(intentional = true, unconfirmedWrite = true))
        assertEquals(ConnectionStatus.Pending, disconnectedStatus(intentional = false, unconfirmedWrite = true))
    }
    @Test fun discoveryPairingAndAuthorizationCannotClaimAVerifiedConnection() {
        assertEquals(listOf(ConnectionStatus.Connected), ConnectionStatus.entries.filter { it.tone == ConnectionTone.Success })
        assertFalse(ConnectionStatus.Discovered.inProgress)
        assertTrue(ConnectionStatus.AwaitingAuthorization.inProgress)
        assertEquals(ConnectionTone.Warning, ConnectionStatus.AwaitingAuthorization.tone)
        assertEquals(ConnectionTone.Progress, ConnectionStatus.Pairing.tone)
    }
}
