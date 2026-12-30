package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.data.cloud.DesktopCloudSyncRepository
import com.example.data.cloud.authStateFlow
import com.example.data.cloud.signOutFromGoogle
import com.example.ui.CloudSyncViewModel
import com.example.ui.NmeApp
import com.example.ui.ShopViewModel
import com.example.ui.screens.AuthScreen
import com.example.ui.theme.NmeShopTheme
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore

class MainActivity : ComponentActivity() {
    private val shopViewModel: ShopViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val settings by shopViewModel.settings.collectAsStateWithLifecycle()
            val currentUser by remember { Firebase.auth.authStateFlow() }
                .collectAsStateWithLifecycle(initialValue = Firebase.auth.currentUser)

            NmeShopTheme(darkTheme = settings.darkThemeEnabled) {
                val user = currentUser
                if (user == null) {
                    AuthScreen(onAuthSuccess = { /* authStateFlow updates automatically */ })
                } else {
                    val context = LocalContext.current
                    val scope = rememberCoroutineScope()
                    val credentialManager = remember(context) { CredentialManager.create(context) }

                    key(user.uid) {
                        val cloudSyncViewModel: CloudSyncViewModel = viewModel(
                            key = user.uid,
                            factory = viewModelFactory {
                                initializer {
                                    val app = checkNotNull(this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY])
                                    val databaseId = app.getString(R.string.firestore_database_id)
                                    val firestore = FirebaseFirestore.getInstance(databaseId)
                                    CloudSyncViewModel(
                                        syncRepository = DesktopCloudSyncRepository(firestore),
                                        currentUserId = user.uid,
                                        currentUserEmail = user.email.orEmpty(),
                                        databaseId = databaseId
                                    )
                                }
                            }
                        )

                        NmeApp(
                            viewModel = shopViewModel,
                            cloudSyncViewModel = cloudSyncViewModel,
                            onSignOut = {
                                signOutFromGoogle(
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
