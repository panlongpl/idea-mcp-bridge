package com.example.ideaproblemsmcp

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.Executors

object IdeaProblemsHttpServer {
    private const val HOST = "127.0.0.1"
    private const val PORT = 39397
    private var server: HttpServer? = null

    @Synchronized
    fun start() {
        if (server != null) return

        val httpServer = HttpServer.create(InetSocketAddress(HOST, PORT), 0)
        httpServer.createContext("/health") { exchange ->
            exchange.respondJson(200, JsonUtil.health())
        }
        httpServer.createContext("/projects") { exchange ->
            val projects = ProjectRegistry.all().map { project ->
                IdeProjectInfo(name = project.name, basePath = project.basePath)
            }
            exchange.respondJson(200, JsonUtil.projects(projects))
        }
        httpServer.createContext("/open-files") { exchange ->
            val project = resolveProject(exchange)
            if (project == null) {
                exchange.respondJson(404, JsonUtil.error("No open IntelliJ project found"))
            } else {
                exchange.respondJson(200, JsonUtil.openFiles(ProblemCollector.collectOpenFiles(project)))
            }
        }
        httpServer.createContext("/problems") { exchange ->
            val project = resolveProject(exchange)
            if (project == null) {
                exchange.respondJson(404, JsonUtil.error("No open IntelliJ project found"))
            } else {
                val scope = exchange.queryParams()["scope"]
                val problems = when (scope) {
                    "openFiles" -> ProblemCollector.collectProblems(project)
                    "project" -> ProblemCollector.collectProjectProblems(project)
                    else -> ProblemCollector.collectBuildProblems(project)
                }
                exchange.respondJson(200, JsonUtil.problems(problems))
            }
        }
        httpServer.createContext("/debug/start") { exchange ->
            val project = resolveProject(exchange)
            if (project == null) {
                exchange.respondJson(404, JsonUtil.error("No open IntelliJ project found"))
            } else {
                val params = exchange.queryParams()
                val configurationName = params["configurationName"]
                val waitSeconds = params["waitSeconds"]?.toIntOrNull()
                exchange.respondJson(200, JsonUtil.debugAction(DebugController.start(project, configurationName, waitSeconds)))
            }
        }
        httpServer.createContext("/debug/configurations") { exchange ->
            val project = resolveProject(exchange)
            if (project == null) {
                exchange.respondJson(404, JsonUtil.error("No open IntelliJ project found"))
            } else {
                exchange.respondJson(200, JsonUtil.debugConfigurations(DebugController.configurations(project)))
            }
        }
        httpServer.createContext("/debug/sessions") { exchange ->
            val project = resolveProject(exchange)
            if (project == null) {
                exchange.respondJson(404, JsonUtil.error("No open IntelliJ project found"))
            } else {
                exchange.respondJson(200, JsonUtil.debugSessions(DebugController.sessions(project)))
            }
        }
        httpServer.createContext("/debug/status") { exchange ->
            val project = resolveProject(exchange)
            if (project == null) {
                exchange.respondJson(404, JsonUtil.error("No open IntelliJ project found"))
            } else {
                val params = exchange.queryParams()
                exchange.respondJson(200, JsonUtil.debugStatus(DebugController.status(project, params["requestId"], params["sessionId"])))
            }
        }
        httpServer.createContext("/debug/output") { exchange ->
            val project = resolveProject(exchange)
            if (project == null) {
                exchange.respondJson(404, JsonUtil.error("No open IntelliJ project found"))
            } else {
                val params = exchange.queryParams()
                exchange.respondJson(200, JsonUtil.debugOutput(DebugController.output(project, params["requestId"], params["sessionId"], params["maxChars"]?.toIntOrNull(), params["mode"])))
            }
        }
        httpServer.createContext("/debug/breakpoint/add") { exchange ->
            val project = resolveProject(exchange)
            if (project == null) {
                exchange.respondJson(404, JsonUtil.error("No open IntelliJ project found"))
            } else {
                val params = exchange.queryParams()
                exchange.respondJson(200, JsonUtil.debugBreakpoint(DebugController.addLineBreakpoint(project, params["file"], params["line"]?.toIntOrNull())))
            }
        }
        httpServer.createContext("/debug/breakpoint/remove") { exchange ->
            val project = resolveProject(exchange)
            if (project == null) {
                exchange.respondJson(404, JsonUtil.error("No open IntelliJ project found"))
            } else {
                val params = exchange.queryParams()
                exchange.respondJson(200, JsonUtil.debugBreakpoint(DebugController.removeLineBreakpoint(project, params["file"], params["line"]?.toIntOrNull())))
            }
        }
        httpServer.createContext("/debug/breakpoints") { exchange ->
            val project = resolveProject(exchange)
            if (project == null) {
                exchange.respondJson(404, JsonUtil.error("No open IntelliJ project found"))
            } else {
                exchange.respondJson(200, JsonUtil.debugBreakpoints(DebugController.breakpoints(project)))
            }
        }
        httpServer.createContext("/debug/breakpoints/remove-all") { exchange ->
            val project = resolveProject(exchange)
            if (project == null) {
                exchange.respondJson(404, JsonUtil.error("No open IntelliJ project found"))
            } else {
                exchange.respondJson(200, JsonUtil.debugBreakpoints(DebugController.removeAllBreakpoints(project)))
            }
        }
        httpServer.createContext("/debug/variables") { exchange ->
            val project = resolveProject(exchange)
            if (project == null) {
                exchange.respondJson(404, JsonUtil.error("No open IntelliJ project found"))
            } else {
                val params = exchange.queryParams()
                exchange.respondJson(200, JsonUtil.debugVariables(DebugController.variables(project, params["sessionId"], params["timeoutMs"]?.toIntOrNull())))
            }
        }
        httpServer.createContext("/debug/resume") { exchange ->
            val project = resolveProject(exchange)
            if (project == null) {
                exchange.respondJson(404, JsonUtil.error("No open IntelliJ project found"))
            } else {
                val params = exchange.queryParams()
                exchange.respondJson(200, JsonUtil.debugAction(DebugController.resume(project, params["requestId"], params["sessionId"])))
            }
        }
        httpServer.createContext("/debug/stop-all") { exchange ->
            val project = resolveProject(exchange)
            if (project == null) {
                exchange.respondJson(404, JsonUtil.error("No open IntelliJ project found"))
            } else {
                exchange.respondJson(200, JsonUtil.debugAction(DebugController.stopAll(project)))
            }
        }
        httpServer.createContext("/mcp") { exchange ->
            McpEndpoint.handle(exchange)
        }

        httpServer.executor = Executors.newCachedThreadPool()
        httpServer.start()
        server = httpServer
    }

    private fun resolveProject(exchange: HttpExchange) =
        ProjectRegistry.first(exchange.queryParams()["projectPath"])

    private fun HttpExchange.queryParams(): Map<String, String> {
        val rawQuery = requestURI.rawQuery ?: return emptyMap()
        return rawQuery.split("&")
            .filter { it.isNotBlank() }
            .map {
                val parts = it.split("=", limit = 2)
                val key = decode(parts[0])
                val value = if (parts.size > 1) decode(parts[1]) else ""
                key to value
            }
            .toMap()
    }

    private fun decode(value: String): String {
        return URLDecoder.decode(value, StandardCharsets.UTF_8)
    }

}
