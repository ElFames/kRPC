package es.fames.krpc.kodegen

import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.provider.Property

interface KodegenExtension {
    /**
     * One or more directories containing .proto source files.
     * Example: protoDirs.from("src/main/proto", "../shared-protos")
     */
    val protoDirs: ConfigurableFileCollection

    /**
     * Whether to generate the gRPC services (service interfaces and their `*Impl` clients) besides the
     * protobuf messages and enums. Defaults to true.
     *
     * - `true`: messages + services. The consuming module needs `es.fames.kotlin:krpc-client`
     *   (which brings `krpc-core`).
     * - `false`: only messages and enums. The generated code depends only on `es.fames.kotlin:krpc-core`,
     *   so it can be used anywhere Kotlin runs (e.g. a JVM backend) without the gRPC client.
     */
    val generateImplementations: Property<Boolean>
}
