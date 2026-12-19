package com.nijoush.app

import com.nijoush.app.domain.agent.PromptDiet
import org.junit.Assert.assertEquals
import org.junit.Test

class PromptDietTest {
    @Test
    fun prettyJsonCollapsesOutsideStrings() {
        val raw = "{\n  \"a\": 1,\n  \"b\": \"x y\"\n}"
        assertEquals("{\"a\":1,\"b\":\"x y\"}", PromptDiet.minify(raw))
    }

    @Test
    fun proseClinicalSnapshotStaysReadable() {
        val raw = "PATIENT (Zero-PHI): 68y M | eGFR:48"
        assertEquals(raw, PromptDiet.minify(raw))
    }
}
