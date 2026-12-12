package es.fames.krpc.kodegen

import com.google.protobuf.DescriptorProtos
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto
import com.google.protobuf.DescriptorProtos.FieldDescriptorProto.Type
import com.squareup.kotlinpoet.ANY
import com.squareup.kotlinpoet.BOOLEAN
import com.squareup.kotlinpoet.ClassName
import com.squareup.kotlinpoet.CodeBlock
import com.squareup.kotlinpoet.FileSpec
import com.squareup.kotlinpoet.FunSpec
import com.squareup.kotlinpoet.INT
import com.squareup.kotlinpoet.KModifier
import com.squareup.kotlinpoet.MAP
import com.squareup.kotlinpoet.ParameterSpec
import com.squareup.kotlinpoet.ParameterizedTypeName.Companion.parameterizedBy
import com.squareup.kotlinpoet.PropertySpec
import com.squareup.kotlinpoet.TypeName
import com.squareup.kotlinpoet.TypeSpec
import com.squareup.kotlinpoet.asTypeName
import java.io.File
import java.util.Locale

class KotlinCodegen(
    private val descriptorSet: DescriptorProtos.FileDescriptorSet,
    private val outputDir: File,
    private val generateImplementations: Boolean = true
) {
    private val typeRegistry = mutableMapOf<String, ClassName>()
    private val messageDescriptorMap = mutableMapOf<String, DescriptorProtos.DescriptorProto>()
    private val enumDescriptorMap = mutableMapOf<String, DescriptorProtos.EnumDescriptorProto>()

    /** Syntax of the file being generated: "proto2" (also when empty), "proto3" or "editions". */
    private var currentSyntax = "proto3"

    /**
     * Top-level generated types (messages, enums, services) are prefixed with "K" so they
     * never collide with Wire-generated classes of the same name/package published by other
     * artifacts (e.g. a shared gRPC core library). Nested types don't need the prefix since
     * they're only ever referenced qualified through their (already-prefixed) outer class.
     */
    private fun topLevelName(name: String) = "K$name"

    fun generate() {
        buildTypeRegistry()
        descriptorSet.fileList
            .filterNot { it.name.startsWith("google/protobuf") && it.name != "google/protobuf/empty.proto" }
            .forEach { generateFile(it) }
    }

    private fun buildTypeRegistry() {
        descriptorSet.fileList.forEach { file ->
            val javaPackage = file.options.javaPackage.takeIf { it.isNotBlank() } ?: file.`package`
            val prefix = if (file.`package`.isNotEmpty()) ".${file.`package`}" else ""

            file.messageTypeList.forEach { message ->
                registerMessage(message, javaPackage, prefix)
            }

            file.enumTypeList.forEach {
                typeRegistry["$prefix.${it.name}"] = ClassName(javaPackage, topLevelName(it.name))
                enumDescriptorMap["$prefix.${it.name}"] = it
            }

            file.serviceList.forEach {
                typeRegistry["$prefix.${it.name}"] = ClassName(javaPackage, topLevelName(it.name))
            }
        }
        typeRegistry[".google.protobuf.Any"] = PROTO_ANY_CLASS_NAME
        typeRegistry[".google.protobuf.Empty"] = PROTO_EMPTY_CLASS_NAME
        typeRegistry[".google.protobuf.Timestamp"] = PROTO_TIMESTAMP_CLASS_NAME
    }

    private fun registerMessage(descriptor: DescriptorProtos.DescriptorProto, javaPackage: String, parentFqName: String, parentClassName: ClassName? = null) {
        val fqName = "$parentFqName.${descriptor.name}"
        val className = parentClassName?.nestedClass(descriptor.name) ?: ClassName(
            javaPackage,
            topLevelName(descriptor.name)
        )

        typeRegistry[fqName] = className
        messageDescriptorMap[fqName] = descriptor

        descriptor.nestedTypeList.forEach { nested ->
            registerMessage(nested, javaPackage, fqName, className)
        }

        descriptor.enumTypeList.forEach { enumType ->
            typeRegistry["$fqName.${enumType.name}"] = className.nestedClass(enumType.name)
            enumDescriptorMap["$fqName.${enumType.name}"] = enumType
        }
    }

    private fun generateFile(file: DescriptorProtos.FileDescriptorProto) {
        // Skip generation for standard Google types that we map manually
        if (file.name == "google/protobuf/any.proto" || file.name == "google/protobuf/empty.proto") return

        currentSyntax = file.syntax.ifEmpty { "proto2" }
        val javaPackage = file.options.javaPackage.takeIf { it.isNotBlank() } ?: file.`package`
        val messagePrefix = if (file.`package`.isNotEmpty()) ".${file.`package`}" else ""
        if (file.options.javaMultipleFiles) {
            file.messageTypeList.forEach { FileSpec.Companion.builder(javaPackage, it.name).addType(generateMessage(it, "$messagePrefix.${it.name}")).build().writeTo(outputDir) }
            file.enumTypeList.forEach { FileSpec.Companion.builder(javaPackage, it.name).addType(generateEnum(it, resolveType("$messagePrefix.${it.name}"))).build().writeTo(outputDir) }
            if (generateImplementations) file.serviceList.forEach {
                val types = generateService(it, file.`package`)
                types.forEach { type ->
                    FileSpec.Companion.builder(javaPackage, type.name!!).addType(type).build().writeTo(outputDir)
                }
            }
        } else {
            val fileName = file.name.substringAfterLast('/').substringBeforeLast('.') + "Protokit"
            val fileSpec = FileSpec.Companion.builder(javaPackage, fileName)
            file.messageTypeList.forEach { fileSpec.addType(generateMessage(it, "$messagePrefix.${it.name}")) }
            file.enumTypeList.forEach { fileSpec.addType(generateEnum(it, resolveType("$messagePrefix.${it.name}"))) }
            if (generateImplementations) file.serviceList.forEach {
                val types = generateService(it, file.`package`)
                types.forEach { fileSpec.addType(it) }
            }
            fileSpec.build().writeTo(outputDir)
        }
    }

    // region Messages

    /**
     * A generated message is a data class whose constructor parameters all have a default, so adding
     * a field to the `.proto` never breaks the code that builds the message:
     *
     * - real `oneof`s first (`null` = none set), then the regular fields in declaration order, then
     *   [UNKNOWN_FIELDS] (the fields this schema doesn't know, written back on encode).
     * - Fields with presence are nullable and default to `null`: submessages (including the
     *   well-known types), `google.protobuf.*Value` wrappers and proto3 `optional` fields.
     * - Fields without presence default to the proto3 default (`0`, `""`, `false`, empty bytes,
     *   the enum's first value, empty list/map).
     */
    private fun generateMessage(descriptor: DescriptorProtos.DescriptorProto, fqName: String): TypeSpec {
        val className = resolveType(fqName)
        val oneofs = realOneofs(descriptor)
        val regularFields = descriptor.fieldList.filterNot(::isRealOneofMember)
        val unknownFieldsName = unknownFieldsPropertyName(descriptor)

        val builder = TypeSpec.Companion.classBuilder(className).addModifiers(KModifier.DATA)

        descriptor.nestedTypeList.filter { !it.options.mapEntry }.forEach {
            builder.addType(generateMessage(it, "$fqName.${it.name}"))
        }
        descriptor.enumTypeList.forEach { builder.addType(generateEnum(it, className.nestedClass(it.name))) }

        val constructor = FunSpec.Companion.constructorBuilder()

        oneofs.forEach { oneof ->
            builder.addType(generateOneofType(oneof, className))
            val type = oneof.className(className).copy(nullable = true)
            constructor.addParameter(ParameterSpec.builder(oneof.propertyName, type).defaultValue("null").build())
            builder.addProperty(PropertySpec.Companion.builder(oneof.propertyName, type).initializer("%N", oneof.propertyName).build())
        }

        regularFields.forEach { field ->
            val name = field.propertyName()
            val type = propertyType(field)
            constructor.addParameter(ParameterSpec.builder(name, type).defaultValue(defaultValue(field)).build())
            builder.addProperty(PropertySpec.Companion.builder(name, type).initializer("%N", name).build())
        }

        constructor.addParameter(ParameterSpec.builder(unknownFieldsName, UNKNOWN_FIELDS).defaultValue("%T.EMPTY", UNKNOWN_FIELDS).build())
        builder.addProperty(PropertySpec.Companion.builder(unknownFieldsName, UNKNOWN_FIELDS).initializer("%N", unknownFieldsName).build())

        if (regularFields.any(::holdsBytes)) {
            val properties = oneofs.map { it.propertyName } + regularFields.map { it.propertyName() } + unknownFieldsName
            addContentEquality(builder, className, properties)
        }

        return builder.primaryConstructor(constructor.build())
            .addFunction(generateEncodeMethod(descriptor, oneofs, unknownFieldsName, className))
            .addType(generateDecodeCompanion(descriptor, oneofs, unknownFieldsName, className))
            .build()
    }

    private fun generateOneofType(oneof: Oneof, messageClassName: ClassName): TypeSpec {
        val oneofClassName = oneof.className(messageClassName)
        val sealedInterface = TypeSpec.Companion.interfaceBuilder(oneofClassName).addModifiers(KModifier.SEALED)

        oneof.fields.forEach { field ->
            val caseClassName = oneofCaseClassName(oneofClassName, field)
            val caseClass = if (isEmptyMessage(field)) {
                TypeSpec.Companion.objectBuilder(caseClassName).addSuperinterface(oneofClassName)
            } else {
                val valueType = elementType(field)
                TypeSpec.Companion.classBuilder(caseClassName)
                    .addModifiers(KModifier.DATA)
                    .addSuperinterface(oneofClassName)
                    .primaryConstructor(FunSpec.Companion.constructorBuilder().addParameter("value", valueType).build())
                    .addProperty(PropertySpec.Companion.builder("value", valueType).initializer("value").build())
                    .apply { if (holdsBytes(field)) addContentEquality(this, caseClassName, listOf("value")) }
            }
            sealedInterface.addType(caseClass.build())
        }
        return sealedInterface.build()
    }

    /** equals/hashCode comparing `ByteArray`s by content (data classes compare them by reference). */
    private fun addContentEquality(builder: TypeSpec.Builder, className: ClassName, properties: List<String>) {
        val equalsBody = CodeBlock.builder()
            .addStatement("if (this === other) return true")
            .addStatement("if (other !is %T) return false", className)
            .add("return ")
        properties.forEachIndexed { index, property ->
            if (index > 0) equalsBody.add(" &&\n    ")
            equalsBody.add("%T.equals(this.%N, other.%N)", PROTO_EQUALITY, property, property)
        }
        builder.addFunction(
            FunSpec.Companion.builder("equals")
                .addModifiers(KModifier.OVERRIDE)
                .addParameter("other", ANY.copy(nullable = true))
                .returns(BOOLEAN)
                .addCode(equalsBody.add("\n").build())
                .build()
        )

        val hashCodeBody = CodeBlock.builder().addStatement("var result = 0")
        properties.forEach { hashCodeBody.addStatement("result = 31 * result + %T.hashCode(this.%N)", PROTO_EQUALITY, it) }
        builder.addFunction(
            FunSpec.Companion.builder("hashCode")
                .addModifiers(KModifier.OVERRIDE)
                .returns(INT)
                .addCode(hashCodeBody.addStatement("return result").build())
                .build()
        )
    }

    private fun generateEnum(descriptor: DescriptorProtos.EnumDescriptorProto, enumClassName: ClassName): TypeSpec {
        val enumClass = TypeSpec.Companion.enumBuilder(enumClassName)
            .primaryConstructor(FunSpec.Companion.constructorBuilder().addParameter("value", INT).build())
            .addProperty(PropertySpec.Companion.builder("value", INT).initializer("value").build())
        descriptor.valueList.forEach {
            enumClass.addEnumConstant(it.name, TypeSpec.Companion.anonymousClassBuilder().addSuperclassConstructorParameter("%L", it.number).build())
        }

        // With allow_alias several constants share a number: the first one wins, as in protobuf-java.
        val fromValue = CodeBlock.builder().beginControlFlow("return when (value)")
        descriptor.valueList.distinctBy { it.number }.forEach { fromValue.addStatement("%L -> %N", it.number, it.name) }
        fromValue.addStatement("else -> null").endControlFlow()

        return enumClass.addType(
            TypeSpec.Companion.companionObjectBuilder()
                .addFunction(
                    FunSpec.Companion.builder("fromValue")
                        .addKdoc("The constant with this number, or null if this version of the `.proto` doesn't define it.")
                        .addParameter("value", INT)
                        .returns(enumClassName.copy(nullable = true))
                        .addCode(fromValue.build())
                        .build()
                )
                .build()
        ).build()
    }

    // endregion

    // region Encode

    /** Fields are written in field-number order and unknown fields last, like protobuf-java. */
    private fun generateEncodeMethod(
        descriptor: DescriptorProtos.DescriptorProto,
        oneofs: List<Oneof>,
        unknownFieldsName: String,
        className: ClassName,
    ): FunSpec {
        val body = CodeBlock.Companion.builder()
        body.addStatement("val writer = %T()", PROTO_WRITER)

        descriptor.fieldList.sortedBy { it.number }.forEach { field ->
            val oneof = oneofs.firstOrNull { field in it.fields }
            when {
                oneof != null -> writeOneofMember(body, oneof, field, className)
                isMap(field) -> writeMapField(body, field)
                isRepeated(field) -> writeRepeatedField(body, field)
                propertyType(field).isNullable -> {
                    body.beginControlFlow("this.%N?.let", field.propertyName())
                    body.addStatement("%L", writeValue("writer", field, field.number, "it", always = true))
                    body.endControlFlow()
                }
                else -> body.addStatement("%L", writeValue("writer", field, field.number, CodeBlock.of("this.%N", field.propertyName()), always = false))
            }
        }

        body.addStatement("writer.writeUnknownFields(this.%N)", unknownFieldsName)
        body.addStatement("return writer.toByteArray()")
        return FunSpec.Companion.builder("encode").returns(ByteArray::class).addCode(body.build()).build()
    }

    /** A oneof member is always written when set, even with its type's default value. */
    private fun writeOneofMember(body: CodeBlock.Builder, oneof: Oneof, field: FieldDescriptorProto, className: ClassName) {
        val caseClassName = oneofCaseClassName(oneof.className(className), field)
        if (isEmptyMessage(field)) {
            body.addStatement("if (this.%N == %T) writer.writeMessage(%L, ByteArray(0))", oneof.propertyName, caseClassName, field.number)
        } else {
            body.beginControlFlow("(this.%N as? %T)?.let", oneof.propertyName, caseClassName)
            body.addStatement("%L", writeValue("writer", field, field.number, "it.value", always = true))
            body.endControlFlow()
        }
    }

    /** Each entry is a nested message with the key as field 1 and the value as field 2, both always written. */
    private fun writeMapField(body: CodeBlock.Builder, field: FieldDescriptorProto) {
        val (keyField, valueField) = mapEntryFields(field)
        body.beginControlFlow("this.%N.forEach { (key, value) ->", field.propertyName())
        body.addStatement("val entry = %T()", PROTO_WRITER)
        body.addStatement("%L", writeValue("entry", keyField, 1, "key", always = true))
        body.addStatement("%L", writeValue("entry", valueField, 2, "value", always = true))
        body.addStatement("writer.writeMessage(%L, entry.toByteArray())", field.number)
        body.endControlFlow()
    }

    private fun writeRepeatedField(body: CodeBlock.Builder, field: FieldDescriptorProto) {
        val name = field.propertyName()
        if (isPacked(field)) {
            if (field.type == Type.TYPE_ENUM) {
                body.addStatement("writer.writePacked(%L, this.%N) { writeEnumNoTag(it.value) }", field.number, name)
            } else {
                body.addStatement("writer.writePacked(%L, this.%N, %T::write%LNoTag)", field.number, name, PROTO_WRITER, scalarSuffix(field.type))
            }
        } else {
            body.addStatement("this.%N.forEach { %L }", name, writeValue("writer", field, field.number, "it", always = true))
        }
    }

    /** Statement writing [value] (a Kotlin expression of the field's element type) as field [number]. */
    private fun writeValue(writer: String, field: FieldDescriptorProto, number: Int, value: Any, always: Boolean): CodeBlock {
        val alwaysArg = if (always) ", always = true" else ""
        return when (field.type) {
            Type.TYPE_MESSAGE -> {
                val wrapped = GOOGLE_WRAPPER_PROTO_TYPES[field.typeName]
                if (wrapped != null) {
                    // A wrapper is a message whose field 1 follows implicit presence.
                    CodeBlock.of("%L.writeMessage(%L, %T().apply { write%L(1, %L) }.toByteArray())", writer, number, PROTO_WRITER, scalarSuffix(wrapped), value)
                } else {
                    CodeBlock.of("%L.writeMessage(%L, %L.encode())", writer, number, value)
                }
            }
            Type.TYPE_ENUM -> CodeBlock.of("%L.writeEnum(%L, %L.value$alwaysArg)", writer, number, value)
            else -> CodeBlock.of("%L.write%L(%L, %L$alwaysArg)", writer, scalarSuffix(field.type), number, value)
        }
    }

    // endregion

    // region Decode

    private fun generateDecodeCompanion(
        descriptor: DescriptorProtos.DescriptorProto,
        oneofs: List<Oneof>,
        unknownFieldsName: String,
        className: ClassName,
    ): TypeSpec {
        val regularFields = descriptor.fieldList.filterNot(::isRealOneofMember)
        val body = CodeBlock.Companion.builder()

        // Locals are prefixed ("_field", "__tag") so they can't clash with a field name or the reader.
        regularFields.forEach { field ->
            val keyword = if (isMap(field) || isRepeated(field)) "val" else "var"
            body.addStatement("$keyword %N: %T = %L", field.localName(), localType(field), localInitialValue(field))
        }
        oneofs.forEach { body.addStatement("var %N: %T = null", "_${it.propertyName}", it.className(className).copy(nullable = true)) }
        body.addStatement("val __unknown = %T.Builder()", UNKNOWN_FIELDS)

        body.beginControlFlow("while (true)")
        body.addStatement("val (__tag, __wire) = reader.readTag() ?: break")
        body.beginControlFlow("when (__tag)")

        descriptor.fieldList.forEach { field ->
            val oneof = oneofs.firstOrNull { field in it.fields }
            when {
                oneof != null -> readOneofMember(body, oneof, field, className)
                isMap(field) -> readMapField(body, field)
                isRepeated(field) -> readRepeatedField(body, field)
                field.type == Type.TYPE_ENUM -> {
                    body.beginControlFlow("%L ->", field.number)
                    readEnum(body, field, "reader") { CodeBlock.of("%N = %L", field.localName(), it) }
                    body.endControlFlow()
                }
                else -> body.addStatement("%L -> %N = %L", field.number, field.localName(), readValue(field, "reader"))
            }
        }

        body.addStatement("else -> __unknown.add(reader.readUnknownField(__wire))")
        body.endControlFlow() // when
        body.endControlFlow() // while

        val arguments = oneofs.map { CodeBlock.of("%N = %N", it.propertyName, "_${it.propertyName}") } +
            regularFields.map { CodeBlock.of("%N = %N", it.propertyName(), it.localName()) } +
            CodeBlock.of("%N = __unknown.build()", unknownFieldsName)
        body.add("return %T(\n", className).indent()
        arguments.forEach { body.add("%L,\n", it) }
        body.unindent().add(")\n")

        return TypeSpec.Companion.companionObjectBuilder()
            .addFunction(FunSpec.Companion.builder("decode").addParameter("bytes", ByteArray::class).returns(className).addStatement("return decode(%T(bytes))", PROTO_READER).build())
            .addFunction(FunSpec.Companion.builder("decode").addParameter("reader", PROTO_READER).returns(className).addCode(body.build()).build())
            .build()
    }

    private fun readOneofMember(body: CodeBlock.Builder, oneof: Oneof, field: FieldDescriptorProto, className: ClassName) {
        val local = "_${oneof.propertyName}"
        val caseClassName = oneofCaseClassName(oneof.className(className), field)
        body.beginControlFlow("%L ->", field.number)
        when {
            isEmptyMessage(field) -> {
                body.addStatement("reader.skip(__wire)")
                body.addStatement("%N = %T", local, caseClassName)
            }
            field.type == Type.TYPE_ENUM -> readEnum(body, field, "reader") { CodeBlock.of("%N = %T(%L)", local, caseClassName, it) }
            else -> body.addStatement("%N = %T(%L)", local, caseClassName, readValue(field, "reader"))
        }
        body.endControlFlow()
    }

    /** Missing key/value take their type's default, as protobuf requires. */
    private fun readMapField(body: CodeBlock.Builder, field: FieldDescriptorProto) {
        val (keyField, valueField) = mapEntryFields(field)
        body.beginControlFlow("%L ->", field.number)
        body.addStatement("val __entry = reader.readObject()")
        body.addStatement("var __key: %T = %L", elementType(keyField), mapEntryDefault(keyField))
        body.addStatement("var __value: %T = %L", elementType(valueField), mapEntryDefault(valueField))
        body.beginControlFlow("while (true)")
        body.addStatement("val (__entryTag, __entryWire) = __entry.readTag() ?: break")
        body.beginControlFlow("when (__entryTag)")
        body.addStatement("1 -> __key = %L", readValue(keyField, "__entry"))
        if (valueField.type == Type.TYPE_ENUM) {
            // An unknown enum value falls back to the default: there's nowhere to keep it inside a map.
            val enumType = resolveType(valueField.typeName)
            body.addStatement("2 -> __value = %T.fromValue(__entry.readEnum()) ?: %L", enumType, mapEntryDefault(valueField))
        } else {
            body.addStatement("2 -> __value = %L", readValue(valueField, "__entry"))
        }
        body.addStatement("else -> __entry.skip(__entryWire)")
        body.endControlFlow()
        body.endControlFlow()
        body.addStatement("%N[__key] = __value", field.localName())
        body.endControlFlow()
    }

    /** Packable fields accept both the packed form (wire type 2) and one tag per value, as protobuf requires. */
    private fun readRepeatedField(body: CodeBlock.Builder, field: FieldDescriptorProto) {
        val local = field.localName()
        val add = { value: CodeBlock -> CodeBlock.of("%N.add(%L)", local, value) }
        when {
            field.type == Type.TYPE_ENUM -> {
                body.beginControlFlow("%L -> if (__wire == %L)", field.number, WIRE_LENGTH_DELIMITED)
                body.beginControlFlow("reader.readPacked { packed ->")
                readEnum(body, field, "packed", add)
                body.endControlFlow()
                body.nextControlFlow("else")
                readEnum(body, field, "reader", add)
                body.endControlFlow()
            }
            isPackable(field) -> {
                body.beginControlFlow("%L -> if (__wire == %L)", field.number, WIRE_LENGTH_DELIMITED)
                body.addStatement("reader.readPacked { %L }", add(readValue(field, "it")))
                body.nextControlFlow("else")
                body.addStatement("%L", add(readValue(field, "reader")))
                body.endControlFlow()
            }
            else -> body.addStatement("%L -> %L", field.number, add(readValue(field, "reader")))
        }
    }

    /**
     * Reads an enum value and hands the constant to [assign]. A number this version of the `.proto`
     * doesn't define is kept in the unknown fields, so re-encoding the message sends it back intact.
     */
    private fun readEnum(body: CodeBlock.Builder, field: FieldDescriptorProto, reader: String, assign: (CodeBlock) -> CodeBlock) {
        body.addStatement("val __number = %L.readEnum()", reader)
        body.addStatement("val __constant = %T.fromValue(__number)", resolveType(field.typeName))
        body.addStatement("if (__constant != null) %L else __unknown.addVarint(%L, __number.toLong())", assign(CodeBlock.of("__constant")), field.number)
    }

    /** Expression reading one value of [field]'s element type from [reader]. Not for enums. */
    private fun readValue(field: FieldDescriptorProto, reader: String): CodeBlock = when (field.type) {
        Type.TYPE_MESSAGE -> {
            val wrapped = GOOGLE_WRAPPER_PROTO_TYPES[field.typeName]
            if (wrapped != null) {
                CodeBlock.of("%L.readWrapper(%L, %T::read%L)", reader, primitiveDefault(getPrimitiveTypeName(wrapped)), PROTO_READER, scalarSuffix(wrapped))
            } else {
                CodeBlock.of("%T.decode(%L.readObject())", resolveType(field.typeName), reader)
            }
        }
        Type.TYPE_ENUM -> error("Enums are read through readEnum()")
        else -> CodeBlock.of("%L.read%L()", reader, scalarSuffix(field.type))
    }

    // endregion

    // region Services

    private fun generateService(descriptor: DescriptorProtos.ServiceDescriptorProto, pkg: String): List<TypeSpec> {
        val serviceName = descriptor.name
        val serviceInterface = resolveType(".$pkg.$serviceName")
        val interfaceBuilder = TypeSpec.Companion.interfaceBuilder(serviceInterface)

        val clientImpl = if (generateImplementations) {
            TypeSpec.Companion.classBuilder("${serviceInterface.simpleName}Impl").addSuperinterface(serviceInterface)
                .primaryConstructor(FunSpec.Companion.constructorBuilder().addParameter("client", PROTO_CLIENT_CLASS_NAME).build())
                .addProperty(PropertySpec.Companion.builder("client", PROTO_CLIENT_CLASS_NAME, KModifier.PRIVATE).initializer("client").build())
        } else null

        descriptor.methodList.forEach { method ->
            val req = resolveType(method.inputType)
            val res = resolveType(method.outputType)
            val urlPath = if (pkg.isNotEmpty()) "/$pkg.$serviceName/${method.name}" else "/$serviceName/${method.name}"
            val sanitizedUrlPath = sanitizeMethod(urlPath)
            val nullableLong = Long::class.asTypeName().copy(nullable = true)

            val isClientStreaming = method.clientStreaming
            val isServerStreaming = method.serverStreaming

            when {
                isClientStreaming && isServerStreaming -> {
                    // Bidi
                    interfaceBuilder.addFunction(
                        FunSpec.Companion.builder(method.name.lowercaseFirst())
                        .addModifiers(KModifier.ABSTRACT, KModifier.SUSPEND)
                        .addParameter("requests", FLOW_CLASS_NAME.parameterizedBy(req))
                        .addParameter(
                            ParameterSpec.Companion.builder("timeoutMillis", nullableLong)
                                .defaultValue("null")
                                .build()
                        )
                        .returns(STREAM_RESPONSE_CLASS_NAME.parameterizedBy(res))
                        .build())

                    clientImpl?.addFunction(
                        FunSpec.Companion.builder(method.name.lowercaseFirst())
                        .addModifiers(KModifier.OVERRIDE, KModifier.SUSPEND)
                        .addParameter("requests", FLOW_CLASS_NAME.parameterizedBy(req))
                        .addParameter("timeoutMillis", nullableLong)
                        .returns(STREAM_RESPONSE_CLASS_NAME.parameterizedBy(res))
                        .addCode(
                            "return client.bidiStreaming(%S, requests, { it.encode() }, { %T.decode(it) }, timeoutMillis)",
                            sanitizedUrlPath,
                            res
                        )
                        .build())
                }
                isClientStreaming -> {
                    // Client streaming
                    interfaceBuilder.addFunction(
                        FunSpec.Companion.builder(method.name.lowercaseFirst())
                        .addModifiers(KModifier.ABSTRACT, KModifier.SUSPEND)
                        .addParameter("requests", FLOW_CLASS_NAME.parameterizedBy(req))
                        .addParameter(
                            ParameterSpec.Companion.builder("timeoutMillis", nullableLong)
                                .defaultValue("null")
                                .build()
                        )
                        .returns(RESPONSE_CLASS_NAME.parameterizedBy(res))
                        .build())

                    clientImpl?.addFunction(
                        FunSpec.Companion.builder(method.name.lowercaseFirst())
                        .addModifiers(KModifier.OVERRIDE, KModifier.SUSPEND)
                        .addParameter("requests", FLOW_CLASS_NAME.parameterizedBy(req))
                        .addParameter("timeoutMillis", nullableLong)
                        .returns(RESPONSE_CLASS_NAME.parameterizedBy(res))
                        .addCode(
                            "return client.clientStreaming(%S, requests, { it.encode() }, { %T.decode(it) }, timeoutMillis)",
                            sanitizedUrlPath,
                            res
                        )
                        .build())
                }
                isServerStreaming -> {
                    // Server streaming
                    interfaceBuilder.addFunction(
                        FunSpec.Companion.builder(method.name.lowercaseFirst())
                        .addModifiers(KModifier.ABSTRACT, KModifier.SUSPEND)
                        .addParameter("request", req)
                        .addParameter(
                            ParameterSpec.Companion.builder("timeoutMillis", nullableLong)
                                .defaultValue("null")
                                .build()
                        )
                        .returns(STREAM_RESPONSE_CLASS_NAME.parameterizedBy(res))
                        .build())

                    clientImpl?.addFunction(
                        FunSpec.Companion.builder(method.name.lowercaseFirst())
                        .addModifiers(KModifier.OVERRIDE, KModifier.SUSPEND)
                        .addParameter("request", req)
                        .addParameter("timeoutMillis", nullableLong)
                        .returns(STREAM_RESPONSE_CLASS_NAME.parameterizedBy(res))
                        .addCode(
                            "return client.serverStreaming(%S, request, { it.encode() }, { %T.decode(it) }, timeoutMillis)",
                            sanitizedUrlPath,
                            res
                        )
                        .build())
                }
                else -> {
                    // Unary
                    interfaceBuilder.addFunction(
                        FunSpec.Companion.builder(method.name.lowercaseFirst())
                        .addModifiers(KModifier.ABSTRACT, KModifier.SUSPEND)
                        .addParameter("request", req)
                        .addParameter(
                            ParameterSpec.Companion.builder("timeoutMillis", nullableLong)
                                .defaultValue("null")
                                .build()
                        )
                        .returns(RESPONSE_CLASS_NAME.parameterizedBy(res))
                        .build())

                    clientImpl?.addFunction(
                        FunSpec.Companion.builder(method.name.lowercaseFirst())
                        .addModifiers(KModifier.OVERRIDE, KModifier.SUSPEND)
                        .addParameter("request", req)
                        .addParameter("timeoutMillis", nullableLong)
                        .returns(RESPONSE_CLASS_NAME.parameterizedBy(res))
                        .addCode(
                            "return client.unary(%S, request, { it.encode() }, { %T.decode(it) }, timeoutMillis)",
                            sanitizedUrlPath,
                            res
                        )
                        .build())
                }
            }
        }

        return listOfNotNull(interfaceBuilder.build(), clientImpl?.build())
    }

    // endregion

    // region Field model

    /** A user-declared oneof; proto3 `optional` fields live in synthetic oneofs, which are not real ones. */
    private class Oneof(val propertyName: String, val typeName: String, val fields: List<FieldDescriptorProto>) {
        fun className(messageClassName: ClassName): ClassName = messageClassName.nestedClass(typeName)
    }

    private fun realOneofs(descriptor: DescriptorProtos.DescriptorProto): List<Oneof> =
        descriptor.oneofDeclList.mapIndexedNotNull { index, decl ->
            val members = descriptor.fieldList.filter { isRealOneofMember(it) && it.oneofIndex == index }
            if (members.isEmpty()) null else Oneof(decl.name.lowercaseFirst(), decl.name.toPascalCase(), members)
        }

    private fun isRealOneofMember(field: FieldDescriptorProto): Boolean = field.hasOneofIndex() && !field.proto3Optional

    private fun oneofCaseClassName(oneofClassName: ClassName, field: FieldDescriptorProto): ClassName =
        oneofClassName.nestedClass(field.name.toPascalCase() + "Option")

    private fun FieldDescriptorProto.propertyName(): String = name.lowercaseFirst()

    private fun FieldDescriptorProto.localName(): String = "_" + propertyName()

    /** "unknownFields", unless the message already has a field with that name. */
    private fun unknownFieldsPropertyName(descriptor: DescriptorProtos.DescriptorProto): String {
        val taken = descriptor.fieldList.map { it.propertyName() } + descriptor.oneofDeclList.map { it.name.lowercaseFirst() }
        return if ("unknownFields" in taken) "protoUnknownFields" else "unknownFields"
    }

    private fun isMap(field: FieldDescriptorProto): Boolean {
        return field.label == FieldDescriptorProto.Label.LABEL_REPEATED &&
               field.type == Type.TYPE_MESSAGE &&
               messageDescriptorMap[field.typeName]?.options?.mapEntry == true
    }

    private fun isRepeated(field: FieldDescriptorProto): Boolean =
        field.label == FieldDescriptorProto.Label.LABEL_REPEATED && !isMap(field)

    private fun mapEntryFields(field: FieldDescriptorProto): Pair<FieldDescriptorProto, FieldDescriptorProto> {
        val entry = messageDescriptorMap[field.typeName]!!
        return entry.fieldList.first { it.number == 1 } to entry.fieldList.first { it.number == 2 }
    }

    /** A message type without fields (e.g. google.protobuf.Empty): as a oneof member it's an `object`. */
    private fun isEmptyMessage(field: FieldDescriptorProto): Boolean =
        field.type == Type.TYPE_MESSAGE && messageDescriptorMap[field.typeName]?.fieldList?.isEmpty() == true

    /** Scalar numeric/bool/enum types: the only ones protobuf allows to be packed. */
    private fun isPackable(field: FieldDescriptorProto): Boolean = when (field.type) {
        Type.TYPE_STRING, Type.TYPE_BYTES, Type.TYPE_MESSAGE, Type.TYPE_GROUP -> false
        else -> true
    }

    /** proto3 and editions pack repeated scalars unless `[packed = false]`; proto2 only with `[packed = true]`. */
    private fun isPacked(field: FieldDescriptorProto): Boolean {
        if (!isPackable(field)) return false
        return if (currentSyntax == "proto2") field.options.packed else !field.options.hasPacked() || field.options.packed
    }

    /** Whether the field's Kotlin type contains a `ByteArray`, which needs content equality. */
    private fun holdsBytes(field: FieldDescriptorProto): Boolean = when {
        isMap(field) -> mapEntryFields(field).let { (key, value) -> holdsBytes(key) || holdsBytes(value) }
        else -> field.type == Type.TYPE_BYTES || field.typeName == ".google.protobuf.BytesValue"
    }

    /** Type of the public property / constructor parameter. */
    private fun propertyType(field: FieldDescriptorProto): TypeName = when {
        isMap(field) -> {
            val (key, value) = mapEntryFields(field)
            MAP.parameterizedBy(elementType(key), elementType(value))
        }
        isRepeated(field) -> LIST.parameterizedBy(elementType(field))
        field.type == Type.TYPE_MESSAGE || field.proto3Optional -> elementType(field).copy(nullable = true)
        else -> elementType(field)
    }

    /** Type of the decode() local, mutable for collections. */
    private fun localType(field: FieldDescriptorProto): TypeName = when {
        isMap(field) -> {
            val (key, value) = mapEntryFields(field)
            MUTABLE_MAP.parameterizedBy(elementType(key), elementType(value))
        }
        isRepeated(field) -> MUTABLE_LIST.parameterizedBy(elementType(field))
        else -> propertyType(field)
    }

    /** Type of one value: a list element, a map key/value, a oneof member or a singular field (non-null). */
    private fun elementType(field: FieldDescriptorProto): TypeName = when (field.type) {
        Type.TYPE_MESSAGE -> GOOGLE_WRAPPER_PROTO_TYPES[field.typeName]?.let { getPrimitiveTypeName(it).copy(nullable = true) }
            ?: resolveType(field.typeName)
        Type.TYPE_ENUM -> resolveType(field.typeName)
        else -> getPrimitiveTypeName(field.type)
    }

    private fun defaultValue(field: FieldDescriptorProto): CodeBlock = when {
        isMap(field) -> CodeBlock.of("emptyMap()")
        isRepeated(field) -> CodeBlock.of("emptyList()")
        propertyType(field).isNullable -> CodeBlock.of("null")
        field.type == Type.TYPE_ENUM -> enumDefault(field)
        else -> CodeBlock.of("%L", primitiveDefault(getPrimitiveTypeName(field.type)))
    }

    private fun localInitialValue(field: FieldDescriptorProto): CodeBlock = when {
        isMap(field) -> CodeBlock.of("mutableMapOf()")
        isRepeated(field) -> CodeBlock.of("mutableListOf()")
        else -> defaultValue(field)
    }

    /** Default of a map key/value when the entry omits it: a message value is the message with all defaults. */
    private fun mapEntryDefault(field: FieldDescriptorProto): CodeBlock = when (field.type) {
        Type.TYPE_MESSAGE -> if (field.typeName in GOOGLE_WRAPPER_PROTO_TYPES) CodeBlock.of("null") else CodeBlock.of("%T()", resolveType(field.typeName))
        Type.TYPE_ENUM -> enumDefault(field)
        else -> CodeBlock.of("%L", primitiveDefault(getPrimitiveTypeName(field.type)))
    }

    /** The first declared constant, which proto3 requires to be the zero value. */
    private fun enumDefault(field: FieldDescriptorProto): CodeBlock {
        val enumDescriptor = enumDescriptorMap[field.typeName] ?: error("Enum '${field.typeName}' not found")
        return CodeBlock.of("%T.%N", resolveType(field.typeName), enumDescriptor.valueList.first().name)
    }

    private fun primitiveDefault(type: TypeName): String = when (type) {
        Double::class.asTypeName() -> "0.0"
        Float::class.asTypeName() -> "0.0f"
        Long::class.asTypeName() -> "0L"
        Boolean::class.asTypeName() -> "false"
        String::class.asTypeName() -> "\"\""
        ByteArray::class.asTypeName() -> "byteArrayOf()"
        else -> "0"
    }

    /** Suffix of the ProtoWriter/ProtoReader methods for a scalar type: write<Suffix>, read<Suffix>, write<Suffix>NoTag. */
    private fun scalarSuffix(type: Type): String = when (type) {
        Type.TYPE_DOUBLE -> "Double"
        Type.TYPE_FLOAT -> "Float"
        Type.TYPE_INT64 -> "Int64"
        Type.TYPE_UINT64 -> "UInt64"
        Type.TYPE_SINT64 -> "SInt64"
        Type.TYPE_FIXED64 -> "Fixed64"
        Type.TYPE_SFIXED64 -> "SFixed64"
        Type.TYPE_INT32 -> "Int32"
        Type.TYPE_UINT32 -> "UInt32"
        Type.TYPE_SINT32 -> "SInt32"
        Type.TYPE_FIXED32 -> "Fixed32"
        Type.TYPE_SFIXED32 -> "SFixed32"
        Type.TYPE_BOOL -> "Bool"
        Type.TYPE_STRING -> "String"
        Type.TYPE_BYTES -> "Bytes"
        Type.TYPE_ENUM -> "Enum"
        else -> error("Unsupported scalar type: $type")
    }

    private fun resolveType(protoName: String): ClassName {
        val fqName = if (protoName.startsWith(".")) protoName else ".$protoName"
        return typeRegistry[fqName] ?: throw IllegalStateException("Type '$fqName' not found. Registered: ${typeRegistry.keys}")
    }

    private fun getPrimitiveTypeName(type: Type): TypeName = when (type) {
        Type.TYPE_DOUBLE -> Double::class.asTypeName()
        Type.TYPE_FLOAT -> Float::class.asTypeName()
        Type.TYPE_INT64, Type.TYPE_UINT64, Type.TYPE_SINT64, Type.TYPE_FIXED64, Type.TYPE_SFIXED64 -> Long::class.asTypeName()
        Type.TYPE_BOOL -> Boolean::class.asTypeName()
        Type.TYPE_STRING -> String::class.asTypeName()
        Type.TYPE_BYTES -> ByteArray::class.asTypeName()
        else -> Int::class.asTypeName()
    }

    // endregion

    /**
     * Mirrors the runtime sanitize step done by the Android/iOS transports before dispatching a
     * call (stripping the package prefix / leading slash), so the generated service impl already
     * embeds the resolved method name instead of relying on it happening again at call time.
     */
    private fun sanitizeMethod(method: String): String =
        if (method.contains(".")) method.split(".").last() else method.removePrefix("/")

    private fun String.toPascalCase() = split("_").joinToString("") { it.replaceFirstChar { char -> if (char.isLowerCase()) char.titlecase(
        Locale.ROOT) else char.toString() } }
    private fun String.lowercaseFirst() = if (isNotEmpty()) first().lowercase() + substring(1) else this

    companion object Companion {
        private const val WIRE_LENGTH_DELIMITED = 2

        private val GOOGLE_WRAPPER_PROTO_TYPES = mapOf(
            ".google.protobuf.DoubleValue" to Type.TYPE_DOUBLE,
            ".google.protobuf.FloatValue" to Type.TYPE_FLOAT,
            ".google.protobuf.Int64Value" to Type.TYPE_INT64,
            ".google.protobuf.UInt64Value" to Type.TYPE_UINT64,
            ".google.protobuf.Int32Value" to Type.TYPE_INT32,
            ".google.protobuf.UInt32Value" to Type.TYPE_UINT32,
            ".google.protobuf.BoolValue" to Type.TYPE_BOOL,
            ".google.protobuf.StringValue" to Type.TYPE_STRING,
            ".google.protobuf.BytesValue" to Type.TYPE_BYTES,
        )
        private val PROTO_CLIENT_CLASS_NAME = ClassName("es.fames.krpc.client.sdk", "GrpcClient")
        private val PROTO_ANY_CLASS_NAME = ClassName("es.fames.krpc.core.models", "ProtoAny")
        private val PROTO_EMPTY_CLASS_NAME = ClassName("es.fames.krpc.core.models", "ProtoEmpty")
        private val PROTO_TIMESTAMP_CLASS_NAME = ClassName("es.fames.krpc.core.models", "ProtoTimestamp")
        private val UNKNOWN_FIELDS = ClassName("es.fames.krpc.core.models", "UnknownFields")
        private val PROTO_EQUALITY = ClassName("es.fames.krpc.core.models", "ProtoEquality")
        private val RESPONSE_CLASS_NAME = ClassName("es.fames.krpc.client.sdk.responses", "UnaryResponse")
        private val STREAM_RESPONSE_CLASS_NAME = ClassName("es.fames.krpc.client.sdk.responses", "StreamResponse")
        private val PROTO_WRITER = ClassName("es.fames.krpc.core.io", "ProtoWriter")
        private val PROTO_READER = ClassName("es.fames.krpc.core.io", "ProtoReader")
        private val LIST = ClassName("kotlin.collections", "List")
        private val MUTABLE_LIST = ClassName("kotlin.collections", "MutableList")
        private val MUTABLE_MAP = ClassName("kotlin.collections", "MutableMap")
        private val FLOW_CLASS_NAME = ClassName("kotlinx.coroutines.flow", "Flow")
    }
}
