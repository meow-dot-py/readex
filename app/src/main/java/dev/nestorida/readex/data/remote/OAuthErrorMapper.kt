package dev.nestorida.readex.data.remote

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.IOException

class RemoteApiException(
    val statusCode: Int,
    val retryAfterSeconds: Long? = null,
    message: String = defaultMessage(statusCode, retryAfterSeconds),
) : IOException(message) {
    companion object {
        fun defaultMessage(status: Int, retryAfter: Long?): String = when (status) {
            401 -> "Please reconnect your MangaDex account."
            403 -> "MangaDex denied this action. Check your personal client's permissions."
            404 -> "This title or chapter is no longer available."
            429 -> {
                val waitHint = retryAfter?.takeIf { it in 1..3600 }?.let { " in ${it}s." } ?: " shortly."
                "MangaDex is busy. Try again$waitHint"
            }
            else -> "MangaDex returned HTTP $status."
        }
    }
}

@Serializable
private data class OAuthErrorBody(
    val error: String = "",
    @SerialName("error_description") val errorDescription: String = "",
)

object OAuthErrorMapper {
    private val json = Json { ignoreUnknownKeys = true }

    fun mapTokenFailure(status: Int, rawBody: String, refreshing: Boolean): IOException {
        if (status == 429) {
            return IOException("Too many sign-in attempts. Please wait a moment and try again.")
        }
        val parsed = runCatching { json.decodeFromString<OAuthErrorBody>(rawBody) }.getOrNull()
        val code = parsed?.error.orEmpty()
        val detail = parsed?.errorDescription.orEmpty()
        val hint = when (code) {
            "invalid_client" ->
                "Check the full personal-client-... ID and matching secret in MangaDex settings."
            "unauthorized_client" ->
                "Check that your personal API client is approved and active for this account."
            "invalid_grant" -> when {
                refreshing -> "Your session expired. Reconnect your MangaDex account to renew it."
                detail.equals("Account is not fully set up", ignoreCase = true) ->
                    "Sign in on mangadex.org first and complete any required account steps."
                detail.equals("Invalid user credentials", ignoreCase = true) ->
                    "MangaDex rejected the username or password. Verify them on mangadex.org."
                else ->
                    "Check your MangaDex credentials and verify this account owns the personal client."
            }
            "invalid_request", "unsupported_grant_type", "invalid_scope" ->
                "MangaDex rejected the OAuth request format."
            "access_denied" ->
                "Access was denied. Check your account and personal client approval on MangaDex."
            "temporarily_unavailable", "server_error" ->
                "The MangaDex authentication service is temporarily unavailable. Try again later."
            else ->
                return IOException("MangaDex token request failed (HTTP $status).")
        }
        return IOException("MangaDex sign-in failed (HTTP $status · $code). $hint")
    }
}
