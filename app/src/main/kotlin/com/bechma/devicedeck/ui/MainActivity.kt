package com.bechma.devicedeck.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.bechma.devicedeck.appContainer
import com.bechma.devicedeck.ui.theme.DeviceDeckTheme

class MainActivity : ComponentActivity() {
    private val viewModel: DevicesViewModel by viewModels {
        DevicesViewModel.factory(appContainer.deviceRepository)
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
