package com.xuperclean.core.net

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class PortalRequestQueueTest {

    @Test
    fun `respeta el ritmo minimo entre peticiones`() = runBlocking {
        val queue = PortalRequestQueue(rateMs = 80, watchdogMs = 5_000)
        val inicios = mutableListOf<Long>()
        repeat(3) {
            queue.execute {
                inicios += System.nanoTime() / 1_000_000
            }
        }
        val pausas = (0..1).map { inicios[it + 1] - inicios[it] }
        assertTrue(pausas.all { it >= 70 }, "pausas demasiado cortas: $pausas")
    }

    @Test
    fun `la via urgente pasa antes que la normal`() = runTest {
        val queue = PortalRequestQueue(rateMs = 100, watchdogMs = 5_000)
        val orden = mutableListOf<String>()
        val sujeta = CompletableDeferred<Unit>()
        val primera = launch { queue.execute { orden += "primera"; sujeta.await() } }
        runCurrent()

        val normal = launch { queue.execute(urgent = false) { orden += "normal" } }
        runCurrent()
        val urgente = launch { queue.execute(urgent = true) { orden += "urgente" } }
        runCurrent()

        sujeta.complete(Unit)
        advanceUntilIdle()
        primera.join(); normal.join(); urgente.join()
        assertEquals(listOf("primera", "urgente", "normal"), orden)
    }

    @Test
    fun `el watchdog libera la cola y avisa del fallo`() = runTest {
        val queue = PortalRequestQueue(rateMs = 0, watchdogMs = 100)
        assertFailsWith<RequestWatchdogException> {
            queue.execute { delay(5_000) }
        }
        // Después del corte la cola sigue usable.
        assertEquals("ok", queue.execute { "ok" })
    }

    @Test
    fun `las peticiones identicas en vuelo se comparten`() = runTest {
        val queue = PortalRequestQueue(rateMs = 0, watchdogMs = 5_000)
        var ejecuciones = 0
        val a = async { queue.shared("v10/startPlayVOD|x|y") { ejecuciones++; delay(100); "listo" } }
        val b = async { queue.shared("v10/startPlayVOD|x|y") { ejecuciones++; delay(100); "listo" } }
        advanceUntilIdle()
        assertEquals("listo", a.await())
        assertEquals("listo", b.await())
        assertEquals(1, ejecuciones)
        // Una vez terminada, la siguiente petición con la misma clave sí se ejecuta.
        queue.shared("v10/startPlayVOD|x|y") { ejecuciones++ }
        assertEquals(2, ejecuciones)
    }
}
