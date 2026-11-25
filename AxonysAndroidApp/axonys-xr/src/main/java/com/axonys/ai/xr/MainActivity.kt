@file:OptIn(ExperimentalProjectedApi::class)

package com.axonys.ai.xr

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.xr.projected.ProjectedContext
import androidx.xr.projected.experimental.ExperimentalProjectedApi
import com.axonys.ai.xr.ui.theme.AxonysXRTheme
import kotlinx.coroutines.flow.flowOf

class MainActivity : ComponentActivity() {

    private val requestPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { isGranted ->
        if (isGranted) {
            Log.d("AxonysDebug", "Permission micro accordée depuis MainActivity")
        } else {
            Log.w("AxonysDebug", "Permission micro refusée depuis MainActivity — le talk ne fonctionnera pas")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
        enableEdgeToEdge()
        setContent {
            AxonysXRTheme {
                ConnectionScreen()
            }
        }
    }
}

@Composable
fun ConnectionScreen() {
    val context = LocalContext.current
    Scaffold { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = stringResource(id = R.string.hello_ai_glasses),
                style = MaterialTheme.typography.titleLarge,
            )
            Spacer(modifier = Modifier.height(32.dp))
                val scope = rememberCoroutineScope()
                val glassesConnectedFlow = remember(context, scope) {
                    if (Build.VERSION.SDK_INT >= 36) {
                        ProjectedContext.isProjectedDeviceConnected(context, scope.coroutineContext)
                    } else {
                        val initialConnectedState = false
                        flowOf(initialConnectedState)
                    }
                }
                val isGlassesConnected by glassesConnectedFlow.collectAsStateWithLifecycle(initialValue = false)
                Button(
                    onClick = {
                        val intent = Intent(context, GlassesMainActivity::class.java)
                        if (Build.VERSION.SDK_INT >= 35) {
                            val options = ProjectedContext.createProjectedActivityOptions(context)
                            context.startActivity(intent, options.toBundle())
                        } else {
                            context.startActivity(intent)
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isGlassesConnected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    ),
                    enabled = isGlassesConnected,
                ) {
                    Text(
                        text = stringResource(id = R.string.launch),
                        style = MaterialTheme.typography.headlineMedium,
                    )
                }
                Spacer(modifier = Modifier.height(32.dp))
                Text(
                    text = stringResource(id = R.string.status_prefix) + if (isGlassesConnected) stringResource(
                        id = R.string.status_connected,
                    ) else stringResource(id = R.string.status_disconnected),
                    style = MaterialTheme.typography.titleMedium,
                )

        }
    }
}

@Preview(showBackground = true)
@Composable
fun ConnectionScreenPreview() {
    ConnectionScreen()
}