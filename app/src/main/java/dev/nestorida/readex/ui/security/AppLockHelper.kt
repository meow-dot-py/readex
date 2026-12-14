package dev.nestorida.readex.ui.security

import android.app.Activity
import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import dev.nestorida.readex.ui.theme.InstrumentSerif
import dev.nestorida.readex.ui.theme.ReadexColors
import java.util.concurrent.atomic.AtomicLong

/**
 * Allows short internal system pickers (like the Android SAF folder picker) to return to Readex
 * without triggering an immediate biometric re-lock. Expires automatically after [TTL_MILLIS]
 * so abandoning the picker never leaves biometric lock suppressed indefinitely.
 */
object AppLockGuard {
    private const val TTL_MILLIS = 120_000L
    private val suppressedUntilMs = AtomicLong(0L)

    fun suppressNextResumeLock() {
        suppressedUntilMs.set(SystemClock.elapsedRealtime() + TTL_MILLIS)
    }

    fun clearSuppression() {
        suppressedUntilMs.set(0L)
    }

    fun consumeSuppression(): Boolean {
        val until = suppressedUntilMs.getAndSet(0L)
        return until > 0L && SystemClock.elapsedRealtime() <= until
    }
}

object WindowPrivacyHelper {
    /**
     * Enables or clears Android screenshot, screen-recording, and task-switcher preview protection.
     */
    fun applyScreenPrivacy(activity: Activity, secure: Boolean) {
        if (secure) {
            activity.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            activity.setRecentsScreenshotEnabled(!secure)
        }
    }
}

object BiometricAuthHelper {
    // BIOMETRIC_WEAK | DEVICE_CREDENTIAL is supported across API 26–36 in androidx.biometric 1.1.0
    // and automatically allows fingerprint, face unlock, or device PIN/pattern/password.
    private const val ALLOWED_AUTHENTICATORS =
        BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL

    fun canAuthenticate(context: Context): Boolean {
        val status = BiometricManager.from(context).canAuthenticate(ALLOWED_AUTHENTICATORS)
        return status == BiometricManager.BIOMETRIC_SUCCESS
    }

    fun authenticate(
        activity: FragmentActivity,
        title: String = "Unlock Readex",
        subtitle: String = "Use your fingerprint or device screen lock",
        onSuccess: () -> Unit,
        onError: (String?) -> Unit = {},
    ) {
        val executor = ContextCompat.getMainExecutor(activity)
        val prompt = BiometricPrompt(
            activity,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    onSuccess()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    val userCancelled = errorCode == BiometricPrompt.ERROR_USER_CANCELED ||
                        errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON ||
                        errorCode == BiometricPrompt.ERROR_CANCELED
                    onError(if (userCancelled) null else errString.toString())
                }
            },
        )
        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setAllowedAuthenticators(ALLOWED_AUTHENTICATORS)
            .build()
        runCatching { prompt.authenticate(promptInfo) }
            .onFailure { onError(it.localizedMessage ?: "Biometric authentication unavailable.") }
    }
}

@Composable
fun AppLockOverlay(
    errorMessage: String?,
    onRequestUnlock: () -> Unit,
    onMoveToBackground: () -> Unit,
) {
    BackHandler(enabled = true) {
        onMoveToBackground()
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ReadexColors.Paper)
            .padding(32.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(ReadexColors.Accent),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Bookmark,
                    contentDescription = null,
                    tint = ReadexColors.OnAccent,
                    modifier = Modifier.size(30.dp),
                )
            }
            Text(
                text = "Readex",
                style = MaterialTheme.typography.displayLarge.copy(fontFamily = InstrumentSerif),
                color = ReadexColors.Ink,
            )
            Text(
                text = "App is locked. Verify with your fingerprint or screen lock to continue.",
                style = MaterialTheme.typography.bodyMedium,
                color = ReadexColors.Muted,
                textAlign = TextAlign.Center,
            )
            errorMessage?.let { msg ->
                Text(
                    text = msg,
                    style = MaterialTheme.typography.bodySmall,
                    color = ReadexColors.Danger,
                    textAlign = TextAlign.Center,
                )
            }
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = onRequestUnlock,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = ReadexColors.Accent,
                    contentColor = ReadexColors.OnAccent,
                ),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Fingerprint,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text("Unlock", fontWeight = FontWeight.Bold)
            }
        }
    }
}
