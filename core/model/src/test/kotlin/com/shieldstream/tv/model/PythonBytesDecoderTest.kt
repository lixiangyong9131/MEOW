package com.shieldstream.tv.model

import org.junit.Assert.assertEquals
import org.junit.Test

class PythonBytesDecoderTest {

    @Test
    fun `decodes Chinese season numerals leaked as Python bytes literals`() {
        assertEquals("绝命毒师 第一季", PythonBytesDecoder.decode("绝命毒师 第b'\\xe4\\xb8\\x80'季"))
        assertEquals("绝命毒师  第五季", PythonBytesDecoder.decode("绝命毒师  第b'\\xe4\\xba\\x94'季"))
        assertEquals("生活大爆炸 第十二季", PythonBytesDecoder.decode("生活大爆炸 第b'\\xe5\\x8d\\x81\\xe4\\xba\\x8c'季"))
        assertEquals("老友记 第二季", PythonBytesDecoder.decode("老友记 第b'\\xe4\\xba\\x8c'季"))
        assertEquals("蓝色星球 第三季", PythonBytesDecoder.decode("蓝色星球 第b'\\xe4\\xb8\\x89'季"))
    }

    @Test
    fun `decodes mixed ASCII and UTF-8 bytes inside single or double quotes`() {
        assertEquals("it's 一", PythonBytesDecoder.decode("b\"it's \\xe4\\xb8\\x80\""))
        assertEquals("Season 一 & 二", PythonBytesDecoder.decode("b'Season \\xe4\\xb8\\x80' & b'\\xe4\\xba\\x8c'"))
    }

    @Test
    fun `leaves normal text and invalid escapes untouched`() {
        assertEquals("绝命毒师 第一季", PythonBytesDecoder.decode("绝命毒师 第一季"))
        assertEquals("Bob's b'test' \\x00", PythonBytesDecoder.decode("Bob's b'test' \\x00"))
        assertEquals("第b'\\xff\\xfe'季", PythonBytesDecoder.decode("第b'\\xff\\xfe'季"))
        assertEquals("ab'\\xe4\\xb8\\x80'", PythonBytesDecoder.decode("ab'\\xe4\\xb8\\x80'"))
    }
}
