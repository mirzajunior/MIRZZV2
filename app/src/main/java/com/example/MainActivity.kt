package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.auth.attemptAutoSignIn
import com.example.auth.authStateFlow
import com.example.auth.signOutUser
import com.example.data.preferences.LocalSessionProfile
import com.example.data.preferences.ThemePreferences
import com.example.firebase.configureAppCheck
import com.example.ui.KaryaApp
import com.example.ui.components.AuthScreen
import com.example.ui.components.SmoothSplashScreen
import com.example.ui.theme.KaryaAiTheme
import com.example.ui.theme.ThemePreference
import com.example.ui.viewmodel.KaryaViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class RootStage {
    SPLASH,
    AUTH,
    APP
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Configure Firebase App Check with launch intent before UI or ViewModel creation.
        configureAppCheck(this, intent)

        enableEdgeToEdge()
        setContent {
            val themePrefs = remember { ThemePreferences(applicationContext) }
            val themePreference by themePrefs.themePreference.collectAsStateWithLifecycle(
                initialValue = ThemePreference.SYSTEM
            )
            val localSession by themePrefs.localSession.collectAsStateWithLifecycle(
                initialValue = LocalSessionProfile()
            )
            val auth = remember { Firebase.auth }
            val currentUser by auth.authStateFlow().collectAsStateWithLifecycle(
                initialValue = auth.currentUser
            )
            val credentialManager = remember { CredentialManager.create(this) }
            val scope = rememberCoroutineScope()
            var splashComplete by remember { mutableStateOf(false) }

            LaunchedEffect(Unit) {
                attemptAutoSignIn(
                    context = this@MainActivity,
                    credentialManager = credentialManager,
                    onAuthSuccess = {},
                    onUnauthenticated = {},
                    scope = scope
                )
                delay(1050L)
                splashComplete = true
            }

            KaryaAiTheme(themePreference = themePreference) {
                val user = currentUser
                val hasActiveSession = user != null || localSession.active
                val stage = when {
                    !splashComplete -> RootStage.SPLASH
                    !hasActiveSession -> RootStage.AUTH
                    else -> RootStage.APP
                }

                Crossfade(
                    targetState = stage,
                    animationSpec = tween(durationMillis = 480, easing = FastOutSlowInEasing),
                    label = "root_stage_crossfade"
                ) { targetStage ->
                    when (targetStage) {
                        RootStage.SPLASH -> SmoothSplashScreen()
                        RootStage.AUTH -> AuthScreen(
                            onAuthSuccess = {},
                            onContinueLocalSession = { name, email ->
                                scope.launch {
                                    themePrefs.setLocalSession(name, email)
                                }
                            }
                        )
                        RootStage.APP -> {
                            val sessionKey = user?.uid ?: "local_${localSession.email}"
                            val displayName = user?.displayName?.takeIf { it.isNotBlank() }
                                ?: localSession.displayName.takeIf { it.isNotBlank() }
                                ?: "Pengguna MirzzAiCode"
                            val displayEmail = user?.email?.takeIf { it.isNotBlank() }
                                ?: localSession.email.takeIf { it.isNotBlank() }
                                ?: "Mode Lokal • Gratis"

                            key(sessionKey) {
                                val viewModel: KaryaViewModel = viewModel(key = sessionKey)
                                KaryaApp(
                                    viewModel = viewModel,
                                    userDisplayName = displayName,
                                    userEmail = displayEmail,
                                    onSignOut = {
                                        viewModel.stopGeneration()
                                        scope.launch {
                                            themePrefs.clearLocalSession()
                                        }
                                        signOutUser(
                                            credentialManager = credentialManager,
                                            scope = scope
                                        )
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
