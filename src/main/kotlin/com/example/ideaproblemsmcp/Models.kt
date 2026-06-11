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

data class DebugBreakpointResult(
    val ok: Boolean,
    val message: String,
    val file: String? = null,
    val line: Int? = null,
    val breakpointType: String? = null
)

data class DebugBreakpointInfo(
    val type: String,
    val enabled: Boolean,
    val file: String?,
    val line: Int?,
    val suspendPolicy: String?
)

data class DebugBreakpointsResult(
    val ok: Boolean,
    val message: String,
    val count: Int,
    val breakpoints: List<DebugBreakpointInfo> = emptyList()
)

data class DebugVariableInfo(
    val name: String,
    val type: String?,
    val value: String?,
    val hasChildren: Boolean
)

data class DebugVariablesResult(
    val ok: Boolean,
    val state: String,
    val message: String,
    val sessionId: String? = null,
    val position: String? = null,
    val variables: List<DebugVariableInfo> = emptyList()
)
