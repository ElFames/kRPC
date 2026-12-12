package es.fames.krpc.tests

import kotlin.test.assertEquals

fun bytes(vararg values: Int): ByteArray = ByteArray(values.size) { values[it].toByte() }

fun ByteArray.hex(): String = joinToString(" ") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }

/** Compares as hex so a failure shows both encodings. */
fun assertBytes(expected: ByteArray, actual: ByteArray) = assertEquals(expected.hex(), actual.hex())
