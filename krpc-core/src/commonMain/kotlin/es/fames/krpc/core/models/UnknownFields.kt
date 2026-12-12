package es.fames.krpc.core.models

import es.fames.krpc.core.io.ProtoWriter

/**
 * Fields received on the wire that this version of the `.proto` doesn't know (e.g. the server is on
 * a newer schema). Generated messages keep them when decoding and write them back when encoding, so
 * decode → encode never loses data.
 *
 * Immutable; compared by content.
 */
class UnknownFields private constructor(private val bytes: ByteArray) {

    /** Encoded size in bytes. */
    val size: Int get() = bytes.size

    fun isEmpty(): Boolean = bytes.isEmpty()

    /** The fields in wire format (tag + value each), in the order they were received. */
    fun toByteArray(): ByteArray = bytes.copyOf()

    override fun equals(other: Any?): Boolean =
        this === other || (other is UnknownFields && bytes.contentEquals(other.bytes))

    override fun hashCode(): Int = bytes.contentHashCode()

    override fun toString(): String = if (isEmpty()) "UnknownFields()" else "UnknownFields(${bytes.size} bytes)"

    class Builder {
        private var writer: ProtoWriter? = null

        /** Adds a whole field (tag + value) as read by `ProtoReader.readUnknownField`. */
        fun add(field: ByteArray): Builder = apply {
            if (field.isNotEmpty()) writer().writeUnknownFields(UnknownFields(field))
        }

        /** Adds a varint field, e.g. an enum value this version of the `.proto` doesn't define. */
        fun addVarint(fieldNumber: Int, value: Long): Builder = apply {
            writer().run {
                writeTag(fieldNumber, ProtoWriter.WIRE_VARINT)
                writeInt64NoTag(value)
            }
        }

        fun build(): UnknownFields = writer?.let { UnknownFields(it.toByteArray()) } ?: EMPTY

        private fun writer(): ProtoWriter = writer ?: ProtoWriter().also { writer = it }
    }

    companion object {
        val EMPTY = UnknownFields(ByteArray(0))
    }
}
