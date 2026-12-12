package es.fames.krpc.kodegen

import com.google.protobuf.DescriptorProtos.DescriptorProto
import com.google.protobuf.DescriptorProtos.EnumDescriptorProto
import com.google.protobuf.DescriptorProtos.EnumValueDescriptorProto
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto.Label
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto.Type
import com.google.protobuf.DescriptorProtos.FieldOptions
import com.google.protobuf.DescriptorProtos.FileDescriptorProto
import com.google.protobuf.DescriptorProtos.FileDescriptorSet
import com.google.protobuf.DescriptorProtos.MessageOptions
import com.google.protobuf.DescriptorProtos.MethodDescriptorProto
import com.google.protobuf.DescriptorProtos.OneofDescriptorProto
import com.google.protobuf.DescriptorProtos.ServiceDescriptorProto
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Unit tests of the generated source. Whether that source compiles and behaves (on JVM, Android and
 * iOS, and against protobuf-java) is covered by the krpc-tests module.
 */
class KotlinCodegenTest {

    // --- descriptor builders (what protoc would produce) ---

    private fun field(name: String, number: Int, type: Type, label: Label = Label.LABEL_OPTIONAL, typeName: String? = null) =
        FieldDescriptorProto.newBuilder().setName(name).setNumber(number).setType(type).setLabel(label)
            .apply { if (typeName != null) setTypeName(typeName) }

    private fun message(name: String, vararg fields: FieldDescriptorProto.Builder) =
        DescriptorProto.newBuilder().setName(name).apply { fields.forEach { addField(it) } }

    private fun file(name: String, syntax: String = "proto3", configure: FileDescriptorProto.Builder.() -> Unit) =
        FileDescriptorProto.newBuilder().setName(name).setPackage("test").setSyntax(syntax).apply(configure).build()

    /** One message per feature, plus a service. */
    private fun featuresFile() = file("features.proto") {
        addEnumType(
            EnumDescriptorProto.newBuilder().setName("Color")
                .addValue(EnumValueDescriptorProto.newBuilder().setName("COLOR_UNSPECIFIED").setNumber(0))
                .addValue(EnumValueDescriptorProto.newBuilder().setName("GREEN").setNumber(5))
        )
        addMessageType(message("Child", field("name", 1, Type.TYPE_STRING)))
        addMessageType(
            message(
                "Features",
                // Declared out of order on purpose: encode() must follow field numbers.
                field("count", 2, Type.TYPE_INT32),
                field("name", 1, Type.TYPE_STRING),
                field("child", 3, Type.TYPE_MESSAGE, typeName = ".test.Child"),
                field("color", 4, Type.TYPE_ENUM, typeName = ".test.Color"),
                field("ids", 5, Type.TYPE_INT32, Label.LABEL_REPEATED),
                field("loose", 6, Type.TYPE_INT32, Label.LABEL_REPEATED).setOptions(FieldOptions.newBuilder().setPacked(false)),
                field("children", 7, Type.TYPE_MESSAGE, Label.LABEL_REPEATED, ".test.Child"),
                field("opt", 8, Type.TYPE_SINT32).setProto3Optional(true).setOneofIndex(1),
                field("text", 9, Type.TYPE_STRING).setOneofIndex(0),
                field("other_child", 10, Type.TYPE_MESSAGE, typeName = ".test.Child").setOneofIndex(0),
                field("labels", 11, Type.TYPE_MESSAGE, Label.LABEL_REPEATED, ".test.Features.LabelsEntry"),
                field("wrapped", 12, Type.TYPE_MESSAGE, typeName = ".google.protobuf.StringValue"),
                field("checksum", 13, Type.TYPE_FIXED64),
            )
                .addOneofDecl(OneofDescriptorProto.newBuilder().setName("choice"))
                .addOneofDecl(OneofDescriptorProto.newBuilder().setName("_opt"))
                .addNestedType(
                    message("LabelsEntry", field("key", 1, Type.TYPE_STRING), field("value", 2, Type.TYPE_ENUM, typeName = ".test.Color"))
                        .setOptions(MessageOptions.newBuilder().setMapEntry(true))
                )
        )
        addMessageType(message("Blob", field("data", 1, Type.TYPE_BYTES)))
        addMessageType(message("Clash", field("unknownFields", 1, Type.TYPE_STRING)))
        addService(
            ServiceDescriptorProto.newBuilder().setName("FeatureService")
                .addMethod(MethodDescriptorProto.newBuilder().setName("Get").setInputType(".test.Child").setOutputType(".test.Features"))
                .addMethod(MethodDescriptorProto.newBuilder().setName("Watch").setInputType(".test.Child").setOutputType(".test.Features").setServerStreaming(true))
        )
    }

