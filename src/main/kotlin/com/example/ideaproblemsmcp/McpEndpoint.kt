package com.example.ideaproblemsmcp

import com.sun.net.httpserver.HttpExchange
import java.nio.charset.StandardCharsets

object McpEndpoint {
    fun handle(exchange: HttpExchange) {
        var request = ""
        var id = "null"
        try {
            if (exchange.requestMethod.equals("OPTIONS", ignoreCase = true)) {
                exchange.respondJson(204, "")
                return
            }
            if (!exchange.requestMethod.equals("POST", ignoreCase = true)) {
                exchange.respondJson(405, JsonUtil.error("MCP endpoint only supports POST"))
                return
            }

            request = exchange.requestBody.use { input ->
                input.readBytes().toString(StandardCharsets.UTF_8)
            }
            id = JsonRpc.extractId(request)
            val method = JsonRpc.extractStringField(request, "method")

            val response = when (method) {
                "initialize" -> JsonRpc.result(
                    id,
                    """
                {
                  "protocolVersion": "2024-11-05",
                  "capabilities": {
                    "tools": {}
                  },
                  "serverInfo": {
                    "name": "idea-problems-mcp",
                    "version": "0.1.0"
                  }
                }
                """.trimIndent()
                )

                "tools/list" -> JsonRpc.result(
                    id,
                    """
                {
                  "tools": [
                    {
                      "name": "idea.get_problems",
                      "description": "Return IntelliJ IDEA errors. By default this runs project make and returns compiler diagnostics. Set scope to openFiles for current editor highlighting errors, or project to scan source files for PSI syntax errors.",
                      "inputSchema": {
                        "type": "object",
                        "properties": {
                          "projectPath": {
                            "type": "string",
                            "description": "Optional IntelliJ project base path or project name."
                          },
                          "scope": {
                            "type": "string",
                            "enum": ["openFiles", "project", "build"],
                            "description": "build runs project make and returns compiler diagnostics. openFiles returns current editor highlighting errors only. project scans source files for PSI syntax errors."
                          }
                        },
                        "additionalProperties": false
                      }
                    },
                    {
                      "name": "idea.debug.start",
                      "description": "Start debugging using the currently selected IntelliJ run configuration by default. Only pass configurationName to override the selected configuration.",
                      "inputSchema": {
                        "type": "object",
                        "properties": {
                          "projectPath": {
                            "type": "string",
                            "description": "Optional IntelliJ project base path or project name."
                          },
                          "configurationName": {
                            "type": "string",
                            "description": "Optional override run configuration name. Omit this to debug the configuration currently selected in IntelliJ IDEA."
                          },
                          "waitSeconds": {
                            "type": "integer",
                            "description": "Optional number of seconds to wait for a debug session to appear. Defaults to 5, max 120."
                          }
                        },
                        "additionalProperties": false
                      }
                    },
                    {
                      "name": "idea.debug.configurations",
                      "description": "List IntelliJ run configurations available in the project, including the currently selected one.",
                      "inputSchema": {
                        "type": "object",
                        "properties": {
                          "projectPath": {
                            "type": "string",
                            "description": "Optional IntelliJ project base path or project name."
                          }
                        },
                        "additionalProperties": false
                      }
                    },
                    {
                      "name": "idea.debug.sessions",
                      "description": "List currently running IntelliJ debug sessions.",
                      "inputSchema": {
                        "type": "object",
                        "properties": {
                          "projectPath": {
                            "type": "string",
                            "description": "Optional IntelliJ project base path or project name."
                          }
                        },
                        "additionalProperties": false
                      }
                    },
                    {
                      "name": "idea.debug.status",
                      "description": "Get cached status for a debug run by requestId or sessionId.",
                      "inputSchema": {
                        "type": "object",
                        "properties": {
                          "projectPath": {
                            "type": "string",
                            "description": "Optional IntelliJ project base path or project name."
                          },
                          "requestId": {
                            "type": "string",
                            "description": "Debug request id returned by idea.debug.start."
                          },
                          "sessionId": {
                            "type": "string",
                            "description": "Debug session id returned by idea.debug.start or idea.debug.sessions."
                          }
                        },
                        "additionalProperties": false
                      }
                    },
                    {
                      "name": "idea.debug.output",
                      "description": "Get cached console output for a debug run by requestId or sessionId.",
                      "inputSchema": {
                        "type": "object",
                        "properties": {
                          "projectPath": {
                            "type": "string",
                            "description": "Optional IntelliJ project base path or project name."
                          },
                          "requestId": {
                            "type": "string",
                            "description": "Debug request id returned by idea.debug.start."
                          },
                          "sessionId": {
                            "type": "string",
                            "description": "Debug session id returned by idea.debug.start or idea.debug.sessions."
                          },
                          "maxChars": {
                            "type": "integer",
                            "description": "Maximum number of trailing output characters to return."
                          },
                          "mode": {
                            "type": "string",
                            "enum": ["errors", "raw"],
                            "description": "errors returns error-related excerpts and is the default. raw returns trailing raw console output."
                          }
                        },
                        "additionalProperties": false
                      }
                    },
                    {
                      "name": "idea.debug.breakpoint.add",
                      "description": "Add an IntelliJ line breakpoint at a 1-based file line.",
                      "inputSchema": {
                        "type": "object",
                        "properties": {
                          "projectPath": {
                            "type": "string",
                            "description": "Optional IntelliJ project base path or project name."
                          },
                          "file": {
                            "type": "string",
                            "description": "Absolute local file path."
                          },
                          "line": {
                            "type": "integer",
                            "description": "1-based source line number."
                          }
                        },
                        "required": ["file", "line"],
                        "additionalProperties": false
                      }
                    },
                    {
                      "name": "idea.debug.breakpoint.remove",
                      "description": "Remove IntelliJ line breakpoint(s) at a 1-based file line.",
                      "inputSchema": {
                        "type": "object",
                        "properties": {
                          "projectPath": {
                            "type": "string",
                            "description": "Optional IntelliJ project base path or project name."
                          },
                          "file": {
                            "type": "string",
                            "description": "Absolute local file path."
                          },
                          "line": {
                            "type": "integer",
                            "description": "1-based source line number."
                          }
                        },
                        "required": ["file", "line"],
                        "additionalProperties": false
                      }
                    },
                    {
                      "name": "idea.debug.breakpoints.list",
                      "description": "List all non-default IntelliJ breakpoints in the project.",
                      "inputSchema": {
                        "type": "object",
                        "properties": {
                          "projectPath": {
                            "type": "string",
                            "description": "Optional IntelliJ project base path or project name."
                          }
                        },
                        "additionalProperties": false
                      }
                    },
                    {
                      "name": "idea.debug.breakpoints.remove_all",
                      "description": "Remove all non-default IntelliJ breakpoints in the project and return the removed breakpoints.",
                      "inputSchema": {
                        "type": "object",
                        "properties": {
                          "projectPath": {
                            "type": "string",
                            "description": "Optional IntelliJ project base path or project name."
                          }
                        },
                        "additionalProperties": false
                      }
                    },
                    {
                      "name": "idea.debug.variables",
                      "description": "Return current top-level variables from the selected or specified suspended IntelliJ debug session. The debug session must be paused at a breakpoint or manually paused.",
                      "inputSchema": {
                        "type": "object",
                        "properties": {
                          "projectPath": {
                            "type": "string",
                            "description": "Optional IntelliJ project base path or project name."
                          },
                          "sessionId": {
                            "type": "string",
                            "description": "Optional debug session id from idea.debug.sessions. If omitted, uses current debug session."
                          },
                          "timeoutMs": {
                            "type": "integer",
                            "description": "Optional variable collection timeout in milliseconds. Defaults to 3000."
                          }
                        },
                        "additionalProperties": false
                      }
                    },
                    {
                      "name": "idea.debug.resume",
                      "description": "Resume a suspended IntelliJ debug session after it stops at a breakpoint or manual pause.",
                      "inputSchema": {
                        "type": "object",
                        "properties": {
                          "projectPath": {
                            "type": "string",
                            "description": "Optional IntelliJ project base path or project name."
                          },
                          "requestId": {
                            "type": "string",
                            "description": "Optional debug request id returned by idea.debug.start."
                          },
                          "sessionId": {
                            "type": "string",
                            "description": "Optional debug session id from idea.debug.sessions. If omitted, uses current debug session."
                          }
                        },
                        "additionalProperties": false
                      }
                    },
                    {
                      "name": "idea.debug.stop_all",
                      "description": "Request termination of all running IntelliJ debug sessions for the project.",
                      "inputSchema": {
                        "type": "object",
                        "properties": {
                          "projectPath": {
                            "type": "string",
                            "description": "Optional IntelliJ project base path or project name."
                          }
                        },
                        "additionalProperties": false
                      }
                    }
                  ]
                }
                """.trimIndent()
                )

                "tools/call" -> handleToolCall(id, request)
                "notifications/initialized" -> ""
                else -> JsonRpc.error(id, -32601, "Unknown method: $method")
            }

            if (response.isBlank()) {
                exchange.respondJson(202, "{}")
            } else {
                exchange.respondJson(200, response)
            }
        } catch (t: Throwable) {
            exchange.respondJson(200, JsonRpc.error(id, -32000, "MCP request failed: ${t.message ?: t.javaClass.simpleName}"))
        }
    }

