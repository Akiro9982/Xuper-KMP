package com.xuperclean.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

/** Vectores reales del cliente original y bordes de relleno del MD5 modificado. */
class TweakedMd5Test {

    private val vectores = listOf(
        Triple("941d98961990d67e249dcd1ac57378c8", 1786228951248L, "42eda1217c11706f8034f00831f11645"),
        Triple("941d98961990d67e249dcd1ac57378c8", 1786229028826L, "7b7a1751bd8dc9fa4cb38bcc8dd8acb3"),
        Triple("941d98961990d67e249dcd1ac57378c8", 1786229709567L, "0cccdfc85f900a6ee407eedd13003494"),
        Triple("c3ec544b53a526c59ab677ffbdffa1e0", 1786223278615L, "2e055d6f2c0407c82017286e8f4a31ad"),
        Triple("c3ec544b53a526c59ab677ffbdffa1e0", 1786225491689L, "095a0c6ebc25e6570705fd9d16c6b67b"),
    )

    @Test
    fun `signO3 reproduce los cinco vectores del cliente original`() {
        vectores.forEach { (token, momento, esperado) ->
            assertEquals(esperado, TweakedMd5.signO3(token, momento), "momento $momento")
        }
    }

    @Test
    fun `el relleno no se desplaza en los bordes de bloque`() {
        val esperados = mapOf(
            0 to "788eb771bc499f0bc7f00fdb08c397aa",
            55 to "3df0dbf8fb79a50d50d4d1d95a40942c",
            56 to "0e0b477553c03363f907a303756fb565",
            63 to "16b54eb04d82dee39edc72de0532523d",
            64 to "acd46d59775f5cd639b96b2d1a4dc020",
            65 to "233f868f6402130ab977de8bd5d2b943",
        )
        esperados.forEach { (largo, esperado) ->
            assertEquals(esperado, TweakedMd5.digestHex(ByteArray(largo)), "largo $largo")
        }
    }

    @Test
    fun `no es el MD5 estandar`() {
        assertEquals("d41d8cd98f00b204e9800998ecf8427e", md5(ByteArray(0)).hex())
        assertNotEquals(
            md5("hola".encodeToByteArray()).hex(),
            TweakedMd5.digestHex("hola".encodeToByteArray()),
        )
    }

    @Test
    fun `signO3 cambia con el momento y con el token`() {
        val token = "ABCDEF0123456789ABCDEF0123456789"
        assertEquals(32, TweakedMd5.signO3(token, 1_000L).length)
        assertNotEquals(TweakedMd5.signO3(token, 1_000L), TweakedMd5.signO3(token, 1_001L))
        assertNotEquals(TweakedMd5.signO3(token, 1_000L), TweakedMd5.signO3("otro", 1_000L))
    }
}
