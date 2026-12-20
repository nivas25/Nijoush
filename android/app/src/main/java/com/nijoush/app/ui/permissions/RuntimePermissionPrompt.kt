package com.nijoush.app.ui.permissions

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.nijoush.app.ui.theme.PlusJakartaSansFamily

/**
 * Asks for Camera or Microphone with a short rationale, then offers App Settings
 * after a permanent denial.
 */
@Composable
fun rememberGuardedPermissionRequest(
    permission: String,
    featureLabel: String,
    onGranted: () -> Unit,
): () -> Unit {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val prefs = remember {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }
    var showRationale by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            onGranted()
        } else if (activity != null &&
            !ActivityCompat.shouldShowRequestPermissionRationale(activity, permission) &&
            prefs.getBoolean(permission, false)
        ) {
            showSettings = true
        }
    }

    if (showRationale) {
        AlertDialog(
            onDismissRequest = { showRationale = false },
            title = { Text(text = featureLabel, fontFamily = PlusJakartaSansFamily, color = Color(0xFF141414)) },
            text = {
                Text(
                    text = "$featureLabel stays on this phone. Nijoush uses it only while you capture a medicine strip or a voice note. You can continue without it.",
                    fontFamily = PlusJakartaSansFamily,
                    color = Color(0xFF242426),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showRationale = false
                        prefs.edit().putBoolean(permission, true).apply()
                        launcher.launch(permission)
                    },
                ) {
                    Text("Continue", color = Color(0xFF9C7656))
                }
            },
            dismissButton = {
                TextButton(onClick = { showRationale = false }) {
                    Text("Not now", color = Color(0xFF5F636B))
                }
            },
            containerColor = Color.White,
        )
    }

    if (showSettings) {
        AlertDialog(
            onDismissRequest = { showSettings = false },
            title = { Text(text = "$featureLabel is off", fontFamily = PlusJakartaSansFamily, color = Color(0xFF141414)) },
            text = {
                Text(
                    text = "Android will not ask again. Open Nijoush in App Settings and allow $featureLabel, or keep using the screens that do not need it.",
                    fontFamily = PlusJakartaSansFamily,
                    color = Color(0xFF242426),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showSettings = false
                        val intent = Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.fromParts("package", context.packageName, null),
                        )
                        context.startActivity(intent)
                    },
                ) {
                    Text("Open App Settings", color = Color(0xFF9C7656))
                }
            },
            dismissButton = {
                TextButton(onClick = { showSettings = false }) {
                    Text("Close", color = Color(0xFF5F636B))
                }
            },
            containerColor = Color.White,
        )
    }

    return {
        val granted = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
        when {
            granted -> onGranted()
            activity != null && ActivityCompat.shouldShowRequestPermissionRationale(activity, permission) -> {
                showRationale = true
            }
            prefs.getBoolean(permission, false) &&
                activity != null &&
                !ActivityCompat.shouldShowRequestPermissionRationale(activity, permission) -> {
                showSettings = true
            }
            else -> showRationale = true
        }
    }
}

private fun Context.findActivity(): Activity? {
    var current: Context = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}

private const val PREFS = "nijoush_permissions"
