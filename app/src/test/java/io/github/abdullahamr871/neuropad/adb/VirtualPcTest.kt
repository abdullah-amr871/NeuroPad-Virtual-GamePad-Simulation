package io.github.abdullahamr871.neuropad.adb

import io.github.abdullahamr871.neuropad.adb.VirtualPc.Phase
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VirtualPcTest {
    private class FakePhone(
        override var paired: Boolean = true,
        var portOpen: Boolean = false,
        val pairing: Boolean? = true,
        val announced: Int = 37000,
        val scanned: Int = 0,
        val openError: String? = null,
        val connectError: String? = null,
    ) : VirtualPc.Host {
        var askedToPair = false
        var openedWith = 0
        var searching = false
        var slept = 0L
        var scans = 0
        override suspend fun scanForPort(): Int { scans++; return scanned }
        override fun log(text: String) = Unit
        override fun isPortOpen() = portOpen
        override fun startPairing() { askedToPair = true }
        // The user needs a few seconds to type the code.
        override fun pairingResult() = if (slept < 3000) null else pairing
        override fun pairingError() = "wrong code"
        override fun startSearch() { searching = true }
        override fun foundPort() = announced
        override fun stopSearch() { searching = false }
        override fun openPort(wirelessPort: Int): String? { openedWith = wirelessPort; return openError }
        override fun connect() = connectError
        override suspend fun sleep(ms: Long) { slept += ms }
    }

    private fun run(phone: FakePhone): List<VirtualPc.State> = runBlocking {
        val states = mutableListOf<VirtualPc.State>()
        VirtualPc(phone).run { states += it }
        assertTrue("the search must always be stopped", !phone.searching)
        states
    }

    @Test
    fun firstRunPairsThenOpensThePort() {
        val phone = FakePhone(paired = false)
        assertEquals(
            listOf(Phase.STARTING, Phase.PAIRING, Phase.SEARCHING, Phase.OPENING, Phase.CONNECTING, Phase.DONE),
            run(phone).map { it.phase },
        )
        assertEquals(37000, phone.openedWith)
    }

    @Test
    fun laterRunsNeedNoCode() {
        val phone = FakePhone()
        assertEquals(Phase.DONE, run(phone).last().phase)
        assertTrue(!phone.askedToPair)
    }

    @Test
    fun anOpenPortIsOnlyConnectedTo() {
        val phone = FakePhone(portOpen = true, paired = false)
        assertEquals(listOf(Phase.STARTING, Phase.CONNECTING, Phase.DONE), run(phone).map { it.phase })
        assertEquals(0, phone.openedWith)
    }

    @Test
    fun anAnnouncedPortNeedsNoScan() {
        val phone = FakePhone(scanned = 41000)
        run(phone)
        assertEquals(0, phone.scans)
        assertEquals(37000, phone.openedWith)
    }

    @Test
    fun withoutAnAnnouncementThePhoneIsScanned() {
        val phone = FakePhone(announced = 0, scanned = 41000)
        run(phone)
        assertEquals(41000, phone.openedWith)
    }

    @Test
    fun problemsAreReportedAndEndTheRun() {
        fun failure(phone: FakePhone) = run(phone).last().also { assertEquals(Phase.FAILED, it.phase) }.message
        assertEquals("wrong code", failure(FakePhone(paired = false, pairing = false)))
        assertTrue("No pairing code" in failure(FakePhone(paired = false, pairing = null)))
        assertTrue("Wireless debugging was not found" in failure(FakePhone(announced = 0)))
        assertEquals("blocked", failure(FakePhone(openError = "blocked")))
        assertTrue("tap Allow" in failure(FakePhone(connectError = "timeout")))
    }
}
