package io.github.abdullahamr871.neuropad.adb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PairingEntryTest {
    @Test
    fun theCodeAloneIsEnough() {
        assertEquals(PairingEntry("530358"), PairingEntry.parse(" 530358 "))
        assertEquals(PairingEntry("030358"), PairingEntry.parse("030 358"))
        assertEquals(PairingEntry("530358"), PairingEntry.parse("٥٣٠٣٥٨"))
    }

    @Test
    fun aPortCanBeGivenToo() {
        assertEquals(PairingEntry("530358", 43257), PairingEntry.parse("43257 530358"))
        assertEquals(PairingEntry("530358", 43257), PairingEntry.parse("192.168.8.141:43257 530358"))
    }

    @Test
    fun anythingElseIsRefused() {
        for (text in listOf("", "53035", "5303581", "abcdef", "99999 53035", "80 530358", " ")) assertNull(text, PairingEntry.parse(text))
    }
}
