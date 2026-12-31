package com.raju.vaultx.ui.vault

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import com.raju.vaultx.data.vault.VaultAuthManager
import com.raju.vaultx.data.vault.VaultLockType
import kotlin.math.hypot

@Composable
fun VaultLockScreen(
    auth: VaultAuthManager,
    isConfigured: Boolean,
    configuredLockType: VaultLockType,
    biometricEnabled: Boolean,
    hidePatternLine: Boolean,
    onSetupComplete: (VaultLockType, String, Boolean) -> Unit,
    onVerifyFallback: (String) -> Boolean,
    onBiometricUnlocked: () -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val activity = context as? FragmentActivity
    val canBio = remember { auth.canUseBiometrics() }

    if (!isConfigured) {
        VaultSetupWizard(canBio, hidePatternLine, onSetupComplete, onClose)
        return
    }

    var errorText by remember { mutableStateOf<String?>(null) }
    var triggeredBioOnce by remember { mutableStateOf(false) }

    fun launchBiometric() {
        if (activity != null && canBio && biometricEnabled) {
            auth.showBiometricPrompt(
                activity = activity,
                fallbackLabel = when (configuredLockType) {
                    VaultLockType.PIN -> "PIN"
                    VaultLockType.PASSWORD -> "Password"
                    VaultLockType.PATTERN -> "Pattern"
                },
                onSuccess = onBiometricUnlocked,
                onUseFallback = { },
                onError = { err -> errorText = err }
            )
        }
    }

    LaunchedEffect(Unit) {
        if (!triggeredBioOnce && canBio && biometricEnabled) {
            triggeredBioOnce = true
            launchBiometric()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0C1117))
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onClose) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
            }
            Text("VaultX Private Vault", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            if (canBio && biometricEnabled) {
                IconButton(onClick = { launchBiometric() }) {
                    Icon(Icons.Filled.Fingerprint, contentDescription = "Fingerprint", tint = Color(0xFF2DD4BF))
                }
            } else {
                Spacer(Modifier.size(48.dp))
            }
        }

        Spacer(Modifier.height(14.dp))
        Icon(Icons.Filled.Lock, contentDescription = null, tint = Color(0xFF2DD4BF), modifier = Modifier.size(42.dp))
        Spacer(Modifier.height(8.dp))
        Text("Enter ${configuredLockType.label}", color = Color(0xFFF1F5F9), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Text("Stays unlocked until you close VaultX from background", color = Color(0xFF94A3B8), fontSize = 12.sp)
        if (errorText != null) {
            Spacer(Modifier.height(6.dp))
            Text(errorText!!, color = Color(0xFFF87171), fontSize = 13.sp, textAlign = TextAlign.Center)
        }

        Spacer(Modifier.height(20.dp))

        when (configuredLockType) {
            VaultLockType.PIN -> {
                NumericPinPad(
                    confirmLabel = "Unlock",
                    onSubmit = { pin ->
                        if (!onVerifyFallback(pin)) {
                            errorText = "Incorrect PIN. Try again."
                            false
                        } else true
                    }
                )
            }
            VaultLockType.PASSWORD -> {
                PasswordUnlockBox(
                    onSubmit = { pwd ->
                        if (!onVerifyFallback(pwd)) errorText = "Incorrect password. Try again."
                    }
                )
            }
            VaultLockType.PATTERN -> {
                PatternLockCanvas(
                    hideLine = hidePatternLine,
                    onPatternComplete = { seq ->
                        if (!onVerifyFallback(seq)) errorText = "Wrong pattern. Draw again."
                    }
                )
            }
        }

        if (canBio && biometricEnabled) {
            Spacer(Modifier.weight(1f))
            OutlinedButton(
                onClick = { launchBiometric() },
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFF2DD4BF))
            ) {
                Icon(Icons.Filled.Fingerprint, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Use Fingerprint")
            }
        }
    }
}

