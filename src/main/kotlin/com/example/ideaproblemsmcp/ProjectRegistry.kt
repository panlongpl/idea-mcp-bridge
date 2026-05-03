package com.example.ideaproblemsmcp

import com.intellij.openapi.project.Project

object ProjectRegistry {
    private val projects = linkedMapOf<String, Project>()

    @Synchronized
    fun register(project: Project) {
        projects[projectKey(project)] = project
    }

    @Synchronized
    fun all(): List<Project> {
        return projects.values.filter { !it.isDisposed }
    }

    @Synchronized
    fun first(projectPath: String? = null): Project? {
        val liveProjects = all()
        if (projectPath.isNullOrBlank()) return liveProjects.firstOrNull()
        return liveProjects.firstOrNull { it.basePath == projectPath || it.name == projectPath }
    }

    private fun projectKey(project: Project): String {
        return project.basePath ?: project.name
    }
}
