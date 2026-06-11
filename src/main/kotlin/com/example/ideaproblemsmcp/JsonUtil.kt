package com.example.ideaproblemsmcp

object JsonUtil {
    fun health(): String = """{"ok":true,"service":"idea-problems-mcp"}"""

    fun projects(projects: List<IdeProjectInfo>): String {
        return """{"projects":${array(projects) { project ->
            obj(
                "name" to string(project.name),
                "basePath" to nullableString(project.basePath)
            )
        }}}"""
    }

    fun openFiles(files: List<IdeOpenFile>): String {
        return """{"openFiles":${array(files) { file ->
            obj(
                "projectName" to string(file.projectName),
                "file" to string(file.file)
            )
        }}}"""
    }

    fun problems(problems: List<IdeProblem>): String {
        return """{"problems":${array(problems) { problem ->
            obj(
                "projectName" to string(problem.projectName),
                "file" to string(problem.file),
                "line" to problem.line.toString(),
                "column" to problem.column.toString(),
                "severity" to string(problem.severity),
                "message" to string(problem.message)
            )
        }}}"""
    }

    fun debugAction(result: DebugActionResult): String {
        return obj(
            "ok" to result.ok.toString(),
            "state" to string(result.state),
            "message" to string(result.message),
            "requestId" to nullableString(result.requestId),
            "sessionId" to nullableString(result.sessionId),
            "configurationName" to nullableString(result.configurationName)
        )
    }

    fun debugConfigurations(configurations: List<DebugConfigurationInfo>): String {
        return """{"configurations":${array(configurations) { configuration ->
            obj(
                "name" to string(configuration.name),
                "type" to string(configuration.type),
                "selected" to configuration.selected.toString()
            )
        }}}"""
    }

    fun debugSessions(sessions: List<DebugSessionInfo>): String {
        return """{"sessions":${array(sessions) { session ->
            obj(
                "id" to string(session.id),
                "requestId" to nullableString(session.requestId),
                "displayName" to nullableString(session.displayName),
                "state" to string(session.state),
                "exitCode" to nullableNumber(session.exitCode),
                "processHandlerPresent" to session.processHandlerPresent.toString(),
                "terminating" to session.terminating.toString(),
                "terminated" to session.terminated.toString()
            )
        }}}"""
    }

    fun debugStatus(status: DebugStatusResult): String {
        return obj(
            "ok" to status.ok.toString(),
            "requestId" to nullableString(status.requestId),
            "sessionId" to nullableString(status.sessionId),
            "projectName" to nullableString(status.projectName),
            "configurationName" to nullableString(status.configurationName),
            "state" to string(status.state),
            "message" to string(status.message),
            "exitCode" to nullableNumber(status.exitCode),
            "createdAt" to nullableString(status.createdAt),
            "updatedAt" to nullableString(status.updatedAt)
        )
    }

    fun debugOutput(output: DebugOutputResult): String {
        return obj(
            "ok" to output.ok.toString(),
            "requestId" to nullableString(output.requestId),
            "sessionId" to nullableString(output.sessionId),
            "state" to string(output.state),
            "message" to string(output.message),
            "exitCode" to nullableNumber(output.exitCode),
            "output" to string(output.output),
            "mode" to string(output.mode),
            "truncated" to output.truncated.toString()
        )
    }

    fun debugBreakpoint(result: DebugBreakpointResult): String {
        return obj(
            "ok" to result.ok.toString(),
            "message" to string(result.message),
            "file" to nullableString(result.file),
            "line" to nullableNumber(result.line),
            "breakpointType" to nullableString(result.breakpointType)
        )
    }

    fun debugBreakpoints(result: DebugBreakpointsResult): String {
        return obj(
            "ok" to result.ok.toString(),
            "message" to string(result.message),
            "count" to result.count.toString(),
            "breakpoints" to array(result.breakpoints) { breakpoint ->
                obj(
                    "type" to string(breakpoint.type),
                    "enabled" to breakpoint.enabled.toString(),
                    "file" to nullableString(breakpoint.file),
                    "line" to nullableNumber(breakpoint.line),
                    "suspendPolicy" to nullableString(breakpoint.suspendPolicy)
                )
            }
        )
    }

    fun debugVariables(result: DebugVariablesResult): String {
        return obj(
            "ok" to result.ok.toString(),
            "state" to string(result.state),
            "message" to string(result.message),
            "sessionId" to nullableString(result.sessionId),
            "position" to nullableString(result.position),
            "variables" to array(result.variables) { variable ->
                obj(
                    "name" to string(variable.name),
                    "type" to nullableString(variable.type),
                    "value" to nullableString(variable.value),
                    "hasChildren" to variable.hasChildren.toString()
                )
            }
        )
    }

    fun error(message: String): String = obj("error" to string(message))

    fun quote(value: String): String = string(value)

    private fun <T> array(values: List<T>, render: (T) -> String): String {
        return values.joinToString(prefix = "[", postfix = "]") { render(it) }
    }

    private fun obj(vararg fields: Pair<String, String>): String {
        return fields.joinToString(prefix = "{", postfix = "}") { (name, value) ->
            """"${escape(name)}":$value"""
        }
    }

    private fun string(value: String): String = """"${escape(value)}""""

    private fun nullableString(value: String?): String {
        return value?.let { string(it) } ?: "null"
    }

    private fun nullableNumber(value: Number?): String {
        return value?.toString() ?: "null"
    }

    private fun escape(value: String): String {
        return buildString {
            value.forEach { char ->
                when (char) {
                    '\\' -> append("\\\\")
                    '"' -> append("\\\"")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    else -> append(char)
                }
            }
        }
    }
}
