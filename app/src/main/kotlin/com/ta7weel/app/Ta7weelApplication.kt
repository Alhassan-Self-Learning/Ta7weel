package com.ta7weel.app

import android.app.Activity
import android.app.Application
import android.os.Bundle
import com.ta7weel.core.files.CrashReports
import com.ta7weel.core.jobs.JobSystem
import com.ta7weel.core.jobs.JobSystemOwner
import com.ta7weel.engine.api.ConversionPlanner
import dagger.Lazy
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Open only so that tests can get Android ready before it starts. */
@HiltAndroidApp
open class Ta7weelApplication :
    Application(),
    JobSystemOwner {
    @Inject
    lateinit var jobs: Lazy<JobSystem>

    override val jobSystem: JobSystem get() = jobs.get()

    @Inject
    lateinit var planner: Lazy<ConversionPlanner>
    private val background = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        // FFmpeg and LibreOffice have processes of their own. When one of those crashes, a job says so, and the app
        // goes on.
        val isMain = getProcessName() == packageName
        // First of all, because the start can go wrong too.
        if (isMain) CrashReports(this).install()
        super.onCreate()
        // The others only do what this one tells them. They must not run any jobs.
        if (!isMain) return
        // Whatever started the process, jobs that were cut off go back into the queue.
        jobSystem.start()
        // After an installation or an update this takes a moment, and nobody should wait for it in the share sheet.
        background.launch { planner.get().capabilities() }
        registerActivityLifecycleCallbacks(FrontWatcher({ jobSystem.onAppVisible() }, { jobSystem.onAppHidden() }))
    }
}

/** Tells when the app comes to the front and when it is left, and not when it moves between its own screens. */
private class FrontWatcher(private val onVisible: () -> Unit, private val onHidden: () -> Unit) :
    Application.ActivityLifecycleCallbacks {
    private var visible = 0

    override fun onActivityStarted(activity: Activity) {
        if (visible++ == 0) onVisible()
    }

    override fun onActivityStopped(activity: Activity) {
        if (--visible == 0) onHidden()
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit

    override fun onActivityResumed(activity: Activity) = Unit

    override fun onActivityPaused(activity: Activity) = Unit

    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

    override fun onActivityDestroyed(activity: Activity) = Unit
}
