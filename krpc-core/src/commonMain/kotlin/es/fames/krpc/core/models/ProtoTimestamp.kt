package es.fames.krpc.core.models

import es.fames.krpc.core.io.ProtoReader
import es.fames.krpc.core.io.ProtoWriter

data class ProtoTimestamp(
    val seconds: Long = 0L,
    val nanos: Int = 0,
) {
    fun encode(): ByteArray {
        val writer = ProtoWriter()
        writer.writeInt64(1, seconds)
        writer.writeInt32(2, nanos)
        return writer.toByteArray()
    }

    companion object {
        fun decode(bytes: ByteArray): ProtoTimestamp = decode(
            ProtoReader(bytes)
        )
        fun decode(reader: ProtoReader): ProtoTimestamp {
            var seconds = 0L
            var nanos = 0
            while (true) {
                val (t, w) = reader.readTag() ?: break
                when (t) {
                    1 -> seconds = reader.readInt64()
                    2 -> nanos = reader.readInt32()
                    else -> reader.skip(w)
                }
            }
            return ProtoTimestamp(seconds, nanos)
        }
    }
}
