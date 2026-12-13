package dev.nestorida.readex.ui.account

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.view.WindowManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.nestorida.readex.data.repository.AccountRepository
import dev.nestorida.readex.domain.model.UserIdentity
import dev.nestorida.readex.ui.theme.ReadexColors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
fun AccountDialog(
    identity: UserIdentity?,
    pendingSyncCount: Int,
    accountRepository: AccountRepository,
    onDismiss: () -> Unit,
    onSignedIn: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    DisposableEffect(identity == null) {
        val window = (context as? Activity)?.window
        if (identity == null) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            shape = RoundedCornerShape(16.dp),
            color = ReadexColors.Card,
            border = BorderStroke(1.dp, ReadexColors.Border),
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = if (identity != null) "MangaDex account" else "Connect MangaDex",
                        style = MaterialTheme.typography.headlineMedium,
                        color = ReadexColors.Ink,
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close", tint = ReadexColors.Muted)
                    }
                }

                if (identity != null) {
                    var syncing by remember { mutableStateOf(false) }
                    var statusMessage by remember { mutableStateOf<String?>(null) }

                    Text(
                        text = "Signed in as ${identity.username}. Your reading statuses, follows, custom lists, and read markers sync with MangaDex.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = ReadexColors.Muted,
                    )
                    if (pendingSyncCount > 0) {
                        Text(
                            text = "$pendingSyncCount offline change(s) queued to sync.",
                            style = MaterialTheme.typography.labelLarge,
                            color = ReadexColors.AccentSoft,
                        )
                    }
                    statusMessage?.let {
                        Text(text = it, style = MaterialTheme.typography.bodySmall, color = ReadexColors.AccentLight)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = {
                                syncing = true
                                statusMessage = null
                                scope.launch {
                                    try {
                                        accountRepository.syncLibrary(identity.id)
                                        statusMessage = "Library synced."
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (e: Exception) {
                                        statusMessage = e.localizedMessage ?: "Sync failed."
                                    } finally {
                                        syncing = false
                                    }
                                }
                            },
                            enabled = !syncing,
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = ReadexColors.Accent,
                                contentColor = ReadexColors.OnAccent,
                            ),
                        ) {
                            Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (syncing) "Syncing..." else "Sync now", fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    accountRepository.logout()
                                    onDismiss()
                                }
                            },
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, ReadexColors.Border),
                        ) {
                            Text("Disconnect", color = ReadexColors.Danger)
                        }
                    }
                } else {
                    var username by remember { mutableStateOf("") }
                    var password by remember { mutableStateOf("") }
                    var clientId by remember { mutableStateOf("") }
                    var clientSecret by remember { mutableStateOf("") }
                    var totp by remember { mutableStateOf("") }
                    var busy by remember { mutableStateOf(false) }
                    var error by remember { mutableStateOf<String?>(null) }

                    Text(
                        text = "Sign in using an approved MangaDex Personal API Client. Your password is used once and discarded; tokens and client secret are encrypted with Android Keystore.",
                        style = MaterialTheme.typography.bodySmall,
                        color = ReadexColors.Muted,
                    )

                    TextButton(
                        onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse("https://mangadex.org/settings")),
                                )
                            }
                        },
                    ) {
                        Text("Open MangaDex API client settings", color = ReadexColors.AccentSoft)
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            Icons.AutoMirrored.Rounded.OpenInNew,
                            contentDescription = null,
                            tint = ReadexColors.AccentSoft,
                            modifier = Modifier.size(15.dp),
                        )
                    }

                    val fieldColors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = ReadexColors.Elevated,
                        unfocusedContainerColor = ReadexColors.Elevated,
                        focusedBorderColor = ReadexColors.AccentSoft,
                        unfocusedBorderColor = ReadexColors.Border,
                        focusedTextColor = ReadexColors.Ink,
                        unfocusedTextColor = ReadexColors.Ink,
                    )

                    OutlinedTextField(
                        value = username,
                        onValueChange = { username = it },
                        label = { Text("MangaDex username") },
                        singleLine = true,
                        colors = fieldColors,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("Password") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        colors = fieldColors,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = clientId,
                        onValueChange = { clientId = it },
                        label = { Text("Personal client ID") },
                        singleLine = true,
                        colors = fieldColors,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = clientSecret,
                        onValueChange = { clientSecret = it },
                        label = { Text("Personal client secret") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        colors = fieldColors,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = totp,
                        onValueChange = { totp = it },
                        label = { Text("2FA code (optional)") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        colors = fieldColors,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    error?.let {
                        Text(text = it, style = MaterialTheme.typography.bodySmall, color = ReadexColors.Danger)
                    }

                    Spacer(Modifier.height(2.dp))
                    Button(
                        onClick = {
                            busy = true
                            error = null
                            val submittedPass = password
                            val submittedOtp = totp.trim()
                            scope.launch {
                                try {
                                    accountRepository.login(
                                        clientId = clientId.trim(),
                                        clientSecret = clientSecret.trim(),
                                        username = username.trim(),
                                        password = submittedPass,
                                        totp = submittedOtp,
                                    )
                                    onSignedIn()
                                    onDismiss()
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    error = e.localizedMessage ?: "Could not connect to MangaDex."
                                } finally {
                                    password = ""
                                    totp = ""
                                    busy = false
                                }
                            }
                        },
                        enabled = !busy && username.isNotBlank() && password.isNotBlank() &&
                            clientId.isNotBlank() && clientSecret.isNotBlank(),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ReadexColors.Accent,
                            contentColor = ReadexColors.OnAccent,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (busy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = ReadexColors.OnAccent,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Connecting...", fontWeight = FontWeight.Bold)
                        } else {
                            Text("Connect MangaDex", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}
