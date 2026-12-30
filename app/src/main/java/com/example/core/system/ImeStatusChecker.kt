package com.example.core.system

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.core.content.ContextCompat
import com.example.ime.WhisperInputMethodService

data class ImeSetupStatus(
    val hasMicPermission: Boolean = false,
    val isImeEnabled: Boolean = false,
    val isImeSelected: Boolean = false
) {
    val isFullyReady: Boolean
        get() = hasMicPermission && isImeEnabled && isImeSelected

    val completedSteps: Int
        get() = listOf(hasMicPermission, isImeEnabled, isImeSelected).count { it }
}

object ImeStatusChecker {

    fun check(context: Context): ImeSetupStatus {
        val micGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        val expectedComponent = ComponentName(context, WhisperInputMethodService::class.java)
        val expectedId = expectedComponent.flattenToShortString()
        val expectedFullId = expectedComponent.flattenToString()

        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        val enabledList = runCatching { imm?.enabledInputMethodList.orEmpty() }.getOrDefault(emptyList())
        val isEnabled = enabledList.any { info ->
            info.packageName == context.packageName &&
                (info.id == expectedId || info.id == expectedFullId || info.serviceName == WhisperInputMethodService::class.java.name)
        }

        val currentDefault = runCatching {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
        }.getOrNull().orEmpty()

        val isSelected = currentDefault == expectedId ||
            currentDefault == expectedFullId ||
            currentDefault.startsWith("${context.packageName}/")

        return ImeSetupStatus(
            hasMicPermission = micGranted,
            isImeEnabled = isEnabled,
            isImeSelected = isSelected
        )
    }

    fun openInputMethodSettings(context: Context) {
        val intent = Intent(Settings.ACTION_INPUT_METHOD_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }

    fun showInputMethodPicker(context: Context) {
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.showInputMethodPicker()
    }

    fun openVoiceInputSettings(context: Context) {
        val intent = Intent("com.android.settings.VOICE_INPUT_SETTINGS").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val fallback = Intent(Settings.ACTION_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
            .onFailure { runCatching { context.startActivity(fallback) } }
    }
}
