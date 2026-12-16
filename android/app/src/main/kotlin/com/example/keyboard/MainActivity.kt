package com.example.keyboard

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels

/** Native launcher and settings host. No Flutter engine or platform bridge. */
open class MainActivity : ComponentActivity() {
    protected open val startPage: String = "home"
    private val settingsModel: SettingsViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { SettingsApp(settingsModel, startPage) }
    }
}
