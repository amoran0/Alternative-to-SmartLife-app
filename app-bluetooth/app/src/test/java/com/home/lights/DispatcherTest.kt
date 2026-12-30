package com.home.lights

import org.junit.Assert.*
import org.junit.Test

class DispatcherTest {
    /** Simulated bulbs and clock. Like real ones, bulbs ignore counters that are not ahead of the last one heard. */
    private class World(vararg val bulbs: Bulb) : Dispatcher.Air {
        class Bulb(val id: String, val answers: Boolean = true, val obeysAsking: Boolean = true, val powered: Boolean = true, var deafFor: Int = 0) {
            var on: Boolean? = null; var brightness: Int? = null; var orders = 0
        }
        val log = ArrayList<String>()
        var now = 0L
        /** Something to do when the first ping goes out. */
        var onPing: (() -> Unit)? = null
        val times = HashMap<String, Long>()
        private var due: Pair<Long, () -> Unit>? = null
        private val replies = ArrayList<() -> Unit>()
        val d = Dispatcher(this)

        override fun order(id: String, state: LightState, answer: Boolean) {
            val b = bulbs.first { it.id == id }
            log += "$id ${if (answer) "ask" else "tell"}"
            if (!b.powered || (answer && !b.obeysAsking) || b.deafFor-- > 0) return
            b.on = state.on ?: b.on; b.brightness = state.brightness ?: b.brightness; b.orders++
            if (answer && b.answers) replies += { d.reported(id, LightState(b.on, b.brightness)) }
        }
        override fun ping(ids: Set<String>) { log += "ping"; onPing?.let { replies += it; onPing = null }; bulbs.filter { it.powered }.forEach { b -> replies += { d.answeredPing(b.id) } } }
        override fun silence() { log += "silence" }
        override fun schedule(ms: Long, then: () -> Unit) { due = now + ms to then }
        override fun cancel() { due = null }
        override fun now() = now
        override fun confirmed(id: String, state: LightState) { times[id] = now; log += "$id ok ${state.on}" }
        override fun failed(id: String) { log += "$id failed" }
        override fun changed() {}

        /** Bulbs answer after 200 ms; then the clock jumps to whatever is scheduled. */
        fun run() {
            repeat(100) {
                if (replies.isNotEmpty()) { now += 200; val r = ArrayList(replies); replies.clear(); r.forEach { it() } }
                else { val (t, f) = due ?: return; due = null; now = t; f() }
            }
            fail("never settles")
        }
        fun results() = log.filter { "ok" in it || "failed" in it }
    }

    private val on = LightState(on = true, brightness = 500)
    private val off = LightState(on = false)

    @Test fun bulbThatAnswersIsConfirmedAtOnce() {
        val w = World(World.Bulb("a")); w.d.submit("a", on); w.run()
        assertEquals(listOf("a ask", "a ok true", "silence"), w.log); assertTrue(w.now < 500)
    }

    @Test fun bulbWithoutPowerFailsAndNothingIsConfirmed() {
        val w = World(World.Bulb("a", powered = false)); w.d.submit("a", off)
        assertEquals(mapOf("a" to off), w.d.pending)
        w.run()
        assertEquals(listOf("a failed"), w.results()); assertTrue(w.d.pending.isEmpty()); assertTrue("${w.now}", w.now < 7000)
    }

    @Test fun bulbThatObeysButNeverReportsIsConfirmedByPing() {
        val w = World(World.Bulb("a", answers = false)); w.d.submit("a", on); w.run()
        assertEquals(listOf("a ok true"), w.results())
        w.log.clear(); val t = w.now; w.d.submit("a", off); w.run()
        assertEquals("next time it is not asked", listOf("a tell", "ping", "a ok false", "silence"), w.log); assertTrue(w.now - t < 2000)
    }

    /** The worst case: present, but deaf to the kind of order that asks for an answer. */
    @Test fun bulbThatIgnoresOrdersThatAskIsNotConfirmedTooSoon() {
        val b = World.Bulb("a", answers = false, obeysAsking = false); val w = World(b); w.d.submit("a", on); w.run()
        assertEquals(listOf("a ok true"), w.results()); assertEquals(true, b.on)
    }

    @Test fun missedOrderIsRepeated() {
        val b = World.Bulb("a"); val w = World(b); w.d.submit("a", on); w.run()
        b.deafFor = 1; w.log.clear(); w.d.submit("a", off); w.run()
        assertEquals(listOf("a ok false"), w.results()); assertEquals(false, b.on)
    }

    @Test fun answeringBulbThatKeepsMissingOrdersFailsEvenIfItAnswersPings() {
        val b = World.Bulb("a"); val w = World(b); w.d.submit("a", on); w.run()
        b.deafFor = 9; w.log.clear(); w.d.submit("a", off); w.run()
        assertEquals(listOf("a failed"), w.results()); assertEquals(true, b.on)
    }

    @Test fun severalBulbsTakeTurnsAndOneWithoutPowerDoesNotAffectTheRest() {
        val w = World(World.Bulb("a", powered = false), World.Bulb("b"), World.Bulb("c", answers = false))
        listOf("a", "b", "c").forEach { w.d.submit(it, off) }; w.run()
        assertEquals(setOf("a failed", "b ok false", "c ok false"), w.results().toSet()); assertEquals(3, w.results().size)
    }

    @Test fun bulbWithoutPowerHardlyDelaysAnother() {
        val w = World(World.Bulb("a", powered = false), World.Bulb("b"))
        w.d.submit("a", off); w.d.submit("b", off); w.run()
        assertEquals(setOf("a failed", "b ok false"), w.results().toSet())
        assertTrue("${w.times}", w.times["b"]!! <= Dispatcher.TURN_TIME + 200)
    }

    @Test fun newOrderGoesOutAtOnceWhileAnotherBulbIsBeingLookedFor() {
        val w = World(World.Bulb("a", powered = false), World.Bulb("b"))
        var asked = 0L
        w.onPing = { asked = w.now; w.d.submit("b", on) }
        w.d.submit("a", off); w.run()
        assertEquals(setOf("a failed", "b ok true"), w.results().toSet())
        assertEquals(200, w.times["b"]!! - asked)
    }

    @Test fun tenBulbsWithoutPowerDoNotStopTheEleventh() {
        val w = World(*Array(10) { World.Bulb("x$it", powered = false) }, World.Bulb("b"))
        repeat(10) { w.d.submit("x$it", off) }; w.d.submit("b", off); w.run()
        assertEquals(11, w.results().size); assertTrue("b ok false" in w.results())
        assertTrue("${w.times}", w.times["b"]!! <= 10 * Dispatcher.TURN_TIME + 200)
    }

    @Test fun newOrderReplacesTheOneOnAir() {
        val b = World.Bulb("a"); val w = World(b)
        w.d.submit("a", LightState(true, 100)); w.d.submit("a", LightState(true, 900)); w.run()
        assertEquals("the late answer to the first order does not count", 900, b.brightness); assertEquals(1, w.results().size)
    }

    @Test fun oldReportDoesNotConfirmANewOrder() {
        val w = World(World.Bulb("a", powered = false)); w.d.submit("a", off)
        w.d.reported("a", LightState(on = true)); w.run()
        assertEquals(listOf("a failed"), w.results())
    }
}
