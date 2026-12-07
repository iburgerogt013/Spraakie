package nl.spraakie

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import nl.spraakie.ui.SpraakieRoot
import nl.spraakie.ui.theme.SpraakieTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as SpraakieApp).container
        setContent {
            SpraakieTheme {
                SpraakieRoot(container)
            }
        }
    }
}
