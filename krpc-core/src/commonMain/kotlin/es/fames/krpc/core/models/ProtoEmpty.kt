package es.fames.krpc.core.models

import es.fames.krpc.core.io.ProtoReader

/**
 * A lightweight replacement for google.protobuf.Empty.
 */
class ProtoEmpty {
    fun encode(): ByteArray = ByteArray(0)

    companion object {
        fun decode(bytes: ByteArray): ProtoEmpty = ProtoEmpty()
        fun decode(reader: ProtoReader): ProtoEmpty = ProtoEmpty()
    }

    override fun equals(other: Any?): Boolean = other is ProtoEmpty
    override fun hashCode(): Int = this::class.hashCode()
    override fun toString(): String = "ProtoEmpty()"
}
