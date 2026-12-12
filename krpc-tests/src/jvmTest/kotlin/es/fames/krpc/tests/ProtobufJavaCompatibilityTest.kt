package es.fames.krpc.tests

import com.google.protobuf.ByteString
import com.google.protobuf.DynamicMessage
import es.fames.krpc.core.models.ProtoAny
import es.fames.krpc.core.models.ProtoEmpty
import es.fames.krpc.core.models.ProtoTimestamp
import krpc.test.KAllScalars
import krpc.test.KChild
import krpc.test.KColor
import krpc.test.KEmptyMessage
import krpc.test.KLegacy
import krpc.test.KPresence
import krpc.test.KRepeatedScalars
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import krpc.test.v1.KProfile as ProfileV1
import krpc.test.v2.KAddress as AddressV2
import krpc.test.v2.KProfile as ProfileV2

/**
 * The generated code against protobuf-java on the same schema, in both directions:
 * - krpc encodes → protobuf-java parses the same message (and, where the encoding is canonical,
 *   the bytes are identical);
 * - protobuf-java encodes → krpc decodes the same message.
 */
class ProtobufJavaCompatibilityTest {

    private fun assertCompatible(
        fullName: String,
        expected: DynamicMessage,
        krpc: Any,
        encode: () -> ByteArray,
        decode: (ByteArray) -> Any,
        sameBytes: Boolean = true,
    ) {
        val krpcBytes = encode()
        if (sameBytes) assertBytes(expected.toByteArray(), krpcBytes)
        assertEquals(expected, ProtobufJava.parse(fullName, krpcBytes), "protobuf-java parsing krpc's bytes")
        assertEquals(krpc, decode(expected.toByteArray()), "krpc parsing protobuf-java's bytes")
    }

    private fun check(message: KAllScalars, text: String) = assertCompatible(
        "krpc.test.AllScalars", ProtobufJava.fromText("krpc.test.AllScalars", text), message, message::encode, KAllScalars::decode,
    )

    private fun check(message: KRepeatedScalars, text: String) = assertCompatible(
        "krpc.test.RepeatedScalars", ProtobufJava.fromText("krpc.test.RepeatedScalars", text), message, message::encode, KRepeatedScalars::decode,
    )

    private fun check(message: KPresence, text: String, sameBytes: Boolean = true) = assertCompatible(
        "krpc.test.Presence", ProtobufJava.fromText("krpc.test.Presence", text), message, message::encode, KPresence::decode, sameBytes,
    )

    // --- scalars ---

    @Test
    fun `an empty message`() = check(KAllScalars(), "")

    @Test
    fun `every scalar type at its minimum`() = check(
        KAllScalars(
            f_double = -Double.MAX_VALUE, f_float = -Float.MAX_VALUE,
            f_int32 = Int.MIN_VALUE, f_int64 = Long.MIN_VALUE,
            f_uint32 = 1, f_uint64 = 1,
            f_sint32 = Int.MIN_VALUE, f_sint64 = Long.MIN_VALUE,
            f_fixed32 = 1, f_fixed64 = 1,
            f_sfixed32 = Int.MIN_VALUE, f_sfixed64 = Long.MIN_VALUE,
            f_color = KColor.NEGATIVE,
        ),
        """
        f_double: -1.7976931348623157E308 f_float: -3.4028235E38
        f_int32: -2147483648 f_int64: -9223372036854775808
        f_uint32: 1 f_uint64: 1
        f_sint32: -2147483648 f_sint64: -9223372036854775808
        f_fixed32: 1 f_fixed64: 1
        f_sfixed32: -2147483648 f_sfixed64: -9223372036854775808
        f_color: NEGATIVE
        """,
    )

    @Test
    fun `every scalar type at its maximum`() = check(
        KAllScalars(
            f_double = Double.MAX_VALUE, f_float = Float.MAX_VALUE,
            f_int32 = Int.MAX_VALUE, f_int64 = Long.MAX_VALUE,
            f_uint32 = -1, f_uint64 = -1L,
            f_sint32 = Int.MAX_VALUE, f_sint64 = Long.MAX_VALUE,
            f_fixed32 = -1, f_fixed64 = -1L,
            f_sfixed32 = Int.MAX_VALUE, f_sfixed64 = Long.MAX_VALUE,
            f_bool = true, f_string = "ñandú 🚀", f_bytes = bytes(0, 0xFF, 0x80),
            f_color = KColor.BLUE,
        ),
        """
        f_double: 1.7976931348623157E308 f_float: 3.4028235E38
        f_int32: 2147483647 f_int64: 9223372036854775807
        f_uint32: 4294967295 f_uint64: 18446744073709551615
        f_sint32: 2147483647 f_sint64: 9223372036854775807
        f_fixed32: 4294967295 f_fixed64: 18446744073709551615
        f_sfixed32: 2147483647 f_sfixed64: 9223372036854775807
        f_bool: true f_string: "ñandú 🚀" f_bytes: "\000\377\200"
        f_color: BLUE
        """,
    )

