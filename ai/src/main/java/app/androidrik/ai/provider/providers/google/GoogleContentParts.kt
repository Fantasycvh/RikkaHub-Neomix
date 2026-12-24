package app.androidrik.ai.provider.providers.google

import app.androidrik.ai.ui.GoogleThoughtMetadata
import app.androidrik.ai.ui.GOOGLE_PART_INDEX
import app.androidrik.ai.ui.GOOGLE_REPLY_ID
import app.androidrik.ai.ui.ServerToolMetadata
import app.androidrik.ai.ui.ServerToolProtocol
import app.androidrik.ai.ui.ServerToolStatus
import app.androidrik.ai.ui.UIMessagePart
import app.androidrik.ai.ui.metadataAs
import app.androidrik.ai.ui.toMetadata
import app.androidrik.common.http.jsonObjectOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Keep the provider order even though a server call and its later result share one UI card. */
internal class GoogleReplyOrder(private val id: String) {
    private var inToolTurn = false
    private var previousType: Class<out UIMessagePart>? = null

    fun record(part: UIMessagePart, index: Int, streaming: Boolean): UIMessagePart {
        val tool = part is UIMessagePart.Tool || part is UIMessagePart.ServerTool
        if (tool) inToolTurn = true
        if (!inToolTurn) return part
        // Adjacent unsigned tokens share a single UI part. Never split a token stream
        // just to attach positions, or overwrite a tool's index with a detached signature.
        if (part is UIMessagePart.Text && part.text.isEmpty()) return part
        val sameKind = previousType == part.javaClass
        previousType = part.javaClass
        if (streaming && !tool && part.metadata == null && sameKind) return part
        val tagged = JsonObject(part.metadata.orEmpty() + mapOf(
            GOOGLE_REPLY_ID to JsonPrimitive(id),
            GOOGLE_PART_INDEX to JsonPrimitive(index),
        ))
        return when (part) {
            is UIMessagePart.Tool -> part.copy(metadata = tagged)
            is UIMessagePart.ServerTool -> part.copy(metadata = tagged)
            is UIMessagePart.Text -> part.copy(metadata = tagged)
            is UIMessagePart.Reasoning -> part.copy(metadata = tagged)
            is UIMessagePart.Image -> part.copy(metadata = tagged)
            else -> part
        }
    }
}

internal fun JsonObject.googleThoughtMetadata(): JsonObject? =
    stringOrNull("thoughtSignature")?.let { GoogleThoughtMetadata(thoughtSignature = it).toMetadata() }

internal fun JsonObject.googleServerTool(index: Int, fallbackId: () -> String): UIMessagePart.ServerTool? {
    val call = this["toolCall"]?.jsonObjectOrNull
    val result = this["toolResponse"]?.jsonObjectOrNull
    val payload = call ?: result ?: return null
    return UIMessagePart.ServerTool(
        toolCallId = payload.stringOrNull("id") ?: fallbackId(),
        toolName = payload.stringOrNull("toolType").orEmpty(),
        input = call?.get("args"),
        output = result?.get("response"),
        status = if (result != null) ServerToolStatus.COMPLETED else ServerToolStatus.IN_PROGRESS,
        metadata = ServerToolMetadata(
            protocol = ServerToolProtocol.GOOGLE_GENERATE_CONTENT,
            call = this.takeIf { call != null },
            callIndex = index.takeIf { call != null },
            result = this.takeIf { result != null },
            resultIndex = index.takeIf { result != null },
        ).toMetadata(),
    )
}

internal fun UIMessagePart.withGoogleSignature(signature: String): UIMessagePart? {
    val existing = metadataAs<GoogleThoughtMetadata>() ?: GoogleThoughtMetadata()
    if (existing.thoughtSignature != null) return null
    val signed = JsonObject(metadata.orEmpty() + existing.copy(thoughtSignature = signature).toMetadata())
    return when (this) {
        is UIMessagePart.Text -> copy(metadata = signed)
        is UIMessagePart.Tool -> copy(metadata = signed)
        is UIMessagePart.Image -> copy(metadata = signed)
        is UIMessagePart.Reasoning -> copy(metadata = signed)
        else -> null
    }
}
