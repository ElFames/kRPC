package es.fames.krpc.client.sdk.models

enum class Platform {
    ANDROID, IOS, DESKTOP
}

expect fun platform(): Platform