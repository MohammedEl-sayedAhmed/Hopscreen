package io.github.mohammedelsayedahmed.hopscreen.aa

import java.io.ByteArrayOutputStream

/**
 * Minimal protobuf reader/writer — just enough of the wire format for AA's
 * control messages. No codegen, no runtime dependency.
 *
 * Wire types used: 0 = varint, 2 = length-delimited (string/bytes/message).
 * Field numbers come from the `aap_protobuf` `.proto` files in aasdk, which
 * are quoted at each call site.
 */
object AaProtobuf {

    const val WIRE_VARINT = 0
    const val WIRE_FIXED64 = 1
    const val WIRE_LENGTH = 2
    const val WIRE_FIXED32 = 5

    class Writer {
        private val out = ByteArrayOutputStream()

        fun varint(field: Int, value: Long): Writer {
            tag(field, WIRE_VARINT)
            rawVarint(value)
            return this
        }

        fun int(field: Int, value: Int): Writer = varint(field, value.toLong())

        fun bool(field: Int, value: Boolean): Writer = varint(field, if (value) 1L else 0L)

        fun string(field: Int, value: String): Writer =
            bytes(field, value.toByteArray(Charsets.UTF_8))

        fun bytes(field: Int, value: ByteArray): Writer {
            tag(field, WIRE_LENGTH)
            rawVarint(value.size.toLong())
            out.write(value)
            return this
        }

        fun message(field: Int, body: ByteArray): Writer = bytes(field, body)

        /** A packed repeated varint field: one length-delimited field that holds the values one after another. */
        fun packed(field: Int, values: List<Long>): Writer {
            val body = Writer()
            values.forEach { body.rawVarint(it) }
            return bytes(field, body.build())
        }

        fun build(): ByteArray = out.toByteArray()

        private fun tag(field: Int, wireType: Int) = rawVarint(((field shl 3) or wireType).toLong())

        private fun rawVarint(value: Long) {
            var v = value
            while (true) {
                val b = (v and 0x7F).toInt()
                v = v ushr 7
                if (v != 0L) out.write(b or 0x80) else { out.write(b); return }
            }
        }
    }

    data class Field(val number: Int, val wireType: Int, val varint: Long, val bytes: ByteArray?) {
        /** Without the value: a data class prints its bytes, and they can be a song or a caller (#242). */
        override fun toString() = "Field($number, wire type $wireType, ${bytes?.size ?: 0}B)"
    }

    /** Walks [data] and returns every field in order. Throws on malformed input. */
    fun parse(data: ByteArray): List<Field> {
        val fields = ArrayList<Field>()
        var i = 0
        while (i < data.size) {
            val (tag, nextTag) = readVarint(data, i)
            i = nextTag
            val number = (tag ushr 3).toInt()
            val wireType = (tag and 0x7).toInt()
            when (wireType) {
                WIRE_VARINT -> {
                    val (v, next) = readVarint(data, i)
                    i = next
                    fields += Field(number, wireType, v, null)
                }
                WIRE_LENGTH -> {
                    val (len, next) = readVarint(data, i)
                    i = next
                    val n = len.toInt()
                    require(n >= 0 && i + n <= data.size) { "length $n overruns buffer at $i/${data.size}" }
                    fields += Field(number, wireType, 0, data.copyOfRange(i, i + n))
                    i += n
                }
                WIRE_FIXED64 -> { fields += Field(number, wireType, 0, data.copyOfRange(i, i + 8)); i += 8 }
                WIRE_FIXED32 -> { fields += Field(number, wireType, 0, data.copyOfRange(i, i + 4)); i += 4 }
                else -> throw IllegalArgumentException("unsupported wire type $wireType (field $number)")
            }
        }
        return fields
    }

    /**
     * Visits each field of [data] from [from] to [to] without copying: the field number, the wire
     * type, the value of a varint, and the range of a length-delimited value. [visit] returns false
     * to stop. Throws on malformed input, as [parse] does.
     */
    internal inline fun walk(data: ByteArray, from: Int, to: Int, visit: (Int, Int, Long, Int, Int) -> Boolean) {
        var i = from
        while (i < to) {
            val (tag, afterTag) = varintBefore(data, i, to)
            i = afterTag
            val number = (tag ushr 3).toInt()
            val wireType = (tag and 0x7).toInt()
            var value = 0L
            var start = i
            when (wireType) {
                WIRE_VARINT -> varintBefore(data, i, to).let { (v, next) -> value = v; i = next }
                WIRE_LENGTH -> {
                    val (length, next) = varintBefore(data, i, to)
                    require(length in 0..(to - next).toLong()) { "length $length overruns the field at $next" }
                    start = next
                    i = next + length.toInt()
                }
                WIRE_FIXED64 -> i += 8
                WIRE_FIXED32 -> i += 4
                else -> throw IllegalArgumentException("unsupported wire type $wireType (field $number)")
            }
            require(i <= to) { "field $number overruns the message" }
            if (!visit(number, wireType, value, start, i)) return
        }
    }

    /** [readVarint] that must end before [to]. */
    internal fun varintBefore(data: ByteArray, offset: Int, to: Int): Pair<Long, Int> =
        readVarint(data, offset).also { (_, next) -> require(next <= to) { "varint overruns the field at $offset" } }

    fun readVarint(data: ByteArray, offset: Int): Pair<Long, Int> {
        var result = 0L
        var shift = 0
        var i = offset
        while (i < data.size) {
            val b = data[i].toInt() and 0xFF
            result = result or ((b and 0x7F).toLong() shl shift)
            i++
            if (b and 0x80 == 0) return result to i
            shift += 7
            require(shift <= 63) { "varint too long" }
        }
        throw IllegalArgumentException("truncated varint at $offset")
    }

    fun utf8(f: Field): String = String(f.bytes ?: ByteArray(0), Charsets.UTF_8)

    /**
     * Every value of the repeated varint field [number] in [fields], in order. A sender may write the
     * field packed (one length-delimited field) or not packed (one varint field per value), so both count.
     * Throws on a malformed packed field.
     */
    fun varints(fields: List<Field>, number: Int): List<Long> = fields.filter { it.number == number }.flatMap { f ->
        if (f.wireType == WIRE_VARINT) return@flatMap listOf(f.varint)
        val packed = if (f.wireType == WIRE_LENGTH) f.bytes ?: ByteArray(0) else return@flatMap emptyList()
        val values = ArrayList<Long>()
        var i = 0
        while (i < packed.size) {
            val (v, next) = readVarint(packed, i)
            values += v
            i = next
        }
        values
    }
}
