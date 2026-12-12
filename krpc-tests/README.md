# krpc-tests

Integration tests of the code `krpc-proto-kodegen` generates. Not published.

The `.proto` files in `protos/` cover every scalar type, packed/unpacked repeated fields, enums with
non-consecutive numbers, presence (submessages, proto3 `optional`, wrappers, well-known types), oneofs, maps,
proto2 packing rules, names that clash with generated identifiers, two versions of the same schema
(`evolution_v1` / `evolution_v2`) and a service with the four kinds of call.

- `commonTest` (JVM, Android unit tests, iOS simulator): exact bytes, round trips, presence, enums, unknown
  fields and schema evolution, malformed input.
- `jvmTest`:
  - `ProtobufJavaCompatibilityTest`: the generated code against protobuf-java (Google's reference
    implementation) on the same descriptor, in both directions and byte for byte where encoding is canonical,
    including 500 random messages.
  - `GeneratedServiceEndToEndTest`: the generated service client against a real gRPC server.

```bash
./gradlew :krpc-tests:jvmTest :krpc-tests:testDebugUnitTest :krpc-tests:iosSimulatorArm64Test
```