    @Test
    fun `negative zero`() = check(KAllScalars(f_double = -0.0, f_float = -0.0f), "f_double: -0.0 f_float: -0.0")

    @Test
    fun `random scalars match protobuf-java byte for byte`() {
        val random = Random(seed = 42)
        val descriptor = ProtobufJava.descriptor("krpc.test.AllScalars")
        fun field(name: String) = descriptor.findFieldByName(name)

        repeat(500) {
            val message = KAllScalars(
                f_double = random.nextDouble(-1e300, 1e300), f_float = random.nextFloat() * 1e30f - 5e29f,
                f_int32 = random.nextInt(), f_int64 = random.nextLong(),
                f_uint32 = random.nextInt(), f_uint64 = random.nextLong(),
                f_sint32 = random.nextInt(), f_sint64 = random.nextLong(),
                f_fixed32 = random.nextInt(), f_fixed64 = random.nextLong(),
                f_sfixed32 = random.nextInt(), f_sfixed64 = random.nextLong(),
                f_bool = random.nextBoolean(),
                f_string = (0 until random.nextInt(0, 20)).joinToString("") { CODE_POINTS.random(random) },
                f_bytes = random.nextBytes(random.nextInt(0, 20)),
                f_color = KColor.entries.random(random),
            )
            val expected = DynamicMessage.newBuilder(descriptor)
                .setField(field("f_double"), message.f_double)
                .setField(field("f_float"), message.f_float)
                .setField(field("f_int32"), message.f_int32)
                .setField(field("f_int64"), message.f_int64)
                .setField(field("f_uint32"), message.f_uint32)
                .setField(field("f_uint64"), message.f_uint64)
                .setField(field("f_sint32"), message.f_sint32)
                .setField(field("f_sint64"), message.f_sint64)
                .setField(field("f_fixed32"), message.f_fixed32)
                .setField(field("f_fixed64"), message.f_fixed64)
                .setField(field("f_sfixed32"), message.f_sfixed32)
                .setField(field("f_sfixed64"), message.f_sfixed64)
                .setField(field("f_bool"), message.f_bool)
                .setField(field("f_string"), message.f_string)
                .setField(field("f_bytes"), ByteString.copyFrom(message.f_bytes))
                .setField(field("f_color"), field("f_color").enumType.findValueByNumber(message.f_color.value))
                .build()

            assertCompatible("krpc.test.AllScalars", expected, message, message::encode, KAllScalars::decode)
        }
    }

    // --- repeated ---

    @Test
    fun `packed lists of every type including defaults`() = check(
        KRepeatedScalars(
            r_double = listOf(0.0, -1.5), r_float = listOf(0f, 2.5f),
            r_int32 = listOf(0, -1, Int.MAX_VALUE), r_int64 = listOf(Long.MIN_VALUE, 0),
            r_uint32 = listOf(-1, 0), r_uint64 = listOf(-1L),
            r_sint32 = listOf(-1, 1), r_sint64 = listOf(Long.MIN_VALUE),
            r_fixed32 = listOf(-1, 0x80), r_fixed64 = listOf(0x80L),
            r_sfixed32 = listOf(-2), r_sfixed64 = listOf(-2L),
            r_bool = listOf(false, true), r_string = listOf("", "b"), r_bytes = listOf(bytes(), bytes(1)),
            r_color = listOf(KColor.COLOR_UNSPECIFIED, KColor.BLUE, KColor.NEGATIVE),
            r_unpacked = listOf(0, 3),
        ),
        """
        r_double: [0, -1.5] r_float: [0, 2.5]
        r_int32: [0, -1, 2147483647] r_int64: [-9223372036854775808, 0]
        r_uint32: [4294967295, 0] r_uint64: [18446744073709551615]
        r_sint32: [-1, 1] r_sint64: [-9223372036854775808]
        r_fixed32: [4294967295, 128] r_fixed64: [128]
        r_sfixed32: [-2] r_sfixed64: [-2]
        r_bool: [false, true] r_string: ["", "b"] r_bytes: ["", "\001"]
        r_color: [COLOR_UNSPECIFIED, BLUE, NEGATIVE]
        r_unpacked: [0, 3]
        """,
    )

    @Test
    fun `proto2 packing rules`() = assertCompatible(
        "krpc.test.Legacy",
        ProtobufJava.fromText("krpc.test.Legacy", "unpacked: [1, 2] packed: [3, 4]"),
        KLegacy(unpacked = listOf(1, 2), packed = listOf(3, 4)),
        KLegacy(unpacked = listOf(1, 2), packed = listOf(3, 4))::encode,
        KLegacy::decode,
    )

    // --- presence ---