    private fun wrappersFile() = file("google/protobuf/wrappers.proto") {
        setPackage("google.protobuf")
        addMessageType(message("StringValue", field("value", 1, Type.TYPE_STRING)))
    }

    private fun legacyFile() = file("legacy.proto", syntax = "proto2") {
        addMessageType(message("Legacy", field("values", 1, Type.TYPE_INT32, Label.LABEL_REPEATED)))
    }

    private fun generate(generateImplementations: Boolean = true): String {
        val outputDir = Files.createTempDirectory("kodegen").toFile()
        val descriptorSet = FileDescriptorSet.newBuilder()
            .addFile(wrappersFile())
            .addFile(featuresFile())
            .addFile(legacyFile())
            .build()
        KotlinCodegen(descriptorSet, outputDir, generateImplementations).generate()
        return outputDir.walkTopDown().filter(File::isFile).sortedBy { it.name }.joinToString("\n") { it.readText() }
    }

    private val source by lazy { generate() }

    private fun assertContains(expected: String) = assertTrue(expected in source, "Expected:\n$expected\n\nin:\n$source")

    private fun assertNotContains(unexpected: String) = assertFalse(unexpected in source, "Unexpected:\n$unexpected\n\nin:\n$source")

    // --- snapshot ---

    /**
     * The whole generated source against a reviewed copy, so any change to the generator shows up in
     * the diff. After an intended change: delete the golden file, run the tests (it is rewritten and
     * the test fails once) and review the diff.
     */
    @Test
    fun `generated source matches the golden file`() {
        val golden = File("src/test/resources/golden/features.kt.txt")
        if (!golden.exists()) {
            golden.parentFile.mkdirs()
            golden.writeText(source)
            fail("Golden file written to ${golden.absolutePath}: review it and run the tests again")
        }
        assertEquals(golden.readText(), source)
    }

    // --- runtime split ---

    @Test
    fun `generated messages use krpc-core for serialization`() {
        assertContains("import es.fames.krpc.core.io.ProtoReader")
        assertContains("import es.fames.krpc.core.io.ProtoWriter")
    }

    @Test
    fun `without implementations only messages are generated and nothing references krpc-client`() {
        val source = generate(generateImplementations = false)

        assertTrue("class KFeatures" in source, source)
        assertFalse("KFeatureService" in source, source)
        assertFalse("es.fames.krpc.client" in source, source)
    }

    @Test
    fun `with implementations services and their client are generated on top of krpc-client`() {
        assertContains("interface KFeatureService")
        assertContains("class KFeatureServiceImpl")
        assertContains("import es.fames.krpc.client.sdk.GrpcClient")
    }

    // --- schema evolution: every parameter has a default ---

    @Test
    fun `every constructor parameter has a default`() {
        assertContains("public val count: Int = 0,")
        assertContains("public val name: String = \"\",")
        assertContains("public val color: KColor = KColor.COLOR_UNSPECIFIED,")
        assertContains("public val ids: List<Int> = emptyList(),")
        assertContains("public val labels: Map<String, KColor> = emptyMap(),")
        assertContains("public val checksum: Long = 0L,")
        assertContains("public val `data`: ByteArray = byteArrayOf(),")
    }

    @Test
    fun `decode builds the message with named arguments`() {
        assertContains("count = _count,")
        assertContains("unknownFields = __unknown.build(),")
    }

