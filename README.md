# Krpc

**gRPC for Kotlin Multiplatform, on each platform's native stack.** Krpc generates Kotlin code
from your `.proto` files (messages, enums and service clients) and runs the calls with
**gRPC-Java (OkHttp)** on Android and JVM and **gRPC-swift** on iOS, all behind one common
`suspend` / `Flow` API.

## 📊 Support

### Platforms
| Platform | Status      |
| :--- |:------------|
| **Android** | ✅ Supported |
| **JVM** | ✅ Supported |
| **iOS** | ✅ Supported |
| **Web** | 🚧 Planned  |

### ✅ Features
- **Unary Calls**: Full support for the standard gRPC request-response flow.
- **gRPC Streaming**: Full support for Server-side, Client-side, and Bidirectional streaming using Kotlin `Flow`.
- **Coroutine Cancellation**: Cancelling the calling coroutine (`withTimeout`, a parent `coroutineScope` failing, `viewModelScope` clearing, etc.) genuinely stops the in-flight call on every platform - **unary and streaming, Android, JVM and iOS**. On iOS in particular, this is not automatic: Swift can never safely implement a Kotlin `suspend fun` override in a way that responds to cancellation (there's no channel for Kotlin to say "stop"). Krpc works around this by never letting Swift implement a suspend function directly - `unaryCall` and `openStream` are plain, synchronous, Swift-implementable functions that return a handle/bridge object; the actual `suspendCancellableCoroutine` + `invokeOnCancellation` wiring lives in common Kotlin code, which calls that handle's `cancel()` to reach into the real gRPC-swift call.
- **Native iOS Client**: Automatically generates the necessary Swift code to use the native `gRPC-swift` library on iOS.
- **Proto3 Data Types**: Every scalar type (`double`, `float`, `int32/64`, `uint32/64`, `sint32/64`, `fixed32/64`, `sfixed32/64`, `bool`, `string`, `bytes`), nested messages, `enum`s, `repeated` (packed and unpacked), `map`, `oneof`, proto3 `optional` and `any` fields. Wire-compatible with protobuf-java, which the test suite checks byte for byte.
- **Schema Evolution**: Every constructor parameter has a default, so adding a field to a `.proto` never breaks the code that builds messages. Fields the schema doesn't know (e.g. the server is on a newer version) are kept in `unknownFields` and written back on `encode()`, so decode → encode never loses data. Enum values unknown to the client survive the same way.
- **Field Presence**: Submessages, wrappers and proto3 `optional` fields are nullable: `null` (absent) and "present but empty / default" are different values on the wire and in Kotlin.
- **Google Well-Known Types**: `google.protobuf.Timestamp` is mapped to `ProtoTimestamp`. Wrapper types (`StringValue`, `UInt32Value`, `BoolValue`, etc.) are mapped to their nullable Kotlin primitives (`String?`, `Int?`, `Boolean?`, etc.).
- **Robust Code Generation**: Powered by the official `protoc` compiler (`4.28.2`) and `kotlinpoet` (`2.2.0`) for clean, predictable code. Field names keep their `.proto` spelling with the first letter lowercased, and Kotlin reserved keywords (e.g. `class`) are automatically backtick-escaped.
- **Multiple Proto Directories**: `protoDirs.from(...)` accepts any number of source directories, including subdirectories of git submodules.
- **Cross-File Imports**: Messages from one `.proto` file can be used in another, and the plugin will resolve them correctly.
- **Type-Safe DSL Headers**: Easily configure default headers with a clean Kotlin DSL.
- **Client Interceptors**: Add custom interceptors to `GrpcClient` to handle cross-cutting concerns such as auth token refresh, logging, or retry logic.

### ⚠️ Limitations
- **Client only.** Krpc generates and runs gRPC *clients*; it does not generate server code. Use it
  against any standard gRPC server (Go, Java, Kotlin, .NET…).
- **No Web target yet** (JS/Wasm is planned).
- **iOS setup is manual**: add `gRPC-swift` **1.x** (not 2.x) to the Xcode project yourself, and the
  generated `IosGrpcTransport.swift` does `import ComposeApp`, so the Kotlin framework must be named
  `ComposeApp`.
- **Well-known types**: only `Timestamp`, the wrapper types (`StringValue`, `Int32Value`…), `Any`
  and `Empty` are mapped to dedicated Kotlin types; the rest are generated as regular messages.
- **Not published yet**: build and publish to Maven Local (see *How to Use*).

---

## 🛠️ How to Use

### Artifacts
| Artifact | What it is | Needed when |
| :--- | :--- | :--- |
| `es.fames.krpc.proto.kodegen` (Gradle plugin) | Generates Kotlin code from `.proto` files | Always |
| `es.fames.kotlin:krpc-core` | Protobuf wire-format runtime (`ProtoReader`/`ProtoWriter`, `ProtoAny`, `ProtoEmpty`, `ProtoTimestamp`). Common-only Kotlin, no platform code: usable from any Kotlin target, including a JVM backend | Always (generated messages use it) |
| `es.fames.kotlin:krpc-client` | gRPC client (Android, JVM, iOS). Brings `krpc-core` transitively | `generateImplementations = true` |
| `es.fames.krpc.ios.bridge` (Gradle plugin) | Generates the Swift transport (`IosGrpcTransport.swift`, gRPC-swift) that `krpc-client` uses on iOS | Running `krpc-client` on iOS |

All of them are versioned together (`krpcVersion` in `gradle.properties`).

### 0. Get the artifacts

> **Not published to Maven Central or the Gradle Plugin Portal yet.** Build them from source and
> publish them to your local Maven repository:

```bash
git clone https://github.com/ElFames/krpc-library.git
cd krpc-library
./gradlew publishToMavenLocal :krpc-proto-kodegen:publishToMavenLocal :krpc-ios-bridge:publishToMavenLocal
```

Then add `mavenLocal()` to your project's `settings.gradle.kts`, both for plugins and for
dependencies:

```kotlin
pluginManagement {
    repositories { mavenLocal(); gradlePluginPortal(); google(); mavenCentral() }
}
dependencyResolutionManagement {
    repositories { mavenLocal(); google(); mavenCentral() }
}
```

### 1. Configure Gradle (in your KMP module)

**Messages + gRPC client** (default):

```kotlin
plugins {
    id("es.fames.krpc.proto.kodegen") version "2.0.0"
    id("es.fames.krpc.ios.bridge") version "2.0.0" // only if the module runs krpc-client on iOS
}

// Required: tell the plugin where your .proto files live
kodegen {
    protoDirs.from("path/to/protos")               // single directory
    // protoDirs.from("protos", "../shared-protos") // or multiple directories
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            // 'api' so the iOS framework can export it (krpc-core comes with it)
            api("es.fames.kotlin:krpc-client:2.0.0")
        }
    }

    // iOS: export the client in your framework targets (needed by the Swift bridge)
    listOf(iosX64(), iosArm64(), iosSimulatorArm64()).forEach { iosTarget ->
        iosTarget.binaries.framework {
            baseName = "ComposeApp" // the generated IosGrpcTransport.swift imports this module name
            export("es.fames.kotlin:krpc-client:2.0.0")
        }
    }
}

// Optional (ios.bridge): where to look for the Xcode project if the default search picks the wrong one
krpcIosBridge {
    // iosAppSearchDir.set("/path/to/search")
}
```

**Messages only** (no gRPC client, e.g. a backend or a module that only models the data):

```kotlin
plugins {
    id("es.fames.krpc.proto.kodegen") version "2.0.0"
}

kodegen {
    protoDirs.from("path/to/protos")
    generateImplementations = false // only messages and enums, no services
}

dependencies {
    // or commonMain.dependencies { ... } in a KMP module
    implementation("es.fames.kotlin:krpc-core:2.0.0")
}
```

### 2. For iOS (in Xcode)
Only with `krpc-client` on iOS: apply `es.fames.krpc.ios.bridge`, add the `gRPC-swift` dependency (version 1.x) to your Xcode project and select the GRPC package. The bridge writes `IosGrpcTransport.swift` into a `Kodegen/` folder next to your app's `App` entry point.

### 3. Place Your `.proto` Files
Point `protoDirs` to any folder(s) containing your `.proto` files. The plugin will process all of them and generate the code automatically when you build.

---

## 🧬 Generated Messages

For a message like:

```proto
message User {
  string name = 1;
  Address address = 2;
  optional int32 age = 3;
  repeated string tags = 4;
  Role role = 5;
  oneof contact { string email = 6; string phone = 7; }
}
enum Role { ROLE_UNSPECIFIED = 0; ADMIN = 5; }
```

kodegen generates (simplified):

```kotlin
data class KUser(
    val contact: Contact? = null,          // oneof: sealed interface, null = none set
    val name: String = "",                 // no presence: proto3 default, not written when default
    val address: KAddress? = null,         // submessage: null = absent
    val age: Int? = null,                  // proto3 optional: null = absent, 0 is written
    val tags: List<String> = emptyList(),
    val role: KRole = KRole.ROLE_UNSPECIFIED,
    val unknownFields: UnknownFields = UnknownFields.EMPTY, // fields this schema doesn't know
) {
    fun encode(): ByteArray
    sealed interface Contact {
        data class EmailOption(val value: String) : Contact
        data class PhoneOption(val value: String) : Contact
    }
    companion object { fun decode(bytes: ByteArray): KUser }
}

enum class KRole(val value: Int) {           // value = the .proto number, not the ordinal
    ROLE_UNSPECIFIED(0), ADMIN(5);
    companion object { fun fromValue(value: Int): KRole? }
}
```

```kotlin
val user = KUser(name = "Ada", age = 0)    // only the fields you need: the rest take their default
val sameUser = KUser.decode(user.encode())
val older = user.copy(age = 37)            // unknownFields travel along with copy()
```

- `bytes` fields are `ByteArray`; messages holding them compare by content in `equals`/`hashCode`.
- An enum number the client doesn't know decodes to the default constant (or `null` for an `optional`
  field) and is kept in `unknownFields`, so it reaches the next hop intact.
