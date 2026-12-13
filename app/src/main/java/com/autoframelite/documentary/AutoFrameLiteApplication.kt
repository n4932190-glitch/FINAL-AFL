package com.autoframelite.documentary

import android.app.Application
import com.autoframelite.documentary.data.repository.ProjectRepository
import com.autoframelite.documentary.export.ExportManager

class AutoFrameLiteApplication : Application() {

    lateinit var projectRepository: ProjectRepository
        private set

    lateinit var exportManager: ExportManager
        private set

    override fun onCreate() {
        super.onCreate()
        projectRepository = ProjectRepository(applicationContext)
        exportManager = ExportManager(applicationContext)
    }
}
