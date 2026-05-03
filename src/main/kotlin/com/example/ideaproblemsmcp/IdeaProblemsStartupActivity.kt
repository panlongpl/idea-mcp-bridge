package com.example.ideaproblemsmcp

import com.intellij.openapi.project.Project
import com.intellij.openapi.startup.StartupActivity

class IdeaProblemsStartupActivity : StartupActivity.DumbAware {
    override fun runActivity(project: Project) {
        ProjectRegistry.register(project)
        IdeaProblemsHttpServer.start()
    }
}
