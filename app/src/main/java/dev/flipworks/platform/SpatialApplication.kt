package dev.flipworks.platform

import android.app.Application
import com.pico.spatial.ui.foundation.dsl.launch
import dev.flipworks.mainApp

class SpatialApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        launch(::mainApp)
    }
}
