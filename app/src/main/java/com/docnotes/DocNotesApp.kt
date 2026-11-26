package com.docnotes

import android.app.Application
import com.docnotes.data.AppDatabase
import com.docnotes.dictation.DictationController
import com.docnotes.models.ModelManager
import com.docnotes.soap.SoapGenerator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class DocNotesApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.engines.warmUp()
    }
}

/** Manual DI: one instance of each long-lived component, scoped to the process. */
class AppContainer(app: Application) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val db by lazy { AppDatabase.open(app) }
    val settings = Settings(app)
    val models = ModelManager(app, scope)
    val engines = Engines(models, scope, com.docnotes.soap.WritingService.KeepAlive(app))
    val dictation = DictationController(app, models, engines, scope)
    val generator by lazy { SoapGenerator(db.notes(), models, engines, scope) }
}
