# krpc-core

`es.fames.kotlin:krpc-core` — protobuf wire-format runtime used by the code that
[`es.fames.krpc.proto.kodegen`](../krpc-proto-kodegen/README.md) generates.

- `es.fames.krpc.core.io`: `ProtoReader` / `ProtoWriter`, a hand-written protobuf codec covering every wire
  type (varints, zigzag, fixed32/64, length-delimited, groups when skipping), packed repeated fields
  (`writePacked` / `readPacked`), wrappers (`readWrapper`) and unknown-field capture (`readUnknownField`).
  `writeX(field, value)` skips the default value; `writeX(field, value, always = true)` writes it anyway.
  Malformed input fails with `ProtoDecodeException`.
- `es.fames.krpc.core.models`: `UnknownFields` (fields kept from decoding, written back on encode),
  `ProtoEquality` (content equality for `ByteArray`s in generated messages) and the well-known types mapped by
  the generator — `ProtoAny`, `ProtoEmpty`, `ProtoTimestamp`.

It only has `commonMain` and no dependencies besides the Kotlin stdlib, so it works on any Kotlin target,
including a JVM backend. Published targets: `jvm` (Android consumes this variant), `iosX64`, `iosArm64`,
`iosSimulatorArm64`.

Use it directly when you only generate messages (`kodegen { generateImplementations = false }`); with the
gRPC client it comes transitively from `krpc-client`.

## Tests
```bash
./gradlew :krpc-core:jvmTest :krpc-core:iosSimulatorArm64Test
```
