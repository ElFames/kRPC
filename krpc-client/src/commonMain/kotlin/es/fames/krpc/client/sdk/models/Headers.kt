package es.fames.krpc.client.sdk.models

class ProtoHeadersBuilder {
    private val headers = mutableMapOf<String, String>()

    infix fun String.to(value: String) {
        headers[this] = value
    }

    fun build(): Map<String, String> = headers
}

typealias HeaderBlock = suspend es.fames.krpc.client.sdk.models.ProtoHeadersBuilder.() -> Unit
