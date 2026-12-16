package com.appshare

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.appshare.service.ShareService
import com.appshare.ui.AppRoot
import com.appshare.ui.AppShareTheme

class MainActivity : ComponentActivity() {
    private val notifPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        startShareService()
        setContent {
            AppShareTheme {
                AppRoot()
            }
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    override fun onResume() {
        super.onResume()
        App.foreground = true
        (application as App).bumpResume()
    }

    override fun onPause() {
        super.onPause()
        App.foreground = false
    }

    private fun startShareService() {
        try {
            ContextCompat.startForegroundService(this, Intent(this, ShareService::class.java))
        } catch (_: Exception) {
        }
    }
}
