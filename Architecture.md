# Krpc Architecture

This document describes the high-level architecture of Krpc, focusing on its two-part design: a build-time code generation plugin and a lightweight runtime client.

Krpc is designed to be **explicit**, **predictable**, and **minimal**.

---

## Core Components

Krpc is composed of two primary modules:

-   **`krpc-core`** (`es.fames.kotlin:krpc-core`): The protobuf wire-format runtime the generated code depends on (`ProtoReader`/`ProtoWriter` and the well-known types `ProtoAny`, `ProtoEmpty`, `ProtoTimestamp`). Common-only Kotlin with no platform code, so it runs on any Kotlin target (including a JVM backend).
-   **`krpc-client`** (`es.fames.kotlin:krpc-client`): The gRPC client runtime (Android, JVM, iOS). Depends on `krpc-core` (`api`).
-   **`krpc-proto-kodegen`** (plugin `es.fames.krpc.proto.kodegen`): Build-time Kotlin code generation from `.proto` files. With `generateImplementations = false` it only generates messages and enums, which depend on `krpc-core` alone; with `true` (default) it also generates the service interfaces and their `krpc-client`-based implementations.
-   **`krpc-ios-bridge`** (plugin `es.fames.krpc.ios.bridge`): Generates the Swift transport (`IosGrpcTransport.swift`, on gRPC-swift) that `krpc-client` uses on iOS.
-   **`krpc-tests`** (not published): integration tests of the generated code on every platform, against protobuf-java and against a real gRPC server.

This separation ensures that all the heavy lifting of parsing and code creation happens at compile time, leaving the runtime client small and efficient.

---

## Build-Time: The `krpc-proto-kodegen` and `krpc-ios-bridge` plugins

The plugin's responsibility is to generate clean, human-readable code for all supported platforms. It orchestrates a robust, multi-step process:

### 1. Proto Parsing (`protoc`)
The plugin leverages the official Google Protobuf plugin (`com.google.protobuf`) to invoke the `protoc` compiler. This is the industry-standard tool for parsing `.proto` files.

### 2. Descriptor Set Generation
Instead of generating Java or Swift code directly, `protoc` is configured to output a `FileDescriptorSet` file (`descriptor.pb`). This binary file contains a complete, validated model of all the messages, services, and fields defined in the `.proto` files.

### 3. Kotlin & Swift Code Generation
Our custom Gradle tasks read the `FileDescriptorSet` and generate the necessary code:

-   **`generateKotlinClasses`**: Uses `kotlinpoet` to generate idiomatic Kotlin `data class`es and service clients.
-   **`generateIosGrpcTransport`** (registered by `es.fames.krpc.ios.bridge`, not by kodegen): Generates the Swift bridge necessary to use the native `gRPC-swift` library on iOS.

---

## Run-Time: The `krpc-client` library

The client provides the minimal, essential components needed to make gRPC calls from a Kotlin Multiplatform project.

-   **`GrpcClient`**: The main entry point. It handles the connection configuration (base URL, port, security, headers via DSL).
-   **`GrpcTransport`**: An abstraction for the platform-specific gRPC stack.
    -   **Android / Desktop (JVM)**: Uses **gRPC-Java (OkHttp)**.
    -   **iOS**: Uses native **gRPC-Swift** through a generated bridge.
-   **`UnaryResponse<T>`**: Wrapper for single request-response calls.
-   **`StreamResponse<T>`**: State-based wrapper for streaming calls, providing a reactivate API via `collectStream`, `onComplete`, and `onFailure`.

---

## Call Flows

### Unary gRPC
1.  Developer calls a generated method (e.g., `service.getUser(...)`).
2.  `GrpcClient.unary()` is invoked.
3.  Request is serialized using the generated `encode()` method.
4.  Native transport executes the call.
5.  Response is deserialized using the generated `decode()` method.
6.  A `UnaryResponse.Success` or `Failure` is returned.

### Streaming gRPC
1.  Developer calls a generated streaming method.
2.  `GrpcClient` returns a `StreamResponse.Message` containing a `Flow<T>`.
3.  Developer invokes `.collectStream { ... }`.
4.  The SDK internaly collects the native flow, emitting decoded objects to the developer's block.
5.  Upon completion (or error), the state transitions to `Complete` or `Failure`, triggering the respective callbacks.
6.  Trailers are captured and delivered in the final state.

---

## Technical Design Decisions

-   **Platform Native**: We avoid custom HTTP/2 implementations. We leverage OkHttp on Android/JVM and gRPC-Swift on iOS for maximum stability and performance.
-   **No Reflection**: All encoding/decoding logic is generated at build time.
-   **Schema Evolution First**: Generated constructors have a default for every parameter, fields with presence are nullable, and unknown fields (including unknown enum numbers) are kept and written back, so clients on an older schema neither break at compile time nor lose data at run time.
-   **protobuf-java as the Oracle**: Wire compatibility is checked against Google's reference implementation (`krpc-tests`), not against krpc itself.
-   **State-Driven Streams**: By wrapping flows in `StreamResponse`, we provide a consistent error handling and completion pattern across the entire SDK.
