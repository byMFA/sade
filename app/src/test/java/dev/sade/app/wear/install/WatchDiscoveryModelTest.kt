package dev.sade.app.wear.install

import org.junit.Assert.*
import org.junit.Test

class WatchDiscoveryModelTest {
    private fun pair(host: String, port: Int = 37000) = AdbServiceEndpoint("pair", host, port, AdbServiceKind.PAIRING)
    private fun connect(host: String, port: Int = 39000) = AdbServiceEndpoint("connect", host, port, AdbServiceKind.CONNECT)

    @Test fun combinesPortsOnlyForTheSameHost() {
        val result = WatchDiscoveryModel.targets(listOf(pair("192.168.1.2"), connect("192.168.1.3")))
        assertNull(result.single { it.pairingPort != null }.connectionPort)
        assertEquals(39000, result.single { it.pairingPort == null }.connectionPort)
    }
    @Test fun joinsPairingAndConnectionWithoutRequiringTheSameServiceName() {
        val item = WatchDiscoveryModel.targets(listOf(pair("192.168.1.2"), connect("192.168.1.2"))).single()
        assertEquals(37000, item.pairingPort); assertEquals(39000, item.connectionPort)
    }
    @Test fun pairingOnlyIsDiscoverableBeforeAuthorization() {
        val item = WatchDiscoveryModel.targets(listOf(pair("10.0.0.2"))).single()
        assertNotNull(item.pairingPort); assertNull(item.connectionPort)
    }
    @Test fun refusesPublicLoopbackMalformedOrInvalidPorts() {
        assertTrue(WatchDiscoveryModel.targets(listOf(pair("8.8.8.8"), pair("127.0.0.1"), pair("192.168.1"), pair("10.0.0.2", 0), connect("10.0.0.2", 65536))).isEmpty())
    }
    @Test fun ambiguousConnectionPortsAreNotGuessed() {
        val item = WatchDiscoveryModel.targets(listOf(pair("10.0.0.2"), connect("10.0.0.2"), connect("10.0.0.2", 39001))).single()
        assertNull(item.connectionPort)
    }
    @Test fun deduplicatesAnnouncementsAndKeepsDistinctPairingChoices() {
        val result = WatchDiscoveryModel.targets(listOf(pair("10.0.0.2"), pair("10.0.0.2"), pair("10.0.0.2", 37001)))
        assertEquals(2, result.size); assertEquals(2, result.map { it.identity }.distinct().size)
    }
}
