package es.fames.krpc.ios.bridge

import org.gradle.api.DefaultTask
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.TaskAction
import java.io.File

abstract class GenerateIosGrpcTransportTask : DefaultTask() {

    /** Directory of the module that applied the plugin. Only used for error messages. */
    @get:Input
    abstract val moduleDirPath: Property<String>

    /** Directory to search (recursively) for an Xcode project directory. */
    @get:Input
    abstract val searchRootDirPath: Property<String>

    @TaskAction
    fun generate() {
        val searchRoot = File(searchRootDirPath.get())

        // Multiple Xcode projects can exist under the search root (e.g. several apps
        // in the same monorepo); prefer the shallowest match relative to searchRoot.
        val iosProjectDir = searchRoot.walkTopDown()
            .onEnter { it.name !in EXCLUDED_DIR_NAMES }
            .filter { it.isDirectory && it.listFiles()?.any { f -> f.name.endsWith(".xcodeproj") } == true }
            .minByOrNull { it.toRelativeString(searchRoot).count { c -> c == File.separatorChar } }
            ?: error(
                "KrpcIosBridge: No Xcode project directory found under ${searchRoot.absolutePath} " +
                    "(searching on behalf of module '${File(moduleDirPath.get()).name}'). " +
                    "If the Xcode project lives elsewhere, set krpcIosBridge { iosAppSearchDir.set(\"/path/to/search\") }."
            )

        val appEntryFile = iosProjectDir.walkTopDown()
            .filter { it.extension == "swift" && it.readText().contains(": App") }
            .firstOrNull()
            ?: error("KrpcIosBridge: No Swift file conforming to App protocol found in ${iosProjectDir.absolutePath}")

        val iosAppDir = appEntryFile.parentFile
        val iosKodegenDir = File(iosAppDir, "Kodegen")

        val swiftContent = """
import Foundation
import GRPC
import NIOCore
import NIOPosix
import ComposeApp
import NIOHPACK

@available(iOS 13.0, *)
final class IosGrpcTransport: NSObject, GrpcTransport {

    var baseUrl: String = ""
    var maxMessageSize: KotlinInt? = nil

    private var group: EventLoopGroup?
    private var connection: ClientConnection?

    // MARK: - Init

    func doInitIos() {

        guard let url = URL(string: baseUrl),
              let host = url.host,
              let port = url.port else {
            fatalError("Invalid baseUrl -> \(baseUrl)")
        }

        let group = MultiThreadedEventLoopGroup(numberOfThreads: System.coreCount)
        let connection: ClientConnection
        let maxMessageSize = self.maxMessageSize ?? KotlinInt(int: 4 * 1024 * 1024)
        
        if url.scheme == "https" {
            connection = ClientConnection
                .usingTLSBackedByNIOSSL(on: group)
                .withMaximumReceiveMessageLength(Int(truncating: maxMessageSize))
                .connect(host: host, port: port)
        } else {
            connection = ClientConnection
                .insecure(group: group)
                .withMaximumReceiveMessageLength(Int(truncating: maxMessageSize))
                .connect(host: host, port: port)
        }

        self.group = group
        self.connection = connection
    }

    // MARK: - Unary

    // Deliberately NOT a suspend-fun override (Swift can never implement a Kotlin `suspend fun`
    // in a way that responds to coroutine cancellation - there is no channel for Kotlin to tell
    // Swift "the coroutine was cancelled, stop"). Instead this returns immediately with a
    // UnaryCallHandle; the actual suspension AND cancellation wiring live in Kotlin common code
    // (InternalGrpcClient.unary), which calls handle.cancel() when the coroutine is cancelled -
    // exactly the same pattern already used for streaming calls via IosStreamCallBridge.
    func unaryCall(
        method: String,
        requestBytes: KotlinByteArray,
        timeoutMillis: KotlinLong?,
        headers: [String: String],
        onResult: @escaping (TransportResponse?, String?) -> Void
    ) -> UnaryCallHandle {

        guard let connection = self.connection else {
            onResult(nil, "IosGrpcTransport: client not initialized")
            return SwiftUnaryCallHandle(cancelAction: {})
        }

        let requestData = requestBytes.toSwiftData()

        var callOptions = CallOptions()
        headers.forEach { callOptions.customMetadata.add(name: $0.key, value: $0.value) }
        if let timeout = timeoutMillis?.int64Value {
            callOptions.timeLimit = .timeout(.milliseconds(timeout))
        }

        let sanitizeMethod = method.contains(".")
            ? method.components(separatedBy: ".").last ?? method
            : (method.hasPrefix("/") ? String(method.dropFirst()) : method)
        let finalMethod = "/\(sanitizeMethod)"

        let call: UnaryCall<RawGRPCPayload, RawGRPCPayload> =
            connection.makeUnaryCall(
                path: finalMethod,
                request: RawGRPCPayload(data: requestData),
                callOptions: callOptions
            )

        var responseBody: Data? = nil
        call.response.whenSuccess { payload in
            responseBody = payload.data
        }

        call.status.whenComplete { statusResult in
            call.trailingMetadata.whenComplete { trailersResult in
                let status: GRPCStatus
                switch statusResult {
                    case .success(let s): status = s
                    case .failure(let e): status = (e as? GRPCStatus) ?? .processingError
                }

                let trailers: HPACKHeaders
                switch trailersResult {
                    case .success(let h): trailers = h
                    case .failure: trailers = HPACKHeaders()
                }

                let response = TransportResponse(
                    body: (responseBody ?? Data()).toKotlinByteArray(),
                    trailers: Self.mapTrailers(status: status, metadata: trailers)
                )
                onResult(response, nil)
            }
        }

        return SwiftUnaryCallHandle(cancelAction: { call.cancel(promise: nil) })
    }

    // MARK: - Streaming

    func openStream(
        method: String,
        timeoutMillis: KotlinLong?,
        headers: [String : String]
    ) -> StreamCall {
        guard let connection = self.connection else {
            fatalError("Client not initialized")
        }

        var callOptions = CallOptions()
        headers.forEach { callOptions.customMetadata.add(name: $0.key, value: $0.value) }
        if let timeout = timeoutMillis?.int64Value {
            callOptions.timeLimit = .timeout(.milliseconds(timeout))
        }

        let sanitizeMethod = method.contains(".")
            ? method.components(separatedBy: ".").last ?? method
            : (method.hasPrefix("/") ? String(method.dropFirst()) : method)
        let finalMethod = "/\(sanitizeMethod)"

        // We use the bridge defined in TransportHelpers.kt to connect Swift with Kotlin Coroutines
        let bridge = IosStreamCallBridge()

        let call: BidirectionalStreamingCall<RawGRPCPayload, RawGRPCPayload> =
            connection.makeBidirectionalStreamingCall(
                path: finalMethod,
                callOptions: callOptions,
                handler: { (payload: RawGRPCPayload) in
                    // Emit message back to Kotlin Flow
                    _ = bridge.emitMessage(bytes: payload.data.toKotlinByteArray())
                }
            )

        // Setup Send action
        bridge.onSendAction = { (bytes, completion) in
            let payload = RawGRPCPayload(data: bytes.toSwiftData())
            call.sendMessage(payload).whenComplete { result in
                switch result {
                case .success: _ = completion(nil)
                case .failure(let error): _ = completion(error.localizedDescription)
                }
            }
        }

        // Setup Close action
        bridge.onCloseSendAction = { completion in
            call.sendEnd().whenComplete { result in
                switch result {
                case .success: _ = completion(nil)
                case .failure(let error): _ = completion(error.localizedDescription)
                }
            }
        }

        // Setup Cancel action
        bridge.onCancelAction = {
            call.cancel(promise: nil)
        }

        // Complete trailers and close the incoming channel when the stream ends
        call.status.whenComplete { statusResult in
            call.trailingMetadata.whenComplete { trailersResult in
                let status: GRPCStatus
                switch statusResult {
                case .success(let s): status = s
                case .failure(let e): status = (e as? GRPCStatus) ?? .processingError
                }

                let trailers: HPACKHeaders
                switch trailersResult {
                case .success(let h): trailers = h
                case .failure: trailers = HPACKHeaders()
                }

                let grpcTrailers = Self.mapTrailers(status: status, metadata: trailers)
                let errorMessage: String? = status.code == .ok
                    ? nil
                    : "\(status.code): \(status.message ?? "")"
                bridge.completeStream(trailers: grpcTrailers, errorMessage: errorMessage)
            }
        }

        return bridge
    }

    deinit {
        try? connection?.close().wait()
        try? group?.syncShutdownGracefully()
    }
}

struct RawGRPCPayload: GRPCPayload {
    var data: Data
    init(data: Data) { self.data = data }
    init(serializedByteBuffer: inout ByteBuffer) throws {
        self.data = serializedByteBuffer.readData(length: serializedByteBuffer.readableBytes) ?? Data()
    }
    func serialize(into buffer: inout ByteBuffer) throws { buffer.writeBytes(data) }
}

// Plain, non-suspend Kotlin interface - safe for Swift to implement directly (unlike a
// suspend fun, there is no cancellation-propagation problem for a synchronous cancel() call).
final class SwiftUnaryCallHandle: UnaryCallHandle {
    private let cancelAction: () -> Void
    init(cancelAction: @escaping () -> Void) {
        self.cancelAction = cancelAction
    }
    func cancel() {
        cancelAction()
    }
}

private extension IosGrpcTransport {
    static func mapTrailers(status: GRPCStatus, metadata: HPACKHeaders) -> GrpcTrailers {
        var raw: [String: String] = [:]
        metadata.forEach { raw[$0.name.lowercased()] = $0.value }

        return GrpcTrailers(
            status: GrpcStatus.companion.fromCode(code: Int32(status.code.rawValue)),
            message: status.message ?? "",
            raw: raw
        )
    }
}

extension Data {
    func toKotlinByteArray() -> KotlinByteArray {
        let array = KotlinByteArray(size: Int32(count))
        for (i, byte) in self.enumerated() {
            array.set(index: Int32(i), value: Int8(bitPattern: byte))
        }
        return array
    }
}

extension KotlinByteArray {
    func toSwiftData() -> Data {
        var bytes = [UInt8](repeating: 0, count: Int(size))
        for i in 0..<Int(size) {
            bytes[i] = UInt8(bitPattern: get(index: Int32(i)))
        }
        return Data(bytes)
    }
}

""".trimIndent()

        iosKodegenDir.mkdirs()
        val iosGrpcTransportFile = File(iosKodegenDir, "IosGrpcTransport.swift")
        iosGrpcTransportFile.writeText(swiftContent)

        writeBridge(appEntryFile)
    }

