package dev.nestorida.readex.data.remote

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.IOException

class RemoteApiException(
    val statusCode: Int,
    val retryAfterSeconds: Long? = null,
    val apiDetail: String? = null,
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

/** Token-endpoint failure with the sanitized OAuth error code (never the raw description). */
class OAuthTokenException(
    val statusCode: Int,
    val errorCode: String,
    message: String,
) : IOException(message) {
    /** True when retrying with the same client/refresh token can never succeed. */
    val isSessionDead: Boolean
        get() = errorCode in DEAD_SESSION_CODES

    private companion object {
        val DEAD_SESSION_CODES = setOf("invalid_grant", "invalid_client", "unauthorized_client")
    }
}

/** Thrown after a refresh proves the stored session is unusable; the session has already been cleared. */
class SessionExpiredException(message: String) : IOException(message)

@Serializable
private data class OAuthErrorBody(
    val error: String = "",
    @SerialName("error_description") val errorDescription: String = "",
)

@Serializable
private data class MangaDexErrorEnvelope(
    val errors: List<MangaDexErrorEntry> = emptyList(),
)

@Serializable
private data class MangaDexErrorEntry(
    val title: String = "",
    val detail: String = "",
)

object OAuthErrorMapper {
    private val json = Json { ignoreUnknownKeys = true }

    fun extractApiDetail(rawBody: String): String? {
        if (rawBody.isBlank()) return null
        val parsed = runCatching { json.decodeFromString<MangaDexErrorEnvelope>(rawBody.take(4096)) }.getOrNull()
        val first = parsed?.errors?.firstOrNull() ?: return null
        val raw = first.detail.ifBlank { first.title }.trim()
        if (raw.isBlank()) return null
        return raw.replace(Regex("\\s+"), " ").take(120)
    }

    fun mapProfileFetchFailure(e: RemoteApiException): IOException {
        if (e.statusCode == 400 && e.apiDetail?.contains("Invalid token sub format", ignoreCase = true) == true) {
            return IOException(
                "MangaDex issued a token missing its user ID (HTTP 400 · Invalid token sub format). " +
                    "This is a MangaDex-side issue with the personal client, not your password. " +
                    "Check or recreate your personal client in mangadex.org/settings.",
            )
        }
        return IOException("MangaDex issued the token, but fetching your profile failed (HTTP ${e.statusCode}).")
    }

    fun mapTokenFailure(status: Int, rawBody: String, refreshing: Boolean): OAuthTokenException {
        if (status == 429) {
            return OAuthTokenException(status, "rate_limited", "Too many sign-in attempts. Please wait a moment and try again.")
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
                return OAuthTokenException(status, "", "MangaDex token request failed (HTTP $status).")
        }
        return OAuthTokenException(status, code, "MangaDex sign-in failed (HTTP $status · $code). $hint")
    }
}