@Composable
private fun VaultSetupWizard(
    canUseBiometrics: Boolean,
    hidePatternLine: Boolean,
    onSave: (VaultLockType, String, Boolean) -> Unit,
    onCancel: () -> Unit
) {
    var chosenType by remember { mutableStateOf(VaultLockType.PIN) }
    var enableBio by remember { mutableStateOf(canUseBiometrics) }
    var firstSecret by remember { mutableStateOf<String?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0C1117))
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onCancel) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
            }
            Text("Setup VaultX Vault", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
        }

        Spacer(Modifier.height(8.dp))
        Text(
            if (firstSecret == null) "Choose your mandatory fallback lock (used if fingerprint fails or is unavailable)"
            else "Confirm your ${chosenType.label}",
            color = Color(0xFFCBD5E1),
            fontSize = 13.sp,
            textAlign = TextAlign.Center
        )

        if (firstSecret == null) {
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                VaultLockType.entries.forEach { t ->
                    FilterChip(selected = chosenType == t, onClick = { chosenType = t; errorMsg = null }, label = { Text(t.name, fontSize = 12.sp) })
                }
            }
            if (canUseBiometrics) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                    Checkbox(checked = enableBio, onCheckedChange = { enableBio = it })
                    Text("Enable Fingerprint Primary Unlock", color = Color.White, fontSize = 13.sp)
                }
            }
        }

        errorMsg?.let {
            Spacer(Modifier.height(6.dp))
            Text(it, color = Color(0xFFF87171), fontSize = 13.sp)
        }

        Spacer(Modifier.height(14.dp))

        when (chosenType) {
            VaultLockType.PIN -> {
                NumericPinPad(
                    confirmLabel = if (firstSecret == null) "Next" else "Confirm",
                    onSubmit = { pin ->
                        if (pin.length < 4) {
                            errorMsg = "PIN must be 4 to 8 digits"
                            false
                        } else if (firstSecret == null) {
                            firstSecret = pin
                            errorMsg = null
                            true
                        } else if (firstSecret == pin) {
                            onSave(chosenType, pin, enableBio)
                            true
                        } else {
                            errorMsg = "PINs did not match. Try again."
                            firstSecret = null
                            false
                        }
                    }
                )
            }
            VaultLockType.PASSWORD -> {
                PasswordUnlockBox(
                    buttonText = if (firstSecret == null) "Continue" else "Save Vault Lock",
                    onSubmit = { pwd ->
                        if (pwd.length < 4) errorMsg = "Password must be at least 4 characters"
                        else if (firstSecret == null) { firstSecret = pwd; errorMsg = null }
                        else if (firstSecret == pwd) onSave(chosenType, pwd, enableBio)
                        else { errorMsg = "Passwords did not match. Start over."; firstSecret = null }
                    }
                )
            }
            VaultLockType.PATTERN -> {
                PatternLockCanvas(
                    hideLine = hidePatternLine,
                    onPatternComplete = { seq ->
                        val dots = seq.split("-").filter { it.isNotEmpty() }
                        if (dots.size < 4) errorMsg = "Connect at least 4 dots"
                        else if (firstSecret == null) { firstSecret = seq; errorMsg = null }
                        else if (firstSecret == seq) onSave(chosenType, seq, enableBio)
                        else { errorMsg = "Patterns did not match. Draw again."; firstSecret = null }
                    }
                )
            }
        }
    }
}