- If a message has a field literally named `unknownFields`, its own unknown fields are `protoUnknownFields`.

### Migrating from 1.x
- Submessages (including `ProtoTimestamp`, `ProtoAny` and `ProtoEmpty`) and proto3 `optional` fields are now
  nullable: `response.user.name` becomes `response.user?.name`.
- proto3 `optional` fields used to be generated as a single-member `oneof`; they are now plain nullable properties.
- Enums are written with their `.proto` number (`value`) instead of their ordinal, and `sint`/`fixed`/`sfixed`
  fields with their proper encoding. If a 1.x client talked to a server with non-consecutive enum numbers or
  these types, 2.0 fixes what it sent and received.
- Constructors gained a trailing `unknownFields` parameter: positional calls keep working, but prefer named arguments.

---

## 🚀 Quick Start

### Instance Client and Service
```kotlin
// baseUrl and port are mandatory
val client = GrpcClient(
    baseUrl = "api.your-service.com",
    port = 443,
    secure = true,
    timeoutMillis = 15_000,
    maxMessageSize = 10 * 1024 * 1024, // 10MB
    headers = {
        "Authorization" to "Bearer ${tokenRepo.getToken()}"
    },
    interceptors = listOf(AuthInterceptor(tokenRepo))
)

val userService: UserService = UserServiceImpl(client)
```

