package com.activityGuard.confuseapp

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.activityGuard.confuseapp.ui.theme.ConfuseAppTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        testingWorkers()

        setContent {
            ConfuseAppTheme {
                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    Greeting(
                        name = "Android",
                        modifier = Modifier.padding(innerPadding)
                    )
                }
            }
        }
    }

    private fun testingWorkers() {
        val request = OneTimeWorkRequestBuilder<TestWorker>().build()
        WorkManager.getInstance(applicationContext).enqueueUniqueWork(
            "activity_guard_test_worker",
            ExistingWorkPolicy.REPLACE,
            request
        )

        val request2 = OneTimeWorkRequestBuilder<TestWorker2>().build()
        WorkManager.getInstance(applicationContext).enqueueUniqueWork(
            "activity_guard_test_worker2",
            ExistingWorkPolicy.REPLACE,
            request2
        )

    }
}

@Composable
fun Greeting(name: String, modifier: Modifier = Modifier) {
    Text(
        text = "Hello $name!",
        modifier = modifier
    )
}

@Preview(showBackground = true)
@Composable
fun GreetingPreview() {
    ConfuseAppTheme {
        Greeting("Android")
    }
}
