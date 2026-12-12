# krpc-ios-bridge

Gradle plugin `es.fames.krpc.ios.bridge` (artifact `es.fames.kotlin:krpc-ios-bridge`). Generates the Swift
side of `krpc-client`'s iOS transport: `IosGrpcTransport.swift`, built on gRPC-swift, written into a
`Kodegen/` folder next to the app's `App` entry point in the Xcode project.

Only needed in the module that runs `krpc-client` on iOS (and exports it in its framework). Code
generation from `.proto` files is in [`es.fames.krpc.proto.kodegen`](../krpc-proto-kodegen/README.md).

```kotlin
plugins {
    id("es.fames.krpc.ios.bridge") version "2.0.0"
}

// Optional: by default it searches the Gradle root project for the Xcode project
krpcIosBridge {
    iosAppSearchDir.set("/path/to/search")
}
```

The generated Swift imports the Kotlin framework as `ComposeApp`.

## Tests
```bash
./gradlew :krpc-ios-bridge:test
```
