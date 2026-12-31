package com.whatnext.android.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.whatnext.android.R
import com.whatnext.android.model.AppState
import com.whatnext.android.model.ConnectPhase
import com.whatnext.android.model.QrMatrix
import com.whatnext.android.ui.components.WhatNextAvatar
import com.whatnext.android.ui.theme.LocalWhatNextColors
import com.whatnext.android.util.Countries
import com.whatnext.android.util.Country
import com.whatnext.android.util.FormatUtils
import kotlinx.coroutines.delay

private enum class SignupStep {
    ENTER_PHONE,
    VERIFY_CODE,
    PROFILE_INFO,
}

@Composable
fun ConnectScreen(
    state: AppState,
    onRequestQr: () -> Unit,
    onRequestPairCode: (String) -> Unit,
    onCompletePhoneSignup: (phone: String, name: String, about: String) -> Unit,
    onConfirmPasskey: () -> Unit,
    onEnterDemo: () -> Unit,
    onToggleTheme: () -> Unit,
    onResetSavedSession: () -> Unit = onRequestQr,
) {
    val colors = LocalWhatNextColors.current
    val clipboard = LocalClipboardManager.current

    // Default to REAL live WhatsApp linking!
    // 0 = Link with Phone (real WhatsApp 8-digit code), 1 = Scan QR Code (real WhatsApp)
    var primaryTab by remember { mutableIntStateOf(if (state.connectPhase == ConnectPhase.QR && state.qrMatrix != null) 1 else 0) }
    var showOfflineSignup by remember { mutableStateOf(false) }
    var dismissReconnectBanner by remember { mutableStateOf(false) }
    var codeCopied by remember { mutableStateOf(false) }

    var selectedCountry by remember { mutableStateOf(Countries.byIso("US")) }
    var showCountryPicker by remember { mutableStateOf(false) }
    var phoneInput by remember { mutableStateOf("") }

    // Offline local signup state (secondary option)
    var signupStep by remember { mutableStateOf(SignupStep.ENTER_PHONE) }
    var showConfirmNumberDialog by remember { mutableStateOf(false) }
    var generatedCode by remember { mutableStateOf("") }
    var otpInput by remember { mutableStateOf("") }
    var otpError by remember { mutableStateOf<String?>(null) }
    var resendSeconds by remember { mutableIntStateOf(30) }
    var displayName by remember { mutableStateOf("") }
    var aboutText by remember { mutableStateOf("Hey there! I am using P Life.") }

    LaunchedEffect(signupStep, generatedCode) {
        if (signupStep == SignupStep.VERIFY_CODE) {
            resendSeconds = 30
            while (resendSeconds > 0) {
                delay(1000L)
                resendSeconds--
            }
        }
    }

    LaunchedEffect(codeCopied) {
        if (codeCopied) {
            delay(2000L)
            codeCopied = false
        }
    }

    val normalizedFullPhone = FormatUtils.combineDialAndLocal(selectedCountry.dial, phoneInput)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.connectWash)
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Brand bar
        Row(
            modifier = Modifier.fillMaxWidth().height(56.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Image(
                    painter = painterResource(if (colors.isDark) R.drawable.ic_whatnext_brand_white else R.drawable.ic_whatnext_brand),
                    contentDescription = "P Life",
                    modifier = Modifier.size(30.dp),
                )
                Text(
                    text = "P Life",
                    color = colors.connectInk,
                    fontSize = 21.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
            IconButton(onClick = onToggleTheme) {
                Icon(
                    imageVector = if (colors.isDark) Icons.Filled.LightMode else Icons.Filled.DarkMode,
                    contentDescription = "Theme",
                    tint = colors.connectInkSecondary,
                )
            }
        }

        Spacer(Modifier.height(14.dp))

        // Main Card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(colors.connectCard)
                .border(1.dp, colors.connectHairline.copy(alpha = 0.45f), RoundedCornerShape(24.dp))
                .padding(horizontal = 22.dp, vertical = 26.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            when {
                state.connectPhase == ConnectPhase.PASSKEY && !state.passkeyCode.isNullOrBlank() -> {
                    Icon(Icons.Filled.Key, contentDescription = null, tint = colors.connectButtonGreen, modifier = Modifier.size(38.dp))
                    Spacer(Modifier.height(12.dp))
                    Text("Confirm Passkey Code", color = colors.connectInk, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(8.dp))
                    Text("Verify this code matches your primary phone.", color = colors.connectInkSecondary, fontSize = 14.sp, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(18.dp))
                    PairCodeTiles(state.passkeyCode)
                    Spacer(Modifier.height(20.dp))
                    Button(
                        onClick = onConfirmPasskey,
                        colors = ButtonDefaults.buttonColors(containerColor = colors.connectButtonGreen, contentColor = Color.White),
                        shape = RoundedCornerShape(26.dp),
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                    ) { Text("Confirm Link", fontWeight = FontWeight.SemiBold) }
                }

                showOfflineSignup -> {
                    // Secondary local-only offline signup wizard
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Start,
                    ) {
                        Text(
                            text = "← Back to live WhatsApp link",
                            color = colors.connectLinkGreen,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.clickable {
                                showOfflineSignup = false
                                signupStep = SignupStep.ENTER_PHONE
                            }.padding(vertical = 4.dp),
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.bgSearch)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Filled.Info, contentDescription = null, tint = colors.warning, modifier = Modifier.size(16.dp))
                        Text(
                            text = "Local-only offline profile. You won't reach real WhatsApp users until you link WhatsApp.",
                            color = colors.connectInkSecondary,
                            fontSize = 12.sp,
                        )
                    }
                    Spacer(Modifier.height(16.dp))

                    when (signupStep) {
                        SignupStep.ENTER_PHONE -> {
                            Text("Create offline profile", color = colors.connectInk, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(14.dp))
                            CountrySelectorPill(selectedCountry) { showCountryPicker = true }
                            Spacer(Modifier.height(12.dp))
                            PhoneField(selectedCountry, phoneInput) { phoneInput = it }
                            Spacer(Modifier.height(16.dp))
                            Button(
                                onClick = { showConfirmNumberDialog = true },
                                enabled = normalizedFullPhone != null,
                                colors = ButtonDefaults.buttonColors(containerColor = colors.connectButtonGreen, contentColor = Color.White),
                                shape = RoundedCornerShape(26.dp),
                                modifier = Modifier.fillMaxWidth().height(50.dp),
                            ) { Text("Next", fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
                        }

                        SignupStep.VERIFY_CODE -> {
                            Text("Verify +${selectedCountry.dial} $phoneInput", color = colors.connectInk, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                            Spacer(Modifier.height(12.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(colors.chipActive).border(1.dp, colors.connectButtonGreen.copy(alpha = 0.45f), RoundedCornerShape(14.dp)).padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(Icons.Filled.Sms, contentDescription = null, tint = colors.connectButtonGreen, modifier = Modifier.size(20.dp))
                                Text("Local code: ${generatedCode.take(3)}-${generatedCode.drop(3)}", color = colors.connectInk, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            }
                            Spacer(Modifier.height(14.dp))
                            OutlinedTextField(
                                value = otpInput,
                                onValueChange = { otpInput = it.filter(Char::isDigit).take(6); otpError = null },
                                placeholder = { Text("123456", color = colors.connectInkFaint, fontFamily = FontFamily.Monospace) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                                textStyle = LocalTextStyle.current.copy(fontSize = 24.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, letterSpacing = 6.sp),
                                shape = RoundedCornerShape(18.dp),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            otpError?.let { Spacer(Modifier.height(6.dp)); Text(it, color = colors.danger, fontSize = 12.5.sp) }
                            Spacer(Modifier.height(14.dp))
                            Button(
                                onClick = {
                                    if (otpInput == generatedCode) signupStep = SignupStep.PROFILE_INFO
                                    else otpError = "Incorrect code. Check the 6-digit code above."
                                },
                                enabled = otpInput.length == 6,
                                colors = ButtonDefaults.buttonColors(containerColor = colors.connectButtonGreen, contentColor = Color.White),
                                shape = RoundedCornerShape(26.dp),
                                modifier = Modifier.fillMaxWidth().height(50.dp),
                            ) { Text("Verify", fontWeight = FontWeight.SemiBold) }
                            Spacer(Modifier.height(10.dp))
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(
                                    text = if (resendSeconds > 0) "Resend (${resendSeconds}s)" else "Resend code",
                                    color = if (resendSeconds > 0) colors.connectInkFaint else colors.connectLinkGreen,
                                    fontSize = 13.sp,
                                    modifier = Modifier.clickable(enabled = resendSeconds == 0) {
                                        generatedCode = (100000..999999).random().toString()
                                        otpInput = ""
                                    },
                                )
                                Text("Wrong number?", color = colors.connectLinkGreen, fontSize = 13.sp, modifier = Modifier.clickable { signupStep = SignupStep.ENTER_PHONE })
                            }
                        }

                        SignupStep.PROFILE_INFO -> {
                            Text("Profile info", color = colors.connectInk, fontSize = 21.sp, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(14.dp))
                            WhatNextAvatar(name = displayName.ifBlank { "P Life" }, seed = 0, size = 72.dp, isOwn = true)
                            Spacer(Modifier.height(14.dp))
                            OutlinedTextField(displayName, { displayName = it }, label = { Text("Your name") }, singleLine = true, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth())
                            Spacer(Modifier.height(10.dp))
                            OutlinedTextField(aboutText, { aboutText = it }, label = { Text("About") }, singleLine = true, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth())
                            Spacer(Modifier.height(18.dp))
                            Button(
                                onClick = {
                                    val clean = normalizedFullPhone ?: (selectedCountry.dial + phoneInput)
                                    onCompletePhoneSignup(clean, displayName, aboutText)
                                },
                                enabled = displayName.trim().isNotEmpty(),
                                colors = ButtonDefaults.buttonColors(containerColor = colors.connectButtonGreen, contentColor = Color.White),
                                shape = RoundedCornerShape(26.dp),
                                modifier = Modifier.fillMaxWidth().height(50.dp),
                            ) { Text("Start Offline Profile", fontWeight = FontWeight.SemiBold) }
                        }
                    }
                }

                state.startError != null -> {
                    Icon(Icons.Filled.ErrorOutline, contentDescription = null, tint = colors.danger, modifier = Modifier.size(44.dp))
                    Spacer(Modifier.height(12.dp))
                    Text("Unable to start WhatsApp engine", color = colors.connectInk, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(8.dp))
                    Text(state.startError, color = colors.connectInkSecondary, fontSize = 13.sp, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(18.dp))
                    Button(
                        onClick = onRequestQr,
                        colors = ButtonDefaults.buttonColors(containerColor = colors.connectButtonGreen, contentColor = Color.White),
                        shape = RoundedCornerShape(22.dp),
                    ) { Text("Retry") }
                }

                state.hasSavedSession && !dismissReconnectBanner && state.pairCode.isNullOrBlank() -> {
                    Spacer(Modifier.height(10.dp))
                    CircularProgressIndicator(color = colors.connectButtonGreen, strokeWidth = 3.dp)
                    Spacer(Modifier.height(16.dp))
                    Text("Reconnecting to your WhatsApp account…", color = colors.connectInk, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(6.dp))
                    Text("Restoring your live session with WhatsApp servers.", color = colors.connectInkSecondary, fontSize = 13.5.sp, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(22.dp))
                    OutlinedButton(
                        onClick = {
                            dismissReconnectBanner = true
                            onResetSavedSession()
                        },
                        shape = RoundedCornerShape(22.dp),
                    ) { Text("Switch account / link new device", color = colors.connectLinkGreen) }
                }

                else -> {
                    // 2-Tab Mode Pill Switcher (Live WhatsApp ONLY)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(22.dp))
                            .background(colors.bgSearch)
                            .padding(4.dp),
                    ) {
                        ModeSwitchTab(
                            label = "Link with Phone",
                            selected = primaryTab == 0,
                            modifier = Modifier.weight(1f),
                            onClick = { primaryTab = 0 },
                        )
                        ModeSwitchTab(
                            label = "Scan QR Code",
                            selected = primaryTab == 1,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                primaryTab = 1
                                if (state.qrMatrix == null || state.qrExpired || (System.currentTimeMillis() - state.qrReceivedAtMs) > 15_000L) {
                                    onRequestQr()
                                }
                            },
                        )
                    }

                    Spacer(Modifier.height(12.dp))
                    // Live WhatsApp server connection indicator
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .background(colors.bgSearch)
                            .padding(horizontal = 12.dp, vertical = 5.dp),
                    ) {
                        Box(
                            Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(if (state.whatsappServerReady) Color(0xFF25D366) else Color(0xFFF5A623)),
                        )
                        Text(
                            text = if (state.whatsappServerReady) "Connected to WhatsApp servers" else "Connecting to WhatsApp servers…",
                            color = colors.connectInkSecondary,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium,
                        )
                        if (!state.whatsappServerReady) {
                            Text(
                                text = "Retry",
                                color = colors.connectLinkGreen,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .clickable(onClick = onRequestQr)
                                    .padding(start = 4.dp),
                            )
                        }
                    }
                    if (!state.whatsappServerReady && !state.connectionStatusDetail.isNullOrBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = state.connectionStatusDetail,
                            color = colors.connectInkFaint,
                            fontSize = 11.5.sp,
                            textAlign = TextAlign.Center,
                        )
                    }

                    Spacer(Modifier.height(16.dp))

                    if (primaryTab == 0) {
                        Text(
                            text = "Connect Real WhatsApp",
                            color = colors.connectInk,
                            fontSize = 23.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Enter your WhatsApp phone number to receive an 8-digit code and chat with real WhatsApp users.",
                            color = colors.connectInkSecondary,
                            fontSize = 13.5.sp,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(20.dp))

                        CountrySelectorPill(selectedCountry) { showCountryPicker = true }
                        Spacer(Modifier.height(12.dp))
                        PhoneField(selectedCountry, phoneInput) { phoneInput = it }
                        if (normalizedFullPhone != null) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "Will link: +$normalizedFullPhone",
                                color = colors.connectLinkGreen,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                        Spacer(Modifier.height(16.dp))

                        Button(
                            onClick = { normalizedFullPhone?.let(onRequestPairCode) },
                            enabled = normalizedFullPhone != null && !state.isRequestingPairCode,
                            colors = ButtonDefaults.buttonColors(containerColor = colors.connectButtonGreen, contentColor = Color.White),
                            shape = RoundedCornerShape(26.dp),
                            modifier = Modifier.fillMaxWidth().height(50.dp),
                        ) {
                            if (state.isRequestingPairCode) {
                                CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(10.dp))
                                Text("Requesting code…", fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                            } else {
                                Text("Get 8-Digit WhatsApp Code", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }

                        if (!state.pairError.isNullOrBlank()) {
                            Spacer(Modifier.height(14.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(colors.danger.copy(alpha = 0.14f))
                                    .border(1.dp, colors.danger.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(Icons.Filled.ErrorOutline, contentDescription = null, tint = colors.danger, modifier = Modifier.size(18.dp))
                                Text(state.pairError, color = colors.danger, fontSize = 12.5.sp)
                            }
                        }

                        if (!state.pairCode.isNullOrBlank()) {
                            Spacer(Modifier.height(22.dp))
                            Text("Your WhatsApp pairing code:", color = colors.connectInk, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.height(10.dp))
                            PairCodeTiles(state.pairCode)
                            Spacer(Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = {
                                        clipboard.setText(AnnotatedString(state.pairCode.replace("-", "")))
                                        codeCopied = true
                                    },
                                    shape = RoundedCornerShape(20.dp),
                                ) {
                                    Icon(if (codeCopied) Icons.Filled.Check else Icons.Filled.ContentCopy, contentDescription = null, tint = colors.connectLinkGreen, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (codeCopied) "Copied!" else "Copy code", color = colors.connectLinkGreen, fontWeight = FontWeight.SemiBold)
                                }
                                OutlinedButton(
                                    onClick = { normalizedFullPhone?.let(onRequestPairCode) },
                                    enabled = normalizedFullPhone != null && !state.isRequestingPairCode,
                                    shape = RoundedCornerShape(20.dp),
                                ) {
                                    Icon(Icons.Filled.Refresh, contentDescription = null, tint = colors.connectInkSecondary, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("New code", color = colors.connectInkSecondary, fontWeight = FontWeight.Medium)
                                }
                            }
                            Spacer(Modifier.height(16.dp))
                            Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                StepRow(1, "Open WhatsApp on your phone", colors.connectInk, colors.connectHairline)
                                StepRow(2, "Tap notification \"Enter code to link new device\" (or Settings → Linked devices → Link a device → Link with phone number instead)", colors.connectInk, colors.connectHairline)
                                StepRow(3, "Type the 8-digit code shown above", colors.connectInk, colors.connectHairline)
                            }
                        }
                    } else {
                        Text(
                            text = "Scan QR with WhatsApp",
                            color = colors.connectInk,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Scan this live QR code from WhatsApp on your phone to message real WhatsApp users.",
                            color = colors.connectInkSecondary,
                            fontSize = 13.5.sp,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(20.dp))

                        Box(
                            modifier = Modifier
                                .size(256.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color.White)
                                .border(1.dp, colors.connectHairline, RoundedCornerShape(16.dp))
                                .padding(20.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            when {
                                state.qrExpired -> {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Icon(Icons.Filled.Refresh, contentDescription = null, tint = colors.connectQrInk, modifier = Modifier.size(34.dp))
                                        Spacer(Modifier.height(8.dp))
                                        Text("QR code expired", color = colors.connectQrInk, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                        Spacer(Modifier.height(6.dp))
                                        TextButton(onClick = onRequestQr) { Text("Reload QR", color = colors.connectButtonGreen) }
                                    }
                                }
                                state.qrMatrix != null -> QrMatrixCanvas(matrix = state.qrMatrix, ink = colors.connectQrInk)
                                else -> {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        CircularProgressIndicator(color = colors.connectButtonGreen, strokeWidth = 3.dp)
                                        Spacer(Modifier.height(12.dp))
                                        Text("Connecting to WhatsApp…", color = Color(0xFF54656F), fontSize = 12.sp)
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.height(12.dp))
                        OutlinedButton(
                            onClick = onRequestQr,
                            shape = RoundedCornerShape(20.dp),
                        ) {
                            Icon(Icons.Filled.Refresh, contentDescription = null, tint = colors.connectLinkGreen, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Refresh QR code", color = colors.connectLinkGreen, fontWeight = FontWeight.SemiBold)
                        }

                        if (!state.pairError.isNullOrBlank()) {
                            Spacer(Modifier.height(12.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(colors.danger.copy(alpha = 0.14f))
                                    .border(1.dp, colors.danger.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(Icons.Filled.ErrorOutline, contentDescription = null, tint = colors.danger, modifier = Modifier.size(18.dp))
                                Text(state.pairError, color = colors.danger, fontSize = 12.5.sp)
                            }
                        }

                        Spacer(Modifier.height(16.dp))
                        Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            StepRow(1, "Open WhatsApp on your phone", colors.connectInk, colors.connectHairline)
                            StepRow(2, "Tap Settings → Linked devices", colors.connectInk, colors.connectHairline)
                            StepRow(3, "Tap Link a device and point at this code", colors.connectInk, colors.connectHairline)
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = "Linking on the same phone? Use Link with Phone (8-digit code). Also make sure WhatsApp → Linked devices has fewer than 4 linked devices.",
                            color = colors.connectInkSecondary,
                            fontSize = 12.sp,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(18.dp))

        // Demo entry pill
        Row(
            modifier = Modifier
                .height(38.dp)
                .clip(RoundedCornerShape(19.dp))
                .background(colors.connectCard)
                .border(1.dp, colors.connectHairline, RoundedCornerShape(19.dp))
                .clickable(onClick = onEnterDemo)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(colors.connectLinkGreen))
            Text("Try demo session", color = colors.connectInk, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        }

        Spacer(Modifier.height(10.dp))
        Text(
            text = "Offline local profile (no WhatsApp network)",
            color = colors.connectInkSecondary,
            fontSize = 12.5.sp,
            modifier = Modifier.clickable {
                showOfflineSignup = true
                signupStep = SignupStep.ENTER_PHONE
            }.padding(6.dp),
        )

        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Filled.Lock, contentDescription = null, tint = colors.connectInkFaint, modifier = Modifier.size(14.dp))
            Text("Your personal messages are end-to-end encrypted", color = colors.connectInkFaint, fontSize = 12.sp)
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "P Life 0.3.1 • Powered by whatsapp-rust",
            color = colors.connectInkFaint,
            fontSize = 11.sp,
            textAlign = TextAlign.Center,
        )
    }

    if (showConfirmNumberDialog) {
        AlertDialog(
            onDismissRequest = { showConfirmNumberDialog = false },
            containerColor = colors.popup,
            title = { Text("Create offline profile?", color = colors.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("+${selectedCountry.dial} $phoneInput", color = colors.textPrimary, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                    Text("This creates a local profile on this device only. For real WhatsApp messaging, use Link with Phone instead.", color = colors.textSecondary, fontSize = 13.sp)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showConfirmNumberDialog = false
                    generatedCode = (100000..999999).random().toString()
                    otpInput = ""
                    otpError = null
                    signupStep = SignupStep.VERIFY_CODE
                }) { Text("Continue offline", color = colors.accent, fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { showConfirmNumberDialog = false }) { Text("Cancel", color = colors.textSecondary) }
            },
        )
    }

    if (showCountryPicker) {
        CountryPickerDialog(
            onSelect = { selectedCountry = it; showCountryPicker = false },
            onDismiss = { showCountryPicker = false },
        )
    }
}

@Composable
private fun CountrySelectorPill(country: Country, onClick: () -> Unit) {
    val colors = LocalWhatNextColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
            .clip(RoundedCornerShape(26.dp))
            .border(1.dp, colors.connectHairline, RoundedCornerShape(26.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = "${country.flag}  ${country.name} (+${country.dial})",
            color = colors.connectInk,
            fontSize = 15.sp,
        )
        Icon(Icons.Filled.KeyboardArrowDown, contentDescription = null, tint = colors.connectInkSecondary)
    }
}

@Composable
private fun PhoneField(country: Country, value: String, onValueChange: (String) -> Unit) {
    val colors = LocalWhatNextColors.current
    OutlinedTextField(
        value = value,
        onValueChange = { onValueChange(it.filter { ch -> ch.isDigit() || ch == ' ' || ch == '-' }) },
        placeholder = { Text("Phone number", color = colors.connectInkFaint) },
        leadingIcon = {
            Text("+${country.dial}", color = colors.connectInk, fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 12.dp))
        },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
        shape = RoundedCornerShape(26.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = colors.connectButtonGreen,
            unfocusedBorderColor = colors.connectHairline,
            focusedTextColor = colors.connectInk,
            unfocusedTextColor = colors.connectInk,
        ),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun ModeSwitchTab(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val colors = LocalWhatNextColors.current
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(if (selected) colors.connectButtonGreen else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(vertical = 9.dp, horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (selected) Color.White else colors.connectInkSecondary,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
    }
}

@Composable
private fun StepRow(number: Int, text: String, ink: Color, hairline: Color) {
    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(
            modifier = Modifier.size(22.dp).clip(CircleShape).border(1.dp, hairline, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(number.toString(), color = ink, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        }
        Text(text, color = ink, fontSize = 13.5.sp, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun PairCodeTiles(code: String) {
    val colors = LocalWhatNextColors.current
    val chars = code.replace("-", "").uppercase().padEnd(8, ' ').take(8)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        for (row in 0..1) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (col in 0..3) {
                    val ch = chars[row * 4 + col]
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(colors.bgSearch)
                            .border(1.dp, colors.connectHairline, RoundedCornerShape(10.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = ch.toString(),
                            color = colors.connectInk,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QrMatrixCanvas(matrix: QrMatrix, ink: Color) {
    Canvas(modifier = Modifier.fillMaxSize()) {
        val n = matrix.size.coerceAtLeast(1)
        val cell = size.minDimension / n.toFloat()
        for (y in 0 until n) {
            for (x in 0 until n) {
                if (matrix.isDark(x, y)) {
                    drawRect(
                        color = ink,
                        topLeft = Offset(x * cell, y * cell),
                        size = Size(cell + 0.5f, cell + 0.5f),
                    )
                }
            }
        }
    }
}

@Composable
private fun CountryPickerDialog(onSelect: (Country) -> Unit, onDismiss: () -> Unit) {
    val colors = LocalWhatNextColors.current
    var q by remember { mutableStateOf("") }
    val filtered = remember(q) {
        if (q.isBlank()) Countries.ALL
        else Countries.ALL.filter {
            it.name.contains(q, ignoreCase = true) || it.dial.contains(q) || it.iso.equals(q, ignoreCase = true)
        }
    }
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 520.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(colors.popup)
                .padding(16.dp),
        ) {
            Text("Choose country", color = colors.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = q,
                onValueChange = { q = it },
                placeholder = { Text("Search country or code", color = colors.textFaint) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            LazyColumn {
                items(filtered) { country ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(country) }
                            .padding(vertical = 10.dp, horizontal = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("${country.flag}  ${country.name}", color = colors.textPrimary, fontSize = 14.sp, modifier = Modifier.weight(1f))
                        Text("+${country.dial}", color = colors.textSecondary, fontSize = 14.sp)
                    }
                }
            }
        }
    }
}