    private fun writeBridge(file: File) {

        if (!file.exists()) return

        val lines = file.readLines().toMutableList()

        val composeImport = "import ComposeApp"
        val provideLine =
            "        GrpcTransportProvider.shared.provide(factory: { IosGrpcTransport() })"

        if (!lines.any { it.trim() == composeImport }) {

            val firstImportIndex = lines.indexOfFirst { it.trim().startsWith("import ") }

            if (firstImportIndex != -1) {
                lines.add(firstImportIndex + 1, composeImport)
            }
        }

        if (lines.any { it.contains("GrpcTransportProvider.shared.provide") }) {
            file.writeText(lines.joinToString(System.lineSeparator()))
            return
        }

        val structIndex = lines.indexOfFirst { it.contains(": App") }
        if (structIndex == -1) {
            file.writeText(lines.joinToString(System.lineSeparator()))
            return
        }

        val initIndex = lines.indexOfFirst { it.trim().startsWith("init(") }

        if (initIndex != -1) {

            val braceIndex = (initIndex until lines.size)
                .firstOrNull { lines[it].contains("{") }

            if (braceIndex != null) {
                lines.add(braceIndex + 1, provideLine)
            }

        } else {

            val structBraceIndex = (structIndex until lines.size)
                .firstOrNull { lines[it].contains("{") }

            if (structBraceIndex != null) {

                val initBlock = listOf(
                    "    init() {",
                    provideLine,
                    "    }",
                    ""
                )

                lines.addAll(structBraceIndex + 1, initBlock)
            }
        }

        file.writeText(lines.joinToString(System.lineSeparator()))
    }

    companion object {
        private val EXCLUDED_DIR_NAMES = setOf(
            ".git", ".gradle", ".idea", "build", "node_modules", "Pods", "DerivedData", ".kotlin"
        )
    }
}
