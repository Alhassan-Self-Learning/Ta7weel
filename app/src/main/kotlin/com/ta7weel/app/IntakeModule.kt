package com.ta7weel.app

import android.content.Context
import com.ta7weel.source.api.LinkClassifier
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object IntakeModule {
    /** Reads a file, so ask for it on a background thread. */
    @Provides
    @Singleton
    fun linkClassifier(@ApplicationContext context: Context): LinkClassifier = LinkClassifier.load(context)
}
