
@file:OptIn(ExperimentalProjectedApi::class, ExperimentalComposeUiApi::class)

package com.axonys.ai.xr


import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.ActivityResultLauncher
import androidx.xr.projected.experimental.ExperimentalProjectedApi
import androidx.activity.result.contract.ActivityResultContracts
import androidx.xr.projected.permissions.ProjectedPermissionsResultContract
import androidx.xr.projected.permissions.ProjectedPermissionsRequestParams
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.ComposeUiFlags
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.xr.glimmer.Button
import androidx.xr.glimmer.ActionCard
import androidx.xr.glimmer.GlimmerTheme
import androidx.xr.glimmer.Text
import androidx.xr.glimmer.googlefonts.createGoogleSansFlexTypography
import androidx.compose.runtime.remember
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
class GlassesMainActivity : ComponentActivity() {
    private lateinit var audioInterface: AudioInterface
    private lateinit var voiceInterface: VoiceInterface
    private lateinit var aiClient: AxonysAiClient

    @Suppress("DEPRECATION")
    private val requestPermissionLauncher: ActivityResultLauncher<List<ProjectedPermissionsRequestParams>> =
        registerForActivityResult(ProjectedPermissionsResultContract()) { results ->
            if (results[Manifest.permission.RECORD_AUDIO] == true) {
                Log.d("AxonysDebug", "Permission accordée par le système !")
                voiceInterface.startListening()
            } else {
                Log.e("AxonysDebug", "Permission refusée ou erreur système.")
            }
        }


    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ComposeUiFlags.isInitialFocusOnFocusableAvailable = true
        val apiKey = BuildConfig.GEMINI_API_KEY
        if (apiKey.isBlank()) {
            Log.w("AxonysDebug", "GEMINI_API_KEY absente. Le module XR démarrera en mode dégradé.")
        }
        aiClient = AxonysAiClient(apiKey)
        val viewModel = AxonysViewModel(aiClient)
        // 2. On prépare la bouche
        audioInterface = AudioInterface(this, getString(R.string.hello_ai_glasses))
        lifecycle.addObserver(audioInterface)
        // 3. On prépare les oreilles
        voiceInterface = VoiceInterface(this) { text ->
            viewModel.stopListening()
            viewModel.processMessage(text) { response ->
                audioInterface.speak(response)
            }
        }
        setContent {
            GlimmerTheme(
                typography = createGoogleSansFlexTypography()
            ) {
                HomeScreen(onClose = {
                    audioInterface.speak("Goodbye!")
                    finish()
                },
                    onTalk = {
                        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                            Log.d("AxonysDebug", "Lancement de la reconnaissance vocale réelle...")
                            voiceInterface.startListening()
                        }
                        else {
                            @Suppress("DEPRECATION")
                            val params = ProjectedPermissionsRequestParams(
                                permissions = listOf(Manifest.permission.RECORD_AUDIO),
                                rationale = "Axonys a besoin du micro pour t'écouter et te répondre."
                            )
                            requestPermissionLauncher.launch(listOf(params))
                            Log.d("AxonysDebug", "Demande de permission")
                            viewModel.stopListening()
                        }
                    },
                    viewModel = viewModel)
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        voiceInterface.destroy()
    }

}

@Composable
fun HomeScreen(modifier: Modifier = Modifier, onClose: () -> Unit, onTalk: () -> Unit, viewModel: AxonysViewModel = viewModel()) {
    val uiText by viewModel.uiText.collectAsState()
    val isListening by viewModel.isListening.collectAsState()
    val isProcessing by viewModel.isProcessing.collectAsState()

    Box(
        modifier = modifier
            .background(GlimmerTheme.colors.background)
            .fillMaxSize(),
        contentAlignment = Alignment.BottomCenter
    ) {
        ActionCard(
            title = {
                Text(stringResource(id = R.string.app_name))
            },
            action = {
                Button(onClick = {
                    onClose()
                }) {
                    Text(stringResource(id = R.string.close))
                }
            }){
            Column(
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(uiText)
                Spacer(modifier = Modifier.height(16.dp))
                Button(
                    onClick = {
                        viewModel.startListening()
                        onTalk()
                    },
                    enabled = !isProcessing && !isListening
                ) {
                    Text(if (isListening) "J'écoute..." else if (isProcessing) "Réflexion..." else stringResource(id = R.string.talk))
                }
            }
        }
    }
}
@Preview(device = "id:ai_glasses_device", backgroundColor = 0x00FF00)
@Composable
fun DefaultPreview() {
    GlimmerTheme {
        HomeScreen(onClose = {}, onTalk = {})
    }
}