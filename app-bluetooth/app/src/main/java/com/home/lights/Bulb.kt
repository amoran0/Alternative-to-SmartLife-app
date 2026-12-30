package com.home.lights

import org.json.JSONObject

/**
 * One bulb and the last state it confirmed. [node], [sender] and [meshKey] are filled in by detection;
 * until then the bulb is listed but cannot be controlled.
 */
data class Bulb(
    val id: String, val name: String, val localKey: String, val mac: String = "",
    val meshKey: String = "", val node: Int = 0, val sender: Int = 0,
    val on: Boolean = false, val brightness: Int = 1000, val tone: Int = 300,
) {
    val detected get() = node != 0 && sender != 0 && meshKey.isNotEmpty()

    fun toJson(): JSONObject = JSONObject().put("id", id).put("name", name).put("localKey", localKey).put("mac", mac)
        .put("meshKey", meshKey).put("node", node).put("sender", sender)
        .put("on", on).put("brightness", brightness).put("tone", tone)

    companion object {
        fun from(o: JSONObject) = Bulb(
            o.getString("id"), o.getString("name"), o.getString("localKey"), o.optString("mac"),
            o.optString("meshKey"), o.optInt("node"), o.optInt("sender"),
            o.optBoolean("on"), o.optInt("brightness", 1000), o.optInt("tone", 300))
    }
}

/** Reads what people type or paste. Every function returns null when the text is not valid. */
object Input {
    private fun isHex(s: String) = s.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }

    fun localKey(s: String) = s.filterNot { it.isWhitespace() }.takeIf { k -> k.length == 16 && k.all { it in '!'..'~' } }

    /** Accepts any usual separator, or none. Empty is valid: the address is optional. */
    fun mac(s: String): String? {
        val h = s.filterNot { it in ":-." || it.isWhitespace() }.uppercase()
        if (h.isEmpty()) return ""
        return if (h.length == 12 && isHex(h)) h.chunked(2).joinToString(":") else null
    }

    /** Empty is valid: detection fills it in. */
    fun meshKey(s: String) = s.filterNot { it.isWhitespace() }.lowercase().takeIf { (it.isEmpty() || it.length == 32) && isHex(it) }

    /** A 16-bit hexadecimal number up to [max]. Empty is valid and gives 0. */
    fun hex16(s: String, max: Int = 0xFFFF): Int? {
        val h = s.trim().removePrefix("0x")
        if (h.isEmpty()) return 0
        return if (h.length <= 4 && isHex(h)) h.toInt(16).takeIf { it in 1..max } else null
    }
}

fun String.hexToBytes() = chunked(2).map { it.toInt(16).toByte() }.toByteArray()
fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }
