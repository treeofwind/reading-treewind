package com.windtree.app

import com.windtree.app.tts.EdgeTtsEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EdgeTtsTokenTest {

    @Test
    fun secMsGecIs64UpperHexAndQuantizedTo5Minutes() {
        val t1 = EdgeTtsEngine.generateSecMsGec(1700000100L)
        val t2 = EdgeTtsEngine.generateSecMsGec(1700000250L)
        assertEquals(64, t1.length)
        assertTrue(t1.all { it in '0'..'9' || it in 'A'..'F' })
        // Both fall into the same 300-second window after adding Windows epoch offset
        assertEquals(t1, t2)
    }
}