    private fun handleToolCall(id: String, request: String): String {
        val toolName = JsonRpc.extractStringField(request, "name")
        val projectPath = JsonRpc.extractStringField(request, "projectPath")
        val project = ProjectRegistry.first(projectPath)
            ?: return JsonRpc.error(id, -32000, "No open IntelliJ project found")

        val resultJson = when (toolName) {
            "idea.get_problems" -> {
                val scope = JsonRpc.extractStringField(request, "scope")
                val problems = when (scope) {
                    "openFiles" -> ProblemCollector.collectProblems(project)
                    "project" -> ProblemCollector.collectProjectProblems(project)
                    else -> ProblemCollector.collectBuildProblems(project)
                }
                JsonUtil.problems(problems)
            }
            "idea.debug.start" -> {
                val configurationName = JsonRpc.extractStringField(request, "configurationName")
                val waitSeconds = JsonRpc.extractIntField(request, "waitSeconds")
                JsonUtil.debugAction(DebugController.start(project, configurationName, waitSeconds))
            }
            "idea.debug.configurations" -> JsonUtil.debugConfigurations(DebugController.configurations(project))
            "idea.debug.sessions" -> JsonUtil.debugSessions(DebugController.sessions(project))
            "idea.debug.status" -> JsonUtil.debugStatus(
                DebugController.status(
                    project,
                    JsonRpc.extractStringField(request, "requestId"),
                    JsonRpc.extractStringField(request, "sessionId")
                )
            )
            "idea.debug.output" -> JsonUtil.debugOutput(
                DebugController.output(
                    project,
                    JsonRpc.extractStringField(request, "requestId"),
                    JsonRpc.extractStringField(request, "sessionId"),
                    JsonRpc.extractIntField(request, "maxChars"),
                    JsonRpc.extractStringField(request, "mode")
                )
            )
            "idea.debug.breakpoint.add" -> JsonUtil.debugBreakpoint(
                DebugController.addLineBreakpoint(
                    project,
                    JsonRpc.extractStringField(request, "file"),
                    JsonRpc.extractIntField(request, "line")
                )
            )
            "idea.debug.breakpoint.remove" -> JsonUtil.debugBreakpoint(
                DebugController.removeLineBreakpoint(
                    project,
                    JsonRpc.extractStringField(request, "file"),
                    JsonRpc.extractIntField(request, "line")
                )
            )
            "idea.debug.breakpoints.list" -> JsonUtil.debugBreakpoints(DebugController.breakpoints(project))
            "idea.debug.breakpoints.remove_all" -> JsonUtil.debugBreakpoints(DebugController.removeAllBreakpoints(project))
            "idea.debug.variables" -> JsonUtil.debugVariables(
                DebugController.variables(
                    project,
                    JsonRpc.extractStringField(request, "sessionId"),
                    JsonRpc.extractIntField(request, "timeoutMs")
                )
            )
            "idea.debug.resume" -> JsonUtil.debugAction(
                DebugController.resume(
                    project,
                    JsonRpc.extractStringField(request, "requestId"),
                    JsonRpc.extractStringField(request, "sessionId")
                )
            )
            "idea.debug.stop_all" -> JsonUtil.debugAction(DebugController.stopAll(project))
            else -> return JsonRpc.error(id, -32602, "Unknown tool: $toolName")
        }
        return JsonRpc.result(
            id,
            """
            {
              "content": [
                {
                  "type": "text",
                  "text": ${JsonUtil.quote(resultJson)}
                }
              ],
              "structuredContent": $resultJson
            }
            """.trimIndent()
        )
    }
}
