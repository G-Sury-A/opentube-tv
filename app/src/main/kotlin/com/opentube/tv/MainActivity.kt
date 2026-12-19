package com.opentube.tv

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.tv.material3.Surface
import com.opentube.tv.data.extractor.AdStreamFilter
import com.opentube.tv.ui.navigation.OpenTubeNavGraph
import com.opentube.tv.ui.theme.OpenTubeTVTheme

class MainActivity : ComponentActivity() {

    private var pendingVideoId by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleIncomingIntent(intent)
        setContent {
            OpenTubeTVTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    OpenTubeNavGraph(
                        deepLinkVideoId = pendingVideoId,
                        onDeepLinkConsumed = { pendingVideoId = null }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent?.action != Intent.ACTION_VIEW) return
        val dataString = intent.dataString ?: return
        val videoId = if (dataString.startsWith("vnd.youtube:", ignoreCase = true)) {
            dataString.substringAfter(":").substringBefore("?").substringBefore("&").trim()
        } else {
            AdStreamFilter.extractVideoId(dataString)
        }
        if (videoId.length == 11) {
            pendingVideoId = videoId
        }
    }
}
