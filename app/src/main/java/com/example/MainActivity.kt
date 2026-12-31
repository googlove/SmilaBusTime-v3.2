package com.example

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.example.data.repository.BusRepository
import com.example.ui.screens.MainScreen
import com.example.ui.theme.SmilaBusTheme

class MainActivity : ComponentActivity() {

    private var initialVersion=0L

    override fun onResume(){
        super.onResume()
        if(initialVersion>0L && com.example.data.repository.Updates.read(this).optLong("version")>initialVersion)recreate()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val repository = BusRepository(applicationContext)
        initialVersion=repository.bundle.optLong("version")

        com.example.data.repository.Updates.schedule(applicationContext)
        setContent {
            val systemDark = isSystemInDarkTheme()
            val initialDark = when(repository.prefs.getInt("theme",0)){
                1->false
                2,3->true
                else->systemDark
            }
            var isDarkTheme by remember(initialDark) { mutableStateOf(initialDark) }

            SmilaBusTheme(darkTheme = isDarkTheme) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = Color.Transparent,
                    contentColor = MaterialTheme.colorScheme.onBackground
                ) {
                    MainScreen(
                        repository = repository,
                        isDarkTheme = isDarkTheme,
                        onToggleTheme = {
                            val newTheme = !isDarkTheme
                            isDarkTheme = newTheme
                            repository.prefs.edit().putInt("theme",if(newTheme)2 else 1).apply()
                        }
                    )
                }
            }
        }
    }
}
