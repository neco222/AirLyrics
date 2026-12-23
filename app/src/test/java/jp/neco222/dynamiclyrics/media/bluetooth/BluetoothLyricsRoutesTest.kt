package jp.neco222.dynamiclyrics.media.bluetooth

import android.bluetooth.BluetoothProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BluetoothLyricsRoutesTest {
    private val car = "A0:B1:C2:D3:E4:F5"
    private val headphones = "10:20:30:40:50:60"
    private val hiddenAddresses = listOf(null, "", " ", "00:00:00:00:00:00", "02:00:00:00:00:00", "FF:FF:FF:FF:FF:FF")

    private data class Device(val address: String?, val playing: Boolean = true)
    private data class Output(val address: String?, val a2dpSink: Boolean = true)

    private fun active(
        connected: List<Device>,
        allowed: Set<String> = setOf(car),
        otherStates: Map<Device, Int> = emptyMap()
    ) = BluetoothLyricsRoutePolicy.activeRoutes(allowed::contains, connected, Device::address, Device::playing) { states ->
        (connected.associateWith { BluetoothProfile.STATE_CONNECTED } + otherStates)
            .filterValues { it in states }.keys.toList()
    }

    private fun routed(
        outputs: List<Output>,
        routes: BluetoothLyricsRoutePolicy.ActiveRoutes? = active(listOf(Device(car)))
    ) = routes?.let {
        BluetoothLyricsRoutePolicy.routedAddresses(it, outputs, Output::a2dpSink, Output::address)
    }

    @Test
    fun matchesOnePlayingDeviceFromSeveralSelectionsAndNormalizesCase() {
        val routes = active(listOf(Device(car.lowercase())), setOf(headphones, car))
        assertEquals(setOf(car), routes?.playing)
        assertEquals(setOf(car), routed(listOf(Output(car.lowercase())), routes))
    }

    @Test
    fun connectionAloneOrUnselectedPlaybackCannotPublish() {
        assertNull(active(emptyList()))
        assertNull(active(listOf(Device(car, playing = false))))
        assertNull(active(listOf(Device(car)), emptySet()))
        assertNull(active(listOf(Device(headphones))))
    }

    @Test
    fun excludedOrUnknownA2dpConnectionBlocksEvenWhenIdle() {
        assertNull(active(listOf(Device(car), Device(headphones, playing = false))))
        assertNull(active(listOf(Device(car), Device(headphones))))
        assertNull(active(listOf(Device(car), Device(null))))
        assertNull(active(listOf(Device(car), Device(car))))
    }

    @Test
    fun permittedPeersRequireIdentifiableOutputsAndIndependentPlayback() {
        val both = setOf(car, headphones)
        val playingCar = active(listOf(Device(car), Device(headphones, playing = false)), both)
        assertEquals(both, playingCar?.connected)
        assertEquals(setOf(car), playingCar?.playing)
        assertEquals(setOf(car), routed(listOf(Output(car)), playingCar))
        assertNull(routed(listOf(Output(headphones)), playingCar))
        assertNull(routed(listOf(Output(car), Output(headphones)), playingCar))
        for (hidden in hiddenAddresses) assertNull(routed(listOf(Output(hidden)), playingCar))

        val playingBoth = active(listOf(Device(car), Device(headphones)), both)
        assertEquals(setOf(headphones), routed(listOf(Output(headphones)), playingBoth))
        assertEquals(both, routed(listOf(Output(car), Output(headphones)), playingBoth))
        assertNull(routed(listOf(Output(car), Output(null)), playingBoth))
        assertNull(routed(listOf(Output(null)), playingBoth))
        assertNull(routed(listOf(Output(car), Output(headphones, a2dpSink = false)), playingBoth))
        assertNull(routed(listOf(Output(car), Output(car)), playingBoth))
    }

    @Test
    fun connectingOrDisconnectingSecondReceiverBlocksEvenWhenTrackStillPointsToTheCar() {
        val connected = listOf(Device(car))
        val second = Device(headphones, playing = false)
        for (state in listOf(BluetoothProfile.STATE_CONNECTING, BluetoothProfile.STATE_DISCONNECTING)) {
            val playing = active(connected, otherStates = mapOf(second to state))
            assertNull(playing)
            assertNull(routed(listOf(Output(car)), playing))
            assertNull(routed(listOf(Output(null)), playing))
            assertNull(active(connected, setOf(car, headphones), mapOf(second to state)))
            assertNull(active(connected, otherStates = mapOf(Device(null) to state)))
        }
    }

    @Test
    fun resumesAfterSecondReceiverHasFullyDisconnected() {
        val connected = listOf(Device(car))
        val second = Device(headphones, playing = false)
        assertNull(active(connected, otherStates = mapOf(second to BluetoothProfile.STATE_DISCONNECTING)))
        assertEquals(setOf(car), active(connected, otherStates = mapOf(second to BluetoothProfile.STATE_DISCONNECTED))?.playing)
    }

    @Test
    fun hiddenOrMalformedProfileIdentityIsNeverSelectable() {
        for (address in hiddenAddresses + listOf("not a MAC", "A0:B1:C2:D3:E4", "XX:XX:XX:XX:E4:F5")) {
            assertNull(active(listOf(Device(address)), setOf(address.orEmpty())))
            assertNull(BluetoothLyricsRoutePolicy.activeRoutes(
                { true }, listOf(Device(address)), Device::address, Device::playing
            ) { emptyList() })
        }
    }

    @Test
    fun legacyOrRedactedTrackAddressRequiresIndependentlyVerifiedA2dpPlayback() {
        for (address in hiddenAddresses) {
            val outputs = listOf(Output(address))
            assertEquals(setOf(car), routed(outputs))
            assertNull(routed(outputs, routes = null))
            assertNull(routed(listOf(Output(address, a2dpSink = false))))
        }
    }

    @Test
    fun rejectsEmptyMixedOrUnconfirmedOutputs() {
        assertNull(routed(emptyList()))
        assertNull(routed(listOf(Output(car, a2dpSink = false))))
        assertNull(routed(listOf(Output(car), Output(headphones))))
        assertNull(routed(listOf(Output(car), Output(null, a2dpSink = false))))
    }

    @Test
    fun explicitTrackMismatchOrUnknownFormatNeverFallsBackToProfile() {
        assertNull(routed(listOf(Output(headphones))))
        assertNull(routed(listOf(Output("XX:XX:XX:XX:E4:F5"))))
        assertNull(routed(listOf(Output("car"))))
    }

    @Test
    fun staleTrackCannotPublishAfterProfileSwitchedOrDisconnected() {
        assertNull(routed(listOf(Output(car)), active(listOf(Device(headphones)), setOf(headphones))))
        assertNull(routed(listOf(Output(car)), routes = null))
    }
}
