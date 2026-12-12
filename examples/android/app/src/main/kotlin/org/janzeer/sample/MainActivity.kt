package org.janzeer.sample

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import org.janzeer.sample.ui.JanzeerApp
import org.janzeer.sample.ui.JanzeerViewModel
import org.janzeer.sample.ui.theme.JanzeerTheme

class MainActivity : ComponentActivity() {

    private val viewModel: JanzeerViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            JanzeerTheme {
                JanzeerApp(viewModel = viewModel)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        viewModel.onAppForegrounded()
    }
}
