package org.rothweiler.homeboard

import android.app.Application
import org.rothweiler.homeboard.data.Repo
import org.rothweiler.homeboard.meds.MedSyncWorker
import org.rothweiler.homeboard.meds.Notifier

class HomeBoardApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Repo.init(this)
        Notifier.createChannels(this)
        MedSyncWorker.schedule(this)
    }
}
