package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.security.PinSecurityManager
import com.example.security.PinVerifyResult
import kotlinx.coroutines.launch

/**
 * Full-screen PIN lock gate shown when opening WorkGuard while "Lock WorkGuard with PIN"
 * is enabled from the Owner Console. Background sync and live location keep running uninterrupted.
 */
@Composable
fun AppOpenPinGateScreen(
    hasAdminPin: Boolean,
    pinSecurityManager: PinSecurityManager,
    onUnlocked: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var pinInput by remember { mutableStateOf("") }
    var errorText by remember { mutableStateOf<String?>(null) }
    var isChecking by remember { mutableStateOf(false) }

    val submitPin: () -> Unit = {
        if (!isChecking) {
            if (!pinSecurityManager.isValidPinFormat(pinInput)) {
                errorText = "Enter a 4–6 digit PIN."
            } else {
                isChecking = true
                errorText = null
                scope.launch {
                    if (!hasAdminPin) {
                        val saved = pinSecurityManager.setAdminPin(pinInput)
                        isChecking = false
                        if (saved) {
                            pinInput = ""
                            onUnlocked()
                        } else {
                            errorText = "Unable to save PIN. Use 4–6 digits."
                        }
                    } else {
                        when (val res = pinSecurityManager.verifyPin(pinInput)) {
                            PinVerifyResult.Success -> {
                                isChecking = false
                                pinInput = ""
                                onUnlocked()
                            }
                            is PinVerifyResult.WrongPin -> {
                                isChecking = false
                                pinInput = ""
                                errorText = "Wrong PIN. ${res.remainingAttempts} attempts left."
                            }
                            is PinVerifyResult.LockedOut -> {
                                isChecking = false
                                pinInput = ""
                                errorText = "Too many attempts. Try again in ${res.remainingSeconds}s."
                            }
                            PinVerifyResult.NotConfigured -> {
                                isChecking = false
                                errorText = "Set a new 4–6 digit PIN to continue."
                            }
                        }
                    }
                }
            }
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        containerColor = cs.background,
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 380.dp)
                    .testTag("app_open_pin_gate_card"),
                shape = MaterialTheme.shapes.extraLarge,
                color = cs.surface,
                border = BorderStroke(1.dp, cs.outlineVariant),
                tonalElevation = 2.dp,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(64.dp)
                            .clip(CircleShape)
                            .background(cs.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Lock,
                            contentDescription = "WorkGuard locked",
                            tint = cs.onPrimaryContainer,
                            modifier = Modifier.size(30.dp),
                        )
                    }

                    Text(
                        text = if (hasAdminPin) "WorkGuard Locked" else "Set WorkGuard PIN",
                        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = cs.onSurface,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = if (hasAdminPin) {
                            "Enter Admin PIN to open WorkGuard.\nProtection stays active in background."
                        } else {
                            "Create a 4–6 digit Admin PIN to protect opening WorkGuard."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )

                    Spacer(modifier = Modifier.height(4.dp))

                    OutlinedTextField(
                        value = pinInput,
                        onValueChange = { raw ->
                            val filtered = raw.filter { it.isDigit() }.take(6)
                            pinInput = filtered
                            errorText = null
                        },
                        label = { Text(if (hasAdminPin) "Admin PIN" else "Create 4–6 digit PIN") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.NumberPassword,
                            imeAction = ImeAction.Done,
                        ),
                        keyboardActions = KeyboardActions(onDone = { submitPin() }),
                        isError = !errorText.isNullOrBlank(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("app_open_pin_input"),
                    )

                    if (!errorText.isNullOrBlank()) {
                        Text(
                            text = errorText.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.error,
                            textAlign = TextAlign.Center,
                        )
                    }

                    Button(
                        onClick = submitPin,
                        enabled = !isChecking && pinInput.length >= 4,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("app_open_pin_unlock_button"),
                    ) {
                        Text(if (hasAdminPin) "Unlock WorkGuard" else "Save PIN & Unlock")
                    }
                }
            }
        }
    }
}
