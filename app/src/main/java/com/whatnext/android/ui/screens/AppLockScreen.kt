package com.whatnext.android.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.whatnext.android.R
import com.whatnext.android.ui.theme.LocalWhatNextColors

@Composable
fun AppLockScreen(
    title: String = "P Life is locked",
    subtitle: String = "Enter your PIN to continue",
    minDigits: Int = 4,
    onVerifyOrSubmit: (String) -> Boolean,
    onBiometricClick: (() -> Unit)? = null,
    onCancel: (() -> Unit)? = null,
) {
    val colors = LocalWhatNextColors.current
    var entered by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.bgPanel)
            .systemBarsPadding()
            .padding(horizontal = 32.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(top = 36.dp)) {
            Image(
                painter = painterResource(if (colors.isDark) R.drawable.ic_whatnext_brand_white else R.drawable.ic_whatnext_brand),
                contentDescription = "P Life",
                modifier = Modifier.size(56.dp),
            )
            Spacer(Modifier.height(16.dp))
            Icon(Icons.Filled.Lock, contentDescription = null, tint = colors.accent, modifier = Modifier.size(22.dp))
            Spacer(Modifier.height(10.dp))
            Text(title, color = colors.textPrimary, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Text(error ?: subtitle, color = if (error != null) colors.danger else colors.textSecondary, fontSize = 14.sp)

            Spacer(Modifier.height(28.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                val dotCount = maxOf(minDigits, entered.length).coerceAtMost(8)
                for (i in 0 until dotCount) {
                    val filled = i < entered.length
                    Box(
                        modifier = Modifier
                            .size(16.dp)
                            .clip(CircleShape)
                            .background(if (filled) colors.accent else colors.bgPanelAlt)
                            .border(1.5.dp, if (filled) colors.accent else colors.border, CircleShape),
                    )
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            val rows = listOf(
                listOf("1", "2", "3"),
                listOf("4", "5", "6"),
                listOf("7", "8", "9"),
                listOf("OK", "0", "DEL"),
            )
            for (row in rows) {
                Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    for (key in row) {
                        Box(
                            modifier = Modifier
                                .size(74.dp)
                                .clip(CircleShape)
                                .background(if (key == "OK") colors.accent else colors.bgTile)
                                .clickable {
                                    error = null
                                    when (key) {
                                        "DEL" -> if (entered.isNotEmpty()) entered = entered.dropLast(1)
                                        "OK" -> {
                                            if (entered.length < minDigits) {
                                                error = "Enter at least $minDigits digits"
                                            } else if (!onVerifyOrSubmit(entered)) {
                                                error = "Incorrect PIN. Try again."
                                                entered = ""
                                            }
                                        }
                                        else -> {
                                            if (entered.length < 8) {
                                                entered += key
                                                if (entered.length >= minDigits && onVerifyOrSubmit(entered)) {
                                                    // unlocked
                                                }
                                            }
                                        }
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            when (key) {
                                "DEL" -> Icon(Icons.AutoMirrored.Filled.Backspace, contentDescription = "Delete", tint = colors.textPrimary)
                                "OK" -> Text("OK", color = colors.onAccent, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                else -> Text(key, color = colors.textPrimary, fontSize = 26.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                }
            }
            if (onBiometricClick != null) {
                TextButton(onClick = onBiometricClick) {
                    Icon(Icons.Filled.Fingerprint, contentDescription = "Biometric unlock", tint = colors.accent)
                    Spacer(Modifier.width(6.dp))
                    Text("Use Biometric", color = colors.accent, fontWeight = FontWeight.Medium)
                }
            }
            if (onCancel != null) {
                TextButton(onClick = onCancel) {
                    Text("Cancel", color = colors.textSecondary)
                }
            } else {
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}