    @Test
    fun `present but empty submessages and well-known types`() = check(
        KPresence(child = KChild(), timestamp = ProtoTimestamp(), empty = ProtoEmpty(), empty_message = KEmptyMessage()),
        "child {} timestamp {} empty {} empty_message {}",
    )

    @Test
    fun `nested submessages`() = check(
        KPresence(child = KChild(name = "a", value = -1, nested = KChild.Nested(tags = listOf("x", "")))),
        """child { name: "a" value: -1 nested { tags: ["x", ""] } }""",
    )

    @Test
    fun `proto3 optional fields set to their default`() = check(
        KPresence(opt_int = 0, opt_string = "", opt_color = KColor.COLOR_UNSPECIFIED, opt_bytes = bytes()),
        """opt_int: 0 opt_string: "" opt_color: COLOR_UNSPECIFIED opt_bytes: """"",
    )

    @Test
    fun `wrappers holding their default value`() = check(
        KPresence(wrapped_string = "", wrapped_int = 0, wrapped_bytes = bytes()),
        "wrapped_string {} wrapped_int {} wrapped_bytes {}",
    )

    @Test
    fun `wrappers holding a value`() = check(
        KPresence(wrapped_string = "s", wrapped_int = -5, wrapped_bytes = bytes(1)),
        """wrapped_string { value: "s" } wrapped_int { value: -5 } wrapped_bytes { value: "\001" }""",
    )

    @Test
    fun `timestamp and any`() = check(
        KPresence(
            timestamp = ProtoTimestamp(seconds = -62135596800L, nanos = 999_999_999),
            any = ProtoAny(typeUrl = "type.googleapis.com/krpc.test.Child", value = KChild(name = "a").encode()),
        ),
        """
        timestamp { seconds: -62135596800 nanos: 999999999 }
        any { type_url: "type.googleapis.com/krpc.test.Child" value: "\n\001a" }
        """,
    )

    @Test
    fun `every oneof member, with default values`() {
        check(KPresence(choice = KPresence.Choice.TextOption("")), """text: """"")
        check(KPresence(choice = KPresence.Choice.NumberOption(0)), "number: 0")
        check(KPresence(choice = KPresence.Choice.ChildChoiceOption(KChild())), "child_choice {}")
        check(KPresence(choice = KPresence.Choice.NothingOption), "nothing {}")
        check(KPresence(choice = KPresence.Choice.DataOption(bytes())), """data: """"")
        check(KPresence(choice = KPresence.Choice.ColorChoiceOption(KColor.COLOR_UNSPECIFIED)), "color_choice: COLOR_UNSPECIFIED")
    }

    @Test
    fun `maps, compared as messages since entry order is not canonical`() = check(
        KPresence(
            counts = mapOf("" to 0, "a" to 1),
            children = mapOf(0 to KChild(), 7 to KChild(name = "seven")),
            colors = mapOf("x" to KColor.COLOR_UNSPECIFIED, "y" to KColor.BLUE),
            blobs = mapOf("b" to bytes(1, 2)),
        ),
        """
        counts { key: "" value: 0 } counts { key: "a" value: 1 }
        children { key: 0 value {} } children { key: 7 value { name: "seven" } }
        colors { key: "x" value: COLOR_UNSPECIFIED } colors { key: "y" value: BLUE }
        blobs { key: "b" value: "\001\002" }
        """,
        sameBytes = false,
    )

    // --- unknown fields ---

    @Test
    fun `protobuf-java on the new schema reads what krpc relays on the old one`() {
        val v2 = ProtobufJava.fromText(
            "krpc.test.v2.Profile",
            """
            name: "Ada" age: 36 state: SUSPENDED email: "ada@example.com" ids: [1, -1]
            address { city: "Barcelona" } attributes { key: "lang" value: "ca" }
            checksum: 18446744073709551615 score: 0.5 delta: -9
            """,
        )

        val relayed = ProfileV1.decode(v2.toByteArray()).encode()

        assertEquals(v2, ProtobufJava.parse("krpc.test.v2.Profile", relayed))
    }

    @Test
    fun `krpc on the new schema reads what protobuf-java relays on the old one`() {
        val v2 = ProfileV2(
            name = "Ada", state = ProfileV2.State.SUSPENDED, ids = listOf(1, -1),
            address = AddressV2(city = "Barcelona"), attributes = mapOf("lang" to "ca"), checksum = -1L, delta = -9,
        )

        val relayed = ProtobufJava.parse("krpc.test.v1.Profile", v2.encode()).toByteArray()

        assertEquals(v2, ProfileV2.decode(relayed))
    }

    private companion object {
        // Whole code points of 1 to 4 UTF-8 bytes (a lone half of a surrogate pair is not valid UTF-8).
        val CODE_POINTS = listOf("a", "Z", "9", "ñ", "€", "🚀")
    }
}
