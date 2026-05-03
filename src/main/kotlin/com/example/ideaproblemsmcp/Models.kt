package com.example.ideaproblemsmcp

data class IdeProjectInfo(
    val name: String,
    val basePath: String?
)

data class IdeOpenFile(
    val projectName: String,
    val file: String
)

data class IdeProblem(
    val projectName: String,
    val file: String,
    val line: Int,
    val column: Int,
    val severity: String,
    val message: String
)

data class DebugActionResult(
    val ok: Boolean,
    val state: String,
    val message: String,
    val requestId: String? = null,
    val sessionId: String? = null,
    val configurationName: String? = null
)

data class DebugConfigurationInfo(
    val name: String,
    val type: String,
    val selected: Boolean
)

data class DebugSessionInfo(
    val id: String,
    val requestId: String?,
    val displayName: String?,
    val state: String,
    val exitCode: Int?,
    val processHandlerPresent: Boolean,
    val terminating: Boolean,
    val terminated: Boolean
)

data class DebugStatusResult(
    val ok: Boolean,
    val requestId: String? = null,
    val sessionId: String? = null,
    val projectName: String? = null,
    val configurationName: String? = null,
    val state: String,
    val message: String,
    val exitCode: Int? = null,
    val createdAt: String? = null,
    val updatedAt: String? = null
)

data class DebugOutputResult(
    val ok: Boolean,
    val requestId: String? = null,
    val sessionId: String? = null,
    val state: String,
    val message: String,
    val exitCode: Int? = null,
    val output: String = "",
    val mode: String = "errors",
    val truncated: Boolean = false
)
