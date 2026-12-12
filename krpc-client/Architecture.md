# Krpc Client Architecture

This document describes the high-level architecture of `krpc-client`: a lightweight, multiplatform runtime library for executing gRPC calls.

Krpc's tooling is designed to be **explicit**, **predictable**, and **minimal**. The client stays small and efficient because all encoding/decoding logic is generated at build time by [krpc-proto-kodegen](../krpc-proto-kodegen/README.md) rather than resolved via reflection - see its [Architecture](../proto-kodegen/Architecture.md) doc for how that generation works.

---

## Core Components

The client provides the minimal, essential components needed to make gRPC calls from a Kotlin Multiplatform project.

-   **`GrpcClient`**: The main entry point. It handles the connection configuration (base URL, port, security, headers via DSL).
-   **`GrpcTransport`**: An abstraction for the platform-specific gRPC stack.
    -   **Android / Desktop (JVM)**: Uses **gRPC-Java (OkHttp)**.
    -   **iOS**: Uses native **gRPC-Swift** through a generated bridge.
-   **`UnaryResponse<T>`**: Wrapper for single request-response calls.
-   **`StreamResponse<T>`**: State-based wrapper for streaming calls, providing a reactivate API via `collectStream`, `onComplete`, and `onFailure`.
-   **`ProtoReader` / `ProtoWriter`** (now in `krpc-core`, `es.fames.krpc.core.io`): A minimal, hand-written protobuf wire-format codec (varints, zigzag, length-delimited fields, etc.) - this is what the generated `encode()`/`decode()` methods from [krpc-proto-kodegen](../krpc-proto-kodegen/README.md) call into.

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
-   **State-Driven Streams**: By wrapping flows in `StreamResponse`, we provide a consistent error handling and completion pattern across the entire SDK.
-   **Cancellation-Aware**: `unaryCall`/`openStream` bridges on iOS are plain synchronous functions returning a handle; the `suspendCancellableCoroutine` wiring lives in common Kotlin code, so cancelling the calling coroutine genuinely stops the native call on every platform (see [README](README.md) for details).

---

## Known Issues

-   **`ProtoReader.skip()` misaligned the reader for length-delimited (wire type 2) fields - fixed**: it was `pos += readVarInt().toInt()`, which reads the *old* `pos` before `readVarInt()` advances it past the length varint, landing short by that varint's byte-width and desynchronizing everything read afterward (seen in production as `Malformed varint: premature end of stream` decoding `ResourcesVersionsResponse`, whose unknown packed `resourcesSizes` field is skipped). The length is now read first. Artifacts published with the old runtime (krpc-client <= 1.0.2) still have it, so proto-kodegen >= 1.0.3 generates `readBytes()` instead of `skip(2)` for unknown length-delimited fields. Covered by `skip on a length delimited field lands on the next tag` in `ProtoReaderWriterTest.kt`.
