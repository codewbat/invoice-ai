package com.invoiceai.android

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.invoiceai.App
import com.invoiceai.data.settings.SettingsStore
import com.invoiceai.di.AppContainer
import io.github.vinceglb.filekit.FileKit
import io.github.vinceglb.filekit.dialogs.init

/** Process-wide container (survives activity recreation). */
object AndroidContainer {
    @Volatile private var instance: AppContainer? = null

    fun get(context: Context): AppContainer =
        instance ?: synchronized(this) {
            instance ?: AppContainer(SettingsStore(context.applicationContext)).also { instance = it }
        }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        FileKit.init(this)
        val container = AndroidContainer.get(applicationContext)
        setContent { App(container) }
    }
}
