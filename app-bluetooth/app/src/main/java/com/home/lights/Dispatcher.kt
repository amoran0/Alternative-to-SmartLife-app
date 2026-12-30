package com.home.lights

/** What a bulb is asked to do, or what it says about itself. Null means "not mentioned". */
data class LightState(val on: Boolean? = null, val brightness: Int? = null, val tone: Int? = null) {
    /** Whether a bulb that reports [r] has carried out this order. */
    fun isMetBy(r: LightState) = (on == null || r.on == null || on == r.on) &&
        near(brightness, r.brightness) && near(tone, r.tone)

    private fun near(a: Int?, b: Int?) = a == null || b == null || kotlin.math.abs(a - b) <= 20
}

/**
 * Sends orders and finds out whether the bulbs obeyed, so that the app never shows a state that did not happen.
 *
 * An order is first sent asking for an answer. Bulbs that support it reply with their new state. For the
 * rest, a ping follows: a bulb that answers it is within reach and accepts our counter. After two rounds
 * without an answer the order has failed.
 *
 * Only one frame is on air at a time. A bulb ignores any counter lower than the last one it heard, even in
 * orders for other bulbs, so two orders at once could cancel each other out.
 */
class Dispatcher(private val air: Air) {
    interface Air {
        /** Puts an order on air until the next call. With [answer], the bulb is asked to report back. */
        fun order(id: String, state: LightState, answer: Boolean)
        fun ping(ids: Set<String>)
        fun silence()
        /** Runs [then] after [ms] milliseconds, instead of whatever was scheduled before. */
        fun schedule(ms: Long, then: () -> Unit)
        fun cancel()
        /** A clock in milliseconds. */
        fun now(): Long
        fun confirmed(id: String, state: LightState)
        fun failed(id: String)
        /** Called when [pending] changes. */
        fun changed()
    }

    private class Order(val state: LightState) { var round = 1; var sent = false; var present = false }

    private val orders = LinkedHashMap<String, Order>()
    /** Whether each bulb reports its state when asked. Missing until it is known. */
    private val answers = HashMap<String, Boolean>()
    private var current: String? = null
    /** When the order that is on air went out. */
    private var since = 0L
    val pending: Map<String, LightState> get() = orders.mapValues { it.value.state }

    /** A new order for a bulb replaces the previous one. */
    fun submit(id: String, state: LightState) {
        orders[id] = Order(state)
        air.changed()
        if (current == null || current == id) next()
        // Another bulb's order is on air: give it just enough time to be heard
        else air.schedule((since + TURN_TIME - air.now()).coerceAtLeast(0)) { next() }
    }

    fun forget(id: String) {
        if (orders.remove(id) == null) return
        air.changed()
        if (current == id || orders.isEmpty()) next()
    }

    /** A bulb has said what its state is. */
    fun reported(id: String, state: LightState) {
        answers[id] = true
        val o = orders[id] ?: return
        if (o.sent && o.state.isMetBy(state)) finish(id, state)
    }

    /** A bulb has answered a ping. */
    fun answeredPing(id: String) {
        val o = orders[id] ?: return
        if (!o.sent) return
        o.present = true
        // Some bulbs may ignore orders that ask for an answer, so the first round proves nothing until we know
        if (answers[id] == false || (answers[id] == null && o.round == 2)) { answers[id] = false; finish(id, o.state) }
    }

    private fun finish(id: String, state: LightState) {
        val asked = orders.remove(id)!!.state
        air.confirmed(id, LightState(state.on ?: asked.on, state.brightness ?: asked.brightness, state.tone ?: asked.tone))
        air.changed()
        if (current == id || orders.isEmpty()) next()
    }

    private fun next() {
        current = null
        air.cancel()
        // First attempts go before repetitions, so a bulb without power does not hold up the rest
        val (id, o) = orders.entries.filter { !it.value.sent }.minByOrNull { it.value.round } ?: return check()
        current = id
        o.sent = true
        since = air.now()
        // The second round goes without asking, unless the bulb is known to answer: that always works
        air.order(id, o.state, answers[id] ?: (o.round == 1))
        air.schedule(if (orders.values.all { it.sent }) ORDER_TIME else TURN_TIME) { next() }
    }

    /** Every order has been sent: see who is there, then repeat or give up on the rest. */
    private fun check() {
        if (orders.isEmpty()) return air.silence()
        air.ping(orders.keys.toSet())
        air.schedule(PING_TIME) {
            for ((id, o) in orders.entries.toList()) {
                if (o.round == 1) { o.round = 2; o.sent = false } else { orders.remove(id); air.failed(id) }
            }
            air.changed()
            next()
        }
    }

    companion object {
        const val ORDER_TIME = 1600L
        /** How long an order stays on air when others are waiting. Its answer still counts afterwards. */
        const val TURN_TIME = 700L
        const val PING_TIME = 1500L
    }
}
