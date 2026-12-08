package com.devicedeck.app.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.devicedeck.app.appContainer
import com.devicedeck.app.ui.theme.DeviceDeckTheme

class MainActivity : ComponentActivity() {
    private val viewModel: DevicesViewModel by viewModels {
        DevicesViewModel.Factory(appContainer.deviceRepository)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            DeviceDeckTheme {
                DevicesScreen(viewModel = viewModel)
            }
        }
    }
}