@Composable
private fun NumericPinPad(confirmLabel: String, onSubmit: (String) -> Boolean) {
    val haptic = LocalHapticFeedback.current
    var pin by remember { mutableStateOf("") }

    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.height(28.dp), verticalAlignment = Alignment.CenterVertically) {
            val dotCount = maxOf(4, pin.length)
            for (i in 0 until dotCount) {
                Box(
                    modifier = Modifier
                        .size(14.dp)
                        .clip(CircleShape)
                        .background(if (i < pin.length) Color(0xFF2DD4BF) else Color(0xFF334155))
                )
            }
        }

        val rows = listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("DEL", "0", "OK"))
        rows.forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                row.forEach { key ->
                    Box(
                        modifier = Modifier
                            .size(68.dp)
                            .clip(CircleShape)
                            .background(
                                when (key) {
                                    "OK" -> Color(0xFF0D9488)
                                    "DEL" -> Color(0xFF1E293B)
                                    else -> Color(0xFF16202C)
                                }
                            )
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                when (key) {
                                    "DEL" -> if (pin.isNotEmpty()) pin = pin.dropLast(1)
                                    "OK" -> {
                                        val ok = onSubmit(pin)
                                        pin = ""
                                        if (!ok) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    }
                                    else -> if (pin.length < 8) pin += key
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        when (key) {
                            "DEL" -> Icon(Icons.AutoMirrored.Filled.Backspace, contentDescription = "Delete", tint = Color.White)
                            "OK" -> Text(confirmLabel, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            else -> Text(key, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PasswordUnlockBox(buttonText: String = "Unlock Vault", onSubmit: (String) -> Unit) {
    var pwd by remember { mutableStateOf("") }
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(
            value = pwd,
            onValueChange = { pwd = it },
            label = { Text("Vault Password") },
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true,
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                focusedBorderColor = Color(0xFF2DD4BF),
                unfocusedBorderColor = Color(0xFF475569)
            ),
            modifier = Modifier.fillMaxWidth()
        )
        Button(
            onClick = { val s = pwd; pwd = ""; onSubmit(s) },
            enabled = pwd.isNotEmpty(),
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0D9488)),
            modifier = Modifier.fillMaxWidth().height(48.dp)
        ) { Text(buttonText, color = Color.White, fontWeight = FontWeight.Bold) }
    }
}

@Composable
fun PatternLockCanvas(hideLine: Boolean, onPatternComplete: (String) -> Unit) {
    val haptic = LocalHapticFeedback.current
    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    val selectedDots = remember { mutableStateListOf<Int>() }
    var dragPos by remember { mutableStateOf<Offset?>(null) }

    fun dotCenter(index: Int, size: IntSize): Offset {
        val row = index / 3
        val col = index % 3
        val stepX = size.width / 3f
        val stepY = size.height / 3f
        return Offset(stepX * col + stepX / 2f, stepY * row + stepY / 2f)
    }

    fun tryHitDot(pos: Offset) {
        if (boxSize.width == 0) return
        val hitRadius = boxSize.width / 7.5f
        for (idx in 0..8) {
            if (idx in selectedDots) continue
            val c = dotCenter(idx, boxSize)
            if (hypot((pos.x - c.x).toDouble(), (pos.y - c.y).toDouble()) <= hitRadius) {
                selectedDots.add(idx)
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                break
            }
        }
    }

    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Canvas(
            modifier = Modifier
                .size(270.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xFF131A24))
                .border(1.dp, Color(0xFF283548), RoundedCornerShape(16.dp))
                .onSizeChanged { boxSize = it }
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragStart = { start -> selectedDots.clear(); dragPos = start; tryHitDot(start) },
                        onDrag = { change, _ -> change.consume(); dragPos = change.position; tryHitDot(change.position) },
                        onDragEnd = {
                            val pattern = selectedDots.joinToString("-")
                            selectedDots.clear()
                            dragPos = null
                            if (pattern.isNotEmpty()) onPatternComplete(pattern)
                        },
                        onDragCancel = { selectedDots.clear(); dragPos = null }
                    )
                }
        ) {
            val sz = IntSize(size.width.toInt(), size.height.toInt())
            if (!hideLine && selectedDots.isNotEmpty()) {
                for (i in 0 until selectedDots.size - 1) {
                    drawLine(Color(0xFF2DD4BF), dotCenter(selectedDots[i], sz), dotCenter(selectedDots[i + 1], sz), 9f, StrokeCap.Round)
                }
                dragPos?.let { cur ->
                    drawLine(Color(0x882DD4BF), dotCenter(selectedDots.last(), sz), cur, 7f, StrokeCap.Round)
                }
            }
            for (i in 0..8) {
                val center = dotCenter(i, sz)
                val active = !hideLine && i in selectedDots
                drawCircle(if (active) Color(0x442DD4BF) else Color(0x22FFFFFF), if (active) 28f else 22f, center)
                drawCircle(if (active) Color(0xFF2DD4BF) else Color(0xFF94A3B8), if (active) 12f else 9f, center)
            }
        }
        Spacer(Modifier.height(10.dp))
        Text("Draw pattern across at least 4 dots", color = Color(0xFF94A3B8), fontSize = 12.sp)
    }
}
