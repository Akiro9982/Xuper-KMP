package com.xuperclean.core

/**
 * MD5 modificado que firma las peticiones al CDN del directo (`sign_o3` / `sign2`).
 *
 * Se comporta como el MD5 de siempre salvo dos particularidades que la app original
 * trae y que hay que conservar para que la firma coincida:
 *  - el orden de palabras de la primera vuelta es fijo y no `0..15`;
 *  - cuatro constantes de la tabla (posiciones 42, 45, 54 y 62) tienen otro valor.
 *
 * El resto (IV, funciones por vuelta, desplazamientos, relleno little-endian y
 * suma final) es MD5 estándar. Sirve como respaldo local de la firma del vivo:
 * no depende de red ni de librerías nativas.
 */
public object TweakedMd5 {

    /** Sufijo binario que la firma del vivo añade al mensaje. */
    private val LIVE_SALT: ByteArray = "salt3333=4".encodeToByteArray() +
        byteArrayOf(0x98.toByte(), 0x0d, 0x0a, 0x15, 0x32, 0xc9.toByte(),
            0xc3.toByte(), 0x82.toByte(), 0x17, 0x08, 0xc0.toByte())

    /** Tabla de constantes estándar de MD5. */
    private val BASE_K: IntArray = intArrayOf(
        -0x28955b88, -0x173848aa, 0x242070db, -0x3e423112,
        -0x0a83f051, 0x4787c62a, -0x57cfb9ed, -0x02b96aff,
        0x698098d8, -0x74bb0851, -0x0000a44f, -0x76a32842,
        0x6b901122, -0x02678e6d, -0x5986bc72, 0x49b40821,
        -0x09e1da9e, -0x3fbf4cc0, 0x265e5a51, -0x16493856,
        -0x29d0efa3, 0x02441453, -0x275e197f, -0x182c0438,
        0x21e1cde6, -0x3cc8f82a, -0x0b2af279, 0x455a14ed,
        -0x561c16fb, -0x03105c08, 0x676f02d9, -0x72d5b376,
        -0x0005c6be, -0x788e097f, 0x6d9d6122, -0x021ac7f4,
        -0x5b4115bc, 0x4bdecfa9, -0x0944b4a0, -0x41404390,
        0x289b7ec6, -0x155ed806, -0x2b10cf7b, 0x04881d05,
        -0x262b2fc7, -0x1924661b, 0x1fa27cf8, -0x3b53a99b,
        -0x0bd6ddbc, 0x432aff97, -0x546bdc59, -0x036c5fc7,
        0x655b59c3, -0x70f3336e, -0x00100b83, -0x7a7ba22f,
        0x6fa87e4f, -0x01d31920, -0x5cfebcec, 0x4e0811a1,
        -0x08ac817e, -0x42c50dcb, 0x2ad7d2bb, -0x14792c6f,
    )

    /** Las cuatro constantes propias del cliente. */
    private val K: IntArray = BASE_K.copyOf().also {
        it[42] = 0xd46f3085.toInt()
        it[45] = 0xe6bd99e5.toInt()
        it[54] = 0xffecc47d.toInt()
        it[62] = 0x2da7d2bb.toInt()
    }

    private val SHIFTS: IntArray = intArrayOf(
        7, 12, 17, 22, 7, 12, 17, 22, 7, 12, 17, 22, 7, 12, 17, 22,
        5, 9, 14, 20, 5, 9, 14, 20, 5, 9, 14, 20, 5, 9, 14, 20,
        4, 11, 16, 23, 4, 11, 16, 23, 4, 11, 16, 23, 4, 11, 16, 23,
        6, 10, 15, 21, 6, 10, 15, 21, 6, 10, 15, 21, 6, 10, 15, 21,
    )

    /** Orden de palabras de la primera vuelta. */
    private val FIRST_ROUND_ORDER: IntArray =
        intArrayOf(10, 11, 12, 13, 14, 15, 6, 7, 8, 9, 0, 1, 2, 3, 4, 5)

    private val WORD_INDEX: IntArray = IntArray(64) { round ->
        when {
            round < 16 -> FIRST_ROUND_ORDER[round]
            round < 32 -> (5 * round + 1) % 16
            round < 48 -> (3 * round + 5) % 16
            else -> (7 * round) % 16
        }
    }

    private const val HEX = "0123456789abcdef"

    private fun rotateLeft(value: Int, bits: Int): Int =
        (value shl bits) or (value ushr (32 - bits))

    private fun processBlock(state: IntArray, block: ByteArray, offset: Int) {
        val words = IntArray(16) { index ->
            val at = offset + index * 4
            (block[at].toInt() and 0xFF) or
                ((block[at + 1].toInt() and 0xFF) shl 8) or
                ((block[at + 2].toInt() and 0xFF) shl 16) or
                ((block[at + 3].toInt() and 0xFF) shl 24)
        }
        var a = state[0]
        var b = state[1]
        var c = state[2]
        var d = state[3]
        for (round in 0 until 64) {
            val mix = when {
                round < 16 -> (b and c) or (b.inv() and d)
                round < 32 -> (d and b) or (d.inv() and c)
                round < 48 -> b xor c xor d
                else -> c xor (b or d.inv())
            }
            val total = mix + a + K[round] + words[WORD_INDEX[round]]
            a = d
            d = c
            c = b
            b += rotateLeft(total, SHIFTS[round])
        }
        state[0] += a
        state[1] += b
        state[2] += c
        state[3] += d
    }

    /** Digest del mensaje en hexadecimal minúscula (32 caracteres). */
    public fun digestHex(message: ByteArray): String {
        val state = intArrayOf(0x67452301, -0x10325477, -0x67452302, 0x10325476)
        val fullBlocksEnd = message.size - (message.size % 64)
        var at = 0
        while (at < fullBlocksEnd) {
            processBlock(state, message, at)
            at += 64
        }

        val rest = message.copyOfRange(fullBlocksEnd, message.size)
        val zeroPad = ((56 - (rest.size + 1)) % 64 + 64) % 64
        val bitLength = message.size.toLong() * 8
        val lengthBytes = ByteArray(8) { ((bitLength ushr (it * 8)) and 0xFF).toByte() }
        val tail = rest + byteArrayOf(0x80.toByte()) + ByteArray(zeroPad) + lengthBytes
        var pos = 0
        while (pos < tail.size) {
            processBlock(state, tail, pos)
            pos += 64
        }

        val out = StringBuilder(32)
        for (word in state) {
            for (byteIndex in 0 until 4) {
                val value = (word ushr (byteIndex * 8)) and 0xFF
                out.append(HEX[value shr 4]).append(HEX[value and 0xF])
            }
        }
        return out.toString()
    }

    /** `sign2` del directo: firma del token con el momento en milisegundos. */
    public fun signO3(token: String, startMoment: Long): String {
        val message = (("token=$token&sign2_method=sign_o3&instance=0&start_moment=$startMoment")
            .encodeToByteArray() + LIVE_SALT)
        return digestHex(message)
    }
}
