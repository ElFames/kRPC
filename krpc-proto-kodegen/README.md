# krpc-proto-kodegen

Gradle plugin `es.fames.krpc.proto.kodegen` (artifact `es.fames.kotlin:krpc-proto-kodegen`). Generates
Kotlin Multiplatform code from `.proto` files at build time (`protoc` + kotlinpoet), into `commonMain`.

```kotlin
plugins {
    id("es.fames.krpc.proto.kodegen") version "2.0.0"
}

kodegen {
    protoDirs.from("path/to/protos")
    generateImplementations = true // default
}
```

| `generateImplementations` | Generated | Runtime dependency |
| :--- | :--- | :--- |
| `true` (default) | messages, enums, service interfaces and their `*Impl` clients | `es.fames.kotlin:krpc-client` (brings `krpc-core`) |
| `false` | messages and enums only | `es.fames.kotlin:krpc-core` |

The iOS Swift transport is no longer generated here: apply
[`es.fames.krpc.ios.bridge`](../krpc-ios-bridge/README.md) in the module that runs `krpc-client` on iOS.

Generated messages (see the [main README](../README.md#-generated-messages) for an example):
- Data classes whose constructor parameters all have a default; `unknownFields` is the last one.
- Submessages, wrappers and proto3 `optional` fields are nullable (explicit presence); other fields skip their
  default value when encoding (implicit presence). Oneof members are always written when set.
- `encode()` writes fields in field-number order and the unknown fields last, like protobuf-java.
- Repeated scalars are packed in proto3 (unless `[packed = false]`) and unpacked in proto2 (unless
  `[packed = true]`); `decode()` accepts both forms.
- Enums carry their `.proto` number (`value`, `fromValue()`); unknown numbers are kept in `unknownFields`.

The whole generated source for a sample schema is checked in as a golden file
(`src/test/resources/golden/features.kt.txt`). After an intended change to the generator, delete it, run the
tests once (they rewrite it and fail) and review the diff.

Currently the plugin hooks into the Android protobuf tasks (`generateDebugProto`), so it expects a KMP module
with the Android plugin applied.

## Tests
```bash
./gradlew :krpc-proto-kodegen:test
```
