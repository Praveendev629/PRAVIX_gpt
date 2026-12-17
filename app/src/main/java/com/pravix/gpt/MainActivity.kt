package com.pravix.gpt

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.pravix.gpt.ui.ChatScreen
import com.pravix.gpt.ui.ModelsScreen
import com.pravix.gpt.ui.SettingsScreen
import com.pravix.gpt.ui.theme.GlassBackground
import com.pravix.gpt.ui.theme.PravixTheme

class MainActivity : ComponentActivity() {

    private val viewModel: ChatViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            val appSettings by viewModel.settings.collectAsState()
            PravixTheme(settings = appSettings) {
                val navController = rememberNavController()
                val snackbarHostState = remember { SnackbarHostState() }

                val notice by viewModel.notice.collectAsState()
                LaunchedEffect(notice) {
                    notice?.let {
                        snackbarHostState.showSnackbar(it)
                        viewModel.clearNotice()
                    }
                }

                // Keep the screen on while the model is generating.
                val isGenerating by viewModel.isGenerating.collectAsState()
                LaunchedEffect(isGenerating) {
                    if (isGenerating) {
                        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    } else {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    }
                }

                CompositionLocalProvider(
                    LocalContentColor provides MaterialTheme.colorScheme.onBackground
                ) {
                Box(Modifier.fillMaxSize()) {
                GlassBackground()
                NavHost(
                    navController = navController,
                    startDestination = "chat",
                    modifier = Modifier.fillMaxSize()
                ) {
                    composable("chat") {
                        ChatScreen(
                            vm = viewModel,
                            snackbarHostState = snackbarHostState,
                            onOpenModels = { navController.navigate("models") },
                            onOpenSettings = { navController.navigate("settings") }
                        )
                    }
                    composable("models") {
                        ModelsScreen(
                            vm = viewModel,
                            snackbarHostState = snackbarHostState,
                            onBack = { navController.popBackStack() }
                        )
                    }
                    composable("settings") {
                        SettingsScreen(
                            vm = viewModel,
                            snackbarHostState = snackbarHostState,
                            onBack = { navController.popBackStack() }
                        )
                    }
                }
                }
                }
            }
        }
    }
}
