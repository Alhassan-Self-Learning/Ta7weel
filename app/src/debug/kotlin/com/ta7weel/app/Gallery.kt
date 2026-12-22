package com.ta7weel.app

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.ta7weel.core.designsystem.gallery.GalleryScreen
import com.ta7weel.core.settings.LanguageSettings

internal fun galleryOpener(context: Context): (() -> Unit)? =
    { context.startActivity(Intent(context, GalleryActivity::class.java)) }

class GalleryActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) = super.attachBaseContext(LanguageSettings.wrap(newBase))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { GalleryScreen(onBack = ::finish) }
    }
}