### Unary Call
```kotlin
suspend fun fetchUser() {
    val request = GetUserRequest(user_id = "75")

    // OPTION A: Classic method to access the body in case of success
    val response = userService.getUser(request)
    if (response.isSuccess()) {
        val user = response.body()
        println("User: ${user.name}")
    } else {
        val error = response.error()
        println("Error: ${error.message}")
    }

    // OPTION B: Use extension functions
    userService.getUser(request)
        .onSuccess { user -> println("User: ${user.name}") }
        .onFailure { error -> println("Error: ${error.message}") }

    // You can always access the trailers
    val trailers = userService.getUser(request).trailers()
    println("Status: ${trailers.status}, message: ${trailers.message}")

    // You can also map the response directly
    val domainResponse = userService.getUser(request).map { it.toDomain() }
}
```

### Cancellation
Every call - unary or streaming, on every platform - is a normal, cancellable Kotlin coroutine.
Cancelling it (a timeout, the parent scope failing, a `ViewModel` clearing, etc.) really does
stop the in-flight network call, including the native gRPC-swift call on iOS:

```kotlin
suspend fun fetchUserWithDeadline() {
    // If the deadline is hit, this throws TimeoutCancellationException AND stops the real
    // network call underneath - on Android, JVM and iOS.
    val response = withTimeout(2_000) {
        userService.getUser(GetUserRequest(user_id = "75"))
    }
}

suspend fun fetchUserFromViewModel() = viewModelScope.launch {
    // If the ViewModel is cleared (or this coroutine cancelled for any other reason) while the
    // call is in flight, the underlying gRPC call is cancelled too - it never lingers as an
    // orphaned background request.
    val response = userService.getUser(GetUserRequest(user_id = "75"))
}
```

