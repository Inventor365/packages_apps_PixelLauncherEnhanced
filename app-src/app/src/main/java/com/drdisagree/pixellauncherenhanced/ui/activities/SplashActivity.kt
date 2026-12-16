package com.drdisagree.pixellauncherenhanced.ui.activities

import android.annotation.SuppressLint
import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.core.splashscreen.SplashScreen
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.google.android.material.color.DynamicColors

@SuppressLint("CustomSplashScreen")
class SplashActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen: SplashScreen = installSplashScreen()
        super.onCreate(savedInstanceState)
        splashScreen.setKeepOnScreenCondition { false }
        DynamicColors.applyToActivitiesIfAvailable(application)

        startActivity(
            Intent(this@SplashActivity, MainActivity::class.java).apply {
                putExtra(MainActivity.EXTRA_IS_ROOTED, true)
            }
        )
        finish()
    }
}

