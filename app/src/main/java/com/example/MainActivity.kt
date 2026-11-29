package com.example

import android.app.Application
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.firebase.AccessControlRepository
import com.example.firebase.GoogleAuthHelper
import com.example.ui.ReactStudioScreen
import com.example.ui.components.AuthGateScreen
import com.example.ui.theme.ReactStudioTheme
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.StudioSurface
import com.example.ui.theme.StudioVoid
import com.example.viewmodel.ReactStudioViewModel
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        setContent {
            ReactStudioTheme {
                ReactStudioAppRoot()
            }
        }
    }
}

@Composable
private fun ReactStudioAppRoot() {
    val context = LocalContext.current
    val application = context.applicationContext as Application
    val scope = rememberCoroutineScope()

    val isFirebaseInitialized = remember(context) {
        FirebaseApp.getApps(context).isNotEmpty() || FirebaseApp.initializeApp(context) != null
    }

    if (!isFirebaseInitialized) {
        FirebaseConfigMissingNotice()
        return
    }

    var currentUser by remember { mutableStateOf<FirebaseUser?>(Firebase.auth.currentUser) }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { firebaseAuth ->
            currentUser = firebaseAuth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose {
            Firebase.auth.removeAuthStateListener(listener)
        }
    }

    val user = currentUser
    if (user == null) {
        AuthGateScreen(
            onSignedIn = { signedInUser ->
                currentUser = signedInUser
            }
        )
    } else {
        // Scope entire Studio screen & ViewModel strictly to user.uid so switching accounts
        // never leaks listeners or admin state between Google accounts.
        key(user.uid) {
            val accessControlRepo = remember(application) {
                AccessControlRepository(application)
            }
            val studioViewModel: ReactStudioViewModel = viewModel(
                key = user.uid,
                factory = ReactStudioViewModel.Factory(
                    application = application,
                    userId = user.uid,
                    userEmail = user.email.orEmpty(),
                    accessControlRepo = accessControlRepo
                )
            )
            ReactStudioScreen(
                viewModel = studioViewModel,
                onSignOut = {
                    scope.launch {
                        GoogleAuthHelper.signOut(context)
                    }
                }
            )
        }
    }
}

@Composable
private fun FirebaseConfigMissingNotice() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(StudioVoid)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 440.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(StudioSurface)
                .border(1.dp, SignalAmber.copy(alpha = 0.55f), RoundedCornerShape(20.dp))
                .padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.WarningAmber,
                contentDescription = null,
                tint = SignalAmber,
                modifier = Modifier.size(36.dp)
            )
            Text(
                text = "Configuração Firebase ausente neste APK",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )
            Text(
                text = "Este build foi compilado sem o arquivo app/google-services.json. No GitHub, adicione o segredo GOOGLE_SERVICES_JSON (ou GOOGLE_SERVICES_JSON_BASE64) em Settings → Secrets and variables → Actions e gere uma nova build.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
    }
}
