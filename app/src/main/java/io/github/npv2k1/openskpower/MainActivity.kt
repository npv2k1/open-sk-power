package io.github.npv2k1.openskpower

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import io.github.npv2k1.openskpower.ui.MainViewModel
import io.github.npv2k1.openskpower.ui.OpenSkPowerRoot
import io.github.npv2k1.openskpower.ui.theme.OpenSkPowerTheme

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    private val notificationPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ -> }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val settings by viewModel.settings.collectAsState()
            OpenSkPowerTheme(themeMode = settings.themeMode) {
                OpenSkPowerRoot(
                    viewModel = viewModel,
                    onRequestNotificationPermissionIfNeeded = ::requestNotificationPermissionIfNeeded,
                    onShareIntent = { intent ->
                        startActivity(Intent.createChooser(intent, "Chia sẻ tệp CSV"))
                    }
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        (application as OpenSkPowerApp).repository.acquirePolling()
    }

    override fun onStop() {
        (application as OpenSkPowerApp).repository.releasePolling()
        super.onStop()
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}
