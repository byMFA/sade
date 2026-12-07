package dev.sade.app.wear.install

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class WatchInstallerAddressTest {
    @Test fun acceptsPrivateWatchAddresses() {
        listOf("10.0.0.5", "192.168.1.20", "172.16.0.2", "172.31.255.254", "169.254.12.3").forEach {
            assertEquals(it, WatchInstaller.validatedAddress(it))
        }
    }

    @Test fun trimsAndNormalizesPastedOctets() {
        assertEquals("192.168.1.20", WatchInstaller.validatedAddress(" 192.168.001.020 "))
    }

    @Test fun rejectsPublicServers() {
        listOf("8.8.8.8", "172.32.0.1", "192.169.1.2", "1.1.1.1").forEach(::rejected)
    }

    @Test fun rejectsLoopbackAndUnspecifiedAddresses() {
        listOf("127.0.0.1", "0.0.0.0", "255.255.255.255", "localhost", "::1").forEach(::rejected)
    }

    @Test fun rejectsURLAndShellSyntax() {
        listOf("http://192.168.1.2", "192.168.1.2;id", "192.168.1.2/24", "192.168.1.2:5555").forEach(::rejected)
    }

    @Test fun rejectsMalformedAndOverflowingAddresses() {
        listOf("", "192.168.1", "192.168.1.2.3", "192..1.2", "192.168.1.999", "99999999999999999.0.0.1", "192.168.-1.2").forEach(::rejected)
    }

    private fun rejected(input: String) {
        assertThrows(WatchInstaller.InstallProblem::class.java) { WatchInstaller.validatedAddress(input) }
    }
}
