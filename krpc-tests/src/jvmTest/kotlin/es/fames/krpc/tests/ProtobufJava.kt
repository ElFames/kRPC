package es.fames.krpc.tests

import com.google.protobuf.DescriptorProtos.FileDescriptorProto
import com.google.protobuf.DescriptorProtos.FileDescriptorSet
import com.google.protobuf.Descriptors.Descriptor
import com.google.protobuf.Descriptors.FileDescriptor
import com.google.protobuf.DynamicMessage
import com.google.protobuf.TextFormat
import java.io.File

/**
 * protobuf-java (Google's reference implementation) over the same descriptor protoc produced for
 * kodegen: the oracle the generated Kotlin code is checked against.
 */
object ProtobufJava {

    private val files: Map<String, FileDescriptor> by lazy {
        val path = System.getProperty("krpc.descriptorSet") ?: error("krpc.descriptorSet system property not set")
        val protos = FileDescriptorSet.parseFrom(File(path).readBytes()).fileList.associateBy { it.name }
        val built = mutableMapOf<String, FileDescriptor>()
        fun build(proto: FileDescriptorProto): FileDescriptor = built.getOrPut(proto.name) {
            val dependencies = proto.dependencyList.map { build(protos.getValue(it)) }.toTypedArray()
            FileDescriptor.buildFrom(proto, dependencies)
        }
        protos.values.forEach { build(it) }
        built
    }

    fun descriptor(fullName: String): Descriptor =
        files.values.firstNotNullOfOrNull { file -> file.messageTypes.firstOrNull { it.fullName == fullName } }
            ?: error("Message $fullName not found")

    /** Builds a message from text format, e.g. `f_int32: 5 f_string: "a"`. */
    fun fromText(fullName: String, text: String): DynamicMessage =
        DynamicMessage.newBuilder(descriptor(fullName)).also { TextFormat.merge(text, it) }.build()

    fun parse(fullName: String, bytes: ByteArray): DynamicMessage = DynamicMessage.parseFrom(descriptor(fullName), bytes)
}
