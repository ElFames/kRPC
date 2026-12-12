package es.fames.krpc.ios.bridge

import org.gradle.api.provider.Property

interface KrpcIosBridgeExtension {
    /**
     * Directory to search (recursively) for the iOS Xcode project where the Swift gRPC transport
     * (`IosGrpcTransport.swift`) is written. Defaults to the Gradle root project directory, so modules
     * nested arbitrarily deep in a multi-project build still find the app's Xcode project. Set it only if
     * the default search picks the wrong one (e.g. a build root with more than one Xcode project).
     */
    val iosAppSearchDir: Property<String>
}