### Server Streaming
```kotlin
suspend fun watchLogs() {
    val request = LogRequest(level = "DEBUG")

    // OPTION A: Collect with extension functions
    userService.subscribeToLogs(request)
        .collectStream { log ->
            println("New log: ${log.message}")
        }.onComplete { trailers ->
            println("Stream finished: ${trailers.status}")
        }.onFailure { error ->
            println("Stream error: ${error.message}")
        }

    // OPTION B: Direct access to the Flow (e.g. for collectAsState in Compose)
    val logs by userService.subscribeToLogs(request)
        .flow().collectAsState(initial = emptyList())

    // OPTION C: Collect all messages into a list once the stream completes
    val result = userService.subscribeToLogs(request).toList()
    result.onSuccess { logs -> println("Got ${logs.size} logs") }
          .onFailure { error -> println("Error: ${error.message}") }

    // You can also map the response
    val domainResponse = userService.subscribeToLogs(request).map { it.toDomain() }
}
```

### Interceptors

Implement `GrpcInterceptor` to intercept unary or streaming calls. The `proceed` lambda executes the rest of the chain (including the actual network call), so calling it twice retries the request.

```kotlin
class AuthInterceptor(private val tokenRepo: TokenRepository) : GrpcInterceptor {
    override suspend fun <Res> interceptUnary(
        info: GrpcCallInfo,
        proceed: suspend () -> UnaryResponse<Res>
    ): UnaryResponse<Res> {
        val response = proceed()
        if (response is UnaryResponse.Failure &&
            response.error.status == GrpcStatus.UNAUTHENTICATED) {
            tokenRepo.refresh()   // update the stored token
            return proceed()      // retry — headers block picks up the new token automatically
        }
        return response
    }
}
```

Pass interceptors to `GrpcClient` in order. The first interceptor wraps all subsequent ones:

```kotlin
val client = GrpcClient(
    baseUrl = "api.your-service.com",
    port = 443,
    headers = {
        "Authorization" to "Bearer ${tokenRepo.getToken()}"
    },
    interceptors = listOf(LoggingInterceptor(), AuthInterceptor(tokenRepo))
)
```

Call flow with `[Logging, Auth]`:
```
Logging → Auth → network
Logging ← Auth ←
```

Both `interceptUnary` (unary + client-streaming) and `interceptStream` (server-streaming + bidi-streaming) have default no-op implementations, so you only override what you need.
```

## License

Licensed under the [Apache License 2.0](LICENSE).