    // --- presence ---

    @Test
    fun `submessages and wrappers are nullable and default to null`() {
        assertContains("public val child: KChild? = null,")
        assertContains("public val wrapped: String? = null,")
    }

    @Test
    fun `a submessage is written whenever it is set, even if empty`() {
        assertContains("this.child?.let {\n      writer.writeMessage(3, it.encode())")
    }

    @Test
    fun `proto3 optional is a nullable field and not a oneof`() {
        assertContains("public val opt: Int? = null,")
        assertContains("writer.writeSInt32(8, it, always = true)")
        assertNotContains("sealed interface Opt")
    }

    @Test
    fun `a real oneof is a nullable sealed interface whose members are always written`() {
        assertContains("public val choice: Choice? = null,")
        assertContains("public sealed interface Choice")
        assertContains("public data class TextOption(")
        assertContains("writer.writeString(9, it.value, always = true)")
    }

    @Test
    fun `fields without presence skip their default`() {
        assertContains("writer.writeInt32(2, this.count)")
    }

    // --- unknown fields ---

    @Test
    fun `unknown fields are the last parameter, kept on decode and written back`() {
        assertContains("public val unknownFields: UnknownFields = UnknownFields.EMPTY,\n)")
        assertContains("else -> __unknown.add(reader.readUnknownField(__wire))")
        assertContains("writer.writeUnknownFields(this.unknownFields)")
    }

    @Test
    fun `a field named unknownFields pushes the message's own aside`() {
        assertContains("public val unknownFields: String = \"\",\n  public val protoUnknownFields: UnknownFields = UnknownFields.EMPTY,")
    }

    // --- encoding ---

    @Test
    fun `fields are written in field-number order`() {
        val encode = source.substringAfter("public data class KFeatures(").substringAfter("public fun encode()")
        assertTrue(encode.indexOf("writeString(1,") < encode.indexOf("writeInt32(2,"), encode)
    }

    @Test
    fun `proto3 repeated scalars are packed unless packed is false`() {
        assertContains("writer.writePacked(5, this.ids, ProtoWriter::writeInt32NoTag)")
        assertContains("this.loose.forEach { writer.writeInt32(6, it, always = true) }")
    }

    @Test
    fun `proto2 repeated scalars are not packed by default`() {
        assertContains("this.values.forEach { writer.writeInt32(1, it, always = true) }")
    }

    @Test
    fun `packable fields accept both packed and unpacked input`() {
        assertContains("5 -> if (__wire == 2) {\n            reader.readPacked { _ids.add(it.readInt32()) }\n          } else {\n            _ids.add(reader.readInt32())")
    }

    @Test
    fun `fixed64 uses its own wire encoding`() {
        assertContains("writer.writeFixed64(13, this.checksum)")
        assertContains("13 -> _checksum = reader.readFixed64()")
    }

    @Test
    fun `wrappers are read through readWrapper`() {
        assertContains("12 -> _wrapped = reader.readWrapper(\"\", ProtoReader::readString)")
    }

    // --- enums ---

    @Test
    fun `enum constants carry their number and fromValue maps it back`() {
        assertContains("GREEN(5),")
        assertContains("public fun fromValue(`value`: Int): KColor? = when (value) {")
        assertContains("5 -> GREEN")
        assertContains("writer.writeEnum(4, this.color.value)")
    }

    @Test
    fun `an unknown enum number is kept in the unknown fields`() {
        assertContains("if (__constant != null) _color = __constant else __unknown.addVarint(4, __number.toLong())")
    }

    // --- equality ---

    @Test
    fun `messages holding bytes compare them by content`() {
        val blob = source.substringAfter("public data class KBlob(").substringBefore("public companion object")
        assertTrue("ProtoEquality.equals(this.`data`, other.`data`)" in blob, blob)
    }

    @Test
    fun `messages without bytes keep the data class equality`() {
        val features = source.substringAfter("public data class KFeatures(").substringBefore("public companion object")
        assertFalse("override fun equals" in features, features)
    }
}
