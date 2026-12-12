package es.fames.krpc.core.models

/**
 * Content-based equals/hashCode for the values of a generated message. Kotlin's data classes compare
 * `ByteArray` (protobuf `bytes`) by reference, so generated messages holding bytes, directly or inside
 * a list or map, override equals/hashCode with these.
 */
object ProtoEquality {

    fun equals(a: Any?, b: Any?): Boolean = when {
        a === b -> true
        a is ByteArray && b is ByteArray -> a.contentEquals(b)
        a is List<*> && b is List<*> -> a.size == b.size && a.indices.all { equals(a[it], b[it]) }
        a is Map<*, *> && b is Map<*, *> -> a.size == b.size && a.all { (key, value) -> b.containsKey(key) && equals(value, b[key]) }
        else -> a == b
    }

    fun hashCode(value: Any?): Int = when (value) {
        null -> 0
        is ByteArray -> value.contentHashCode()
        is List<*> -> value.fold(1) { acc, element -> 31 * acc + hashCode(element) }
        // Order-independent, like Map.hashCode().
        is Map<*, *> -> value.entries.sumOf { (key, v) -> hashCode(key) xor hashCode(v) }
        else -> value.hashCode()
    }
}
