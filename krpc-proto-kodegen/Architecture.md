# Proto Kodegen Architecture

This document describes the high-level architecture of the `krpc-proto-kodegen` Gradle plugin (`es.fames.krpc.proto.kodegen`): build-time code generation for both Kotlin and Swift.

Krpc's tooling is designed to be **explicit**, **predictable**, and **minimal**. All the heavy lifting of parsing and code creation happens at compile time, leaving the [krpc-client](../krpc-client/README.md) runtime small and efficient.

---

## Pipeline

The plugin's responsibility is to generate clean, human-readable code for all supported platforms. It orchestrates a robust, multi-step process:

### 1. Proto Parsing (`protoc`)
The plugin invokes the `protoc` compiler to parse `.proto` files, the industry-standard tool for the job. How it gets invoked depends on which Android Gradle Plugin the consumer module applies:

- **Classic AGP** (`com.android.library` / `com.android.application`): delegates to the official `com.google.protobuf` Gradle plugin, unchanged from before.
- **New, KMP-native AGP** (`com.android.kotlin.multiplatform.library`): `com.google.protobuf` doesn't support this plugin at all - it hardcodes a prerequisite-plugin allowlist that doesn't include it, and even forced past that check it falls into an Android-API code path (`BaseVariant`/`project.android`) that doesn't exist for the new plugin and crashes. Instead, `proto-kodegen` resolves `protoc` and `protobuf-java` (for its well-known-type `.proto` sources, e.g. `timestamp.proto`) as Maven artifacts and invokes `protoc` directly (`GenerateDescriptorSetTask`/`ProtocResolver.kt`), producing a byte-for-byte equivalent `FileDescriptorSet` without going through `com.google.protobuf` at all.

Which path runs is decided once, at plugin-apply time, by `usesClassicAndroidPlugin()` (checks for `com.android.library`/`com.android.application` - both distinct from `com.android.base`, which both AGP flavors apply internally). Consumers don't configure this; it's automatic.

### 2. Descriptor Set Generation
Instead of generating Java or Swift code directly, `protoc` is configured to output a `FileDescriptorSet` file (`descriptor.pb`). This binary file contains a complete, validated model of all the messages, services, and fields defined in the `.proto` files.

### 3. Kotlin & Swift Code Generation
Our custom Gradle tasks read the `FileDescriptorSet` and generate the necessary code:

-   **`generateKotlinClasses`**: Uses `kotlinpoet` to generate idiomatic Kotlin `data class`es and service clients.
-   **`generateIosGrpcTransport`**: moved to the separate `es.fames.krpc.ios.bridge` plugin (`krpc-ios-bridge`).

---

## Technical Design Decisions

-   **No Reflection**: All encoding/decoding logic is generated at build time, so consumer modules never pay a reflection cost at runtime.
-   **Descriptor-Driven**: Generating from `protoc`'s `FileDescriptorSet` instead of writing a custom `.proto` parser guarantees full proto3 spec compliance for free.
-   **Additive AGP support, not a replacement**: the direct-`protoc` path for the new AGP plugin (see above) was added alongside the existing `com.google.protobuf`-based path, not instead of it - the classic path is untouched, byte-for-byte, for existing consumers that still rely on it. Verified via a diff of the generated Kotlin code and a decode of both descriptor sets: identical content, the only difference being file *order* in the descriptor set (alphabetical for the direct-`protoc` path vs. `com.google.protobuf`'s own traversal order), which doesn't affect the generated code.

See [krpc-client's Architecture](../krpc-client/Architecture.md) for how the generated code is executed at runtime.
