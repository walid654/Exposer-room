package com.example

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.engine.ExportEngine
import com.example.ui.editor.EditorScreen
import com.example.ui.editor.EditorViewModel
import com.example.ui.i18n.ProvideAppLocale
import com.example.ui.library.LibraryScreen
import com.example.ui.library.LibraryViewModel
import com.example.ui.splash.SplashScreen
import com.example.ui.theme.ExposureTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        )

        val appContainer = (application as ExposureApp).container

        setContent {
            val languageCode by appContainer.preferencesRepository.languageFlow
                .collectAsStateWithLifecycle(initialValue = "en")
            val isDarkTheme by appContainer.preferencesRepository.isDarkThemeFlow
                .collectAsStateWithLifecycle(initialValue = false)

            LaunchedEffect(isDarkTheme) {
                val style = if (isDarkTheme) {
                    SystemBarStyle.dark(Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                }
                enableEdgeToEdge(
                    statusBarStyle = style,
                    navigationBarStyle = style
                )
            }

            ProvideAppLocale(languageCode = languageCode) {
                ExposureTheme(darkTheme = isDarkTheme, languageCode = languageCode) {
                    val navController = rememberNavController()
                    NavHost(
                        navController = navController,
                        startDestination = "splash"
                    ) {
                        composable("splash") {
                            SplashScreen(
                                onFinished = {
                                    navController.navigate("library") {
                                        popUpTo("splash") { inclusive = true }
                                    }
                                }
                            )
                        }

                        composable("library") {
                            val libraryVm: LibraryViewModel = viewModel(
                                factory = LibraryViewModel.Factory(
                                    photoRepository = appContainer.photoRepository,
                                    preferencesRepository = appContainer.preferencesRepository
                                )
                            )
                            LibraryScreen(
                                viewModel = libraryVm,
                                onOpenPhoto = { photoId ->
                                    navController.navigate("editor/$photoId")
                                }
                            )
                        }

                        composable(
                            route = "editor/{photoId}",
                            arguments = listOf(navArgument("photoId") { type = NavType.StringType })
                        ) { backStackEntry ->
                            val photoId = backStackEntry.arguments?.getString("photoId") ?: return@composable
                            val editorVm: EditorViewModel = viewModel(
                                key = "editor_$photoId",
                                factory = EditorViewModel.Factory(
                                    photoId = photoId,
                                    photoRepository = appContainer.photoRepository,
                                    preferencesRepository = appContainer.preferencesRepository,
                                    exportEngine = ExportEngine(applicationContext),
                                    segmentationEngine = appContainer.subjectSegmentationEngine
                                )
                            )
                            EditorScreen(
                                viewModel = editorVm,
                                onBack = { navController.popBackStack() }
                            )
                        }
                    }
                }
            }
        }
    }
}
