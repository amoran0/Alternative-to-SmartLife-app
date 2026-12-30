package com.casa.luces

/**
 * Works out a bulb's node, the sender id and the mesh key from the on/off commands that Smart Life
 * sends from another phone. Only the bulb's local key has to be known beforehand.
 *
 * With a [knownMeshKey] one command is enough. Otherwise it takes one "on" and one "off" that lead to
 * the same mesh key: a wrong local key gives a different result for each of them.
 */
class Learner(private val localKey: ByteArray, private val knownMeshKey: ByteArray? = null) {
    class Found(val node: Int, val sender: Int, val counter: Int, val meshKey: ByteArray)

    enum class Hint { LISTENING, HEARD_ON, HEARD_OFF, WRONG_KEY }

    var hint = Hint.LISTENING
        private set
    private val heard = HashMap<Triple<Int, Int, Boolean>, ByteArray>()
    private val misfits = HashSet<Int>()

    fun offer(frame: ByteArray): Found? {
        val s = P2.switchCommand(frame, localKey) ?: return null
        val key = s.meshKey
        if (key == null) {
            // The same command is repeated many times on air, so count different ones only
            misfits += s.counter
            if (misfits.size >= 2 && heard.isEmpty()) hint = Hint.WRONG_KEY
            return null
        }
        val opposite = heard[Triple(s.sender, s.node, !s.on)]
        if (knownMeshKey?.contentEquals(key) == true || opposite?.contentEquals(key) == true)
            return Found(s.node, s.sender, s.counter, key)
        if (opposite != null) {
            // Both checksums passed by chance, but the results disagree: the local key is not this bulb's
            heard.clear(); hint = Hint.WRONG_KEY
            return null
        }
        heard[Triple(s.sender, s.node, s.on)] = key
        hint = if (s.on) Hint.HEARD_ON else Hint.HEARD_OFF
        return null
    }
}
