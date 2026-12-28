package com.engcamera.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AddressShortenerTest {

    @Test
    fun shortensGuizhouAmbiguousAddresses() {
        assertEquals(
            "雷山县·舞水街道",
            AddressShortener.simplify("贵州省黔东南苗族侗族自治州雷山县舞水街道"),
        )
        assertEquals(
            "雷山县·XX村",
            AddressShortener.simplify("贵州省黔东南苗族侗族自治州雷山县西江镇XX村"),
        )
        assertEquals(
            "凯里市·州人民医院",
            AddressShortener.simplify("贵州省黔东南苗族侗族自治州凯里市州人民医院"),
        )
    }

    @Test
    fun removesCountyRedundancyAndRoadPrefix() {
        assertEquals(
            "雷山县·人民医院",
            AddressShortener.simplify("贵州省黔东南苗族侗族自治州雷山县丹江镇黔东南州人民医院"),
        )
        assertEquals(
            "雷山县·生态环境局雷山分局",
            AddressShortener.simplify("贵州省黔东南苗族侗族自治州雷山县生态环境局雷山分局"),
        )
    }

    @Test
    fun capsLengthAndHandlesBlank() {
        assertEquals("", AddressShortener.simplify(""))
        assertEquals("", AddressShortener.simplify(null))
        val long = "贵州省黔东南苗族侗族自治州雷山县西江镇非常非常非常长的地名村民委员会"
        val result = AddressShortener.simplify(long)
        assertTrue(result.endsWith("…"))
        assertTrue(result.length <= 17)
    }
}
