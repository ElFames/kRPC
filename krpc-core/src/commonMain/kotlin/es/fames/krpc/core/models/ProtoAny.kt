package es.fames.krpc.core.models

import es.fames.krpc.core.io.ProtoReader
import es.fames.krpc.core.io.ProtoWriter

data class ProtoAny(
    val typeUrl: String = "",
    val value: ByteArray = ByteArray(0),
) {
    fun encode(): ByteArray {
        val writer = ProtoWriter()
        writer.writeString(1, typeUrl)
        writer.writeBytes(2, value)
        return writer.toByteArray()
    }

    companion object {
        fun decode(bytes: ByteArray): ProtoAny = decode(ProtoReader(bytes))

        fun decode(reader: ProtoReader): ProtoAny {
            var typeUrl = ""
            var value = ByteArray(0)
            while (true) {
                val (t, w) = reader.readTag() ?: break
                when (t) {
                    1 -> typeUrl = reader.readString()
                    2 -> value = reader.readBytes()
                    else -> reader.skip(w)
                }
            }
            return ProtoAny(typeUrl, value)
        }
    }

    // ByteArray: equals/hashCode por defecto comparan la referencia del array, no su contenido.
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ProtoAny) return false
        return typeUrl == other.typeUrl && value.contentEquals(other.value)
    }

    override fun hashCode(): Int {
        var result = typeUrl.hashCode()
        result = 31 * result + value.contentHashCode()
        return result
    }
}
