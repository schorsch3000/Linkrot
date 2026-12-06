package io.github.schorsch3000.linkrot

import android.app.Application
import io.github.schorsch3000.linkrot.upload.Notifications
import io.github.schorsch3000.linkrot.upload.Staging

class LinkrotApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        Notifications.channels(this)
        Staging.sweep(this)
    }
}
