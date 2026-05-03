package com.example.ideaproblemsmcp

import com.intellij.execution.ExecutionException
import com.intellij.execution.ExecutionManager
import com.intellij.execution.ProgramRunnerUtil
import com.intellij.execution.RunManager
import com.intellij.execution.RunnerAndConfigurationSettings
import com.intellij.execution.executors.DefaultDebugExecutor
import com.intellij.execution.process.ProcessEvent
import com.intellij.execution.process.ProcessListener
import com.intellij.execution.runners.ExecutionEnvironmentBuilder
import com.intellij.execution.ui.RunContentDescriptor
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Condition
import com.intellij.openapi.util.Key
import java.time.Instant
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

object DebugController {
    private const val MAX_OUTPUT_CHARS = 200_000
    private val nextExecutionId = AtomicLong(System.currentTimeMillis())
    private val recordsByRequestId = ConcurrentHashMap<String, DebugRunRecord>()
    private val recordsBySessionId = ConcurrentHashMap<String, DebugRunRecord>()

    fun start(project: Project, configurationName: String?, waitSeconds: Int?): DebugActionResult {
        val requestId = UUID.randomUUID().toString()
        val executionId = nextExecutionId.incrementAndGet()
        val sessionId = executionId.toString()
        val boundedWaitSeconds = waitSeconds?.coerceIn(0, 120) ?: 5

        val requested = invokeOnIdeThread {
            val runManager = RunManager.getInstance(project)
            val settings = if (configurationName.isNullOrBlank()) {
                runManager.selectedConfiguration
            } else {
                runManager.allSettings.firstOrNull { it.name == configurationName }
            } ?: return@invokeOnIdeThread DebugActionResult(
                ok = false,
                state = "failed",
                message = missingConfigurationMessage(runManager, configurationName),
                requestId = requestId
            )

            val record = DebugRunRecord(
                requestId = requestId,
                sessionId = sessionId,
                projectName = project.name,
                configurationName = settings.name
            )
            recordsByRequestId[requestId] = record
            recordsBySessionId[sessionId] = record

            val executor = DefaultDebugExecutor.getDebugExecutorInstance()
            try {
                val environment = ExecutionEnvironmentBuilder.create(executor, settings)
                    .executionId(executionId)
                    .build()
                ProgramRunnerUtil.executeConfiguration(environment, true, true)
            } catch (e: ExecutionException) {
                record.markFailed("Debug start failed: ${e.message ?: e.javaClass.simpleName}")
                return@invokeOnIdeThread record.toActionResult()
            } catch (t: Throwable) {
                record.markFailed("Debug start failed: ${t.message ?: t.javaClass.simpleName}")
                return@invokeOnIdeThread record.toActionResult()
            }

            record.markRequested()
            record.toActionResult()
        }

        if (!requested.ok || requested.sessionId == null || boundedWaitSeconds == 0) return requested

        waitForSession(project, requested.sessionId, boundedWaitSeconds)
        return findRecord(requested.requestId, requested.sessionId)?.toActionResult() ?: requested
    }

    fun configurations(project: Project): List<DebugConfigurationInfo> {
        return invokeOnIdeThread {
            val runManager = RunManager.getInstance(project)
            val selected = runManager.selectedConfiguration
            runManager.allSettings.map { settings ->
                DebugConfigurationInfo(
                    name = settings.name,
                    type = settings.type.displayName,
                    selected = settings === selected
                )
            }
        }
    }

    fun sessions(project: Project): List<DebugSessionInfo> {
        return invokeOnIdeThread {
            val executionManager = ExecutionManager.getInstance(project)
            executionManager.getRunningDescriptors(Condition<RunnerAndConfigurationSettings> { true })
                .filter { descriptor -> executionManager.isDebugDescriptor(descriptor) }
                .mapIndexed { index, descriptor ->
                    val sessionId = descriptor.executionId.takeIf { it > 0 }?.toString() ?: index.toString()
                    val record = recordsBySessionId[sessionId]
                    attachProcessListener(record, descriptor)
                    DebugSessionInfo(
                        id = sessionId,
                        requestId = record?.requestId,
                        displayName = descriptor.displayName,
                        state = record?.state ?: descriptor.state(),
                        exitCode = descriptor.processHandler?.exitCode,
                        processHandlerPresent = descriptor.processHandler != null,
                        terminating = descriptor.processHandler?.isProcessTerminating == true,
                        terminated = descriptor.processHandler?.isProcessTerminated == true
                    )
                }
        }
    }

    fun status(project: Project, requestId: String?, sessionId: String?): DebugStatusResult {
        sessions(project)
        val record = findRecord(requestId, sessionId)
            ?: return DebugStatusResult(ok = false, state = "unknown", message = "Debug run not found")

        return record.toStatusResult()
    }

    fun output(
        project: Project,
        requestId: String?,
        sessionId: String?,
        maxChars: Int?,
        mode: String?
    ): DebugOutputResult {
        sessions(project)
        val record = findRecord(requestId, sessionId)
            ?: return DebugOutputResult(ok = false, state = "unknown", message = "Debug run not found")

        return record.toOutputResult(
            maxChars = maxChars?.coerceIn(1, MAX_OUTPUT_CHARS) ?: 12_000,
            mode = if (mode == "raw") "raw" else "errors"
        )
    }

    fun stopAll(project: Project): DebugActionResult {
        return invokeOnIdeThread {
            val executionManager = ExecutionManager.getInstance(project)
            val sessions = executionManager.getRunningDescriptors(Condition<RunnerAndConfigurationSettings> { true })
                .filter { descriptor -> executionManager.isDebugDescriptor(descriptor) }

            sessions.forEach { descriptor ->
                val sessionId = descriptor.executionId.takeIf { it > 0 }?.toString()
                val record = sessionId?.let { recordsBySessionId[it] }
                record?.markStopping()
                val handler = descriptor.processHandler
                if (handler != null && !handler.isProcessTerminated && !handler.isProcessTerminating) {
                    handler.destroyProcess()
                }
            }

            DebugActionResult(
                ok = true,
                state = "stopping",
                message = "Stop requested for ${sessions.size} debug session(s)"
            )
        }
    }

    private fun waitForSession(project: Project, sessionId: String, waitSeconds: Int) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(waitSeconds.toLong())
        while (System.nanoTime() < deadline) {
            sessions(project)
            val record = recordsBySessionId[sessionId]
            if (record != null && record.state != "requested") return
            Thread.sleep(100)
        }
        recordsBySessionId[sessionId]?.markTimeout(waitSeconds)
    }

    private fun findRecord(requestId: String?, sessionId: String?): DebugRunRecord? {
        return sessionId?.let { recordsBySessionId[it] }
            ?: requestId?.let { recordsByRequestId[it] }
    }

    private fun missingConfigurationMessage(
        runManager: RunManager,
        configurationName: String?
    ): String {
        val names = runManager.allSettings.map { it.name }.sorted()
        val suffix = if (names.isEmpty()) {
            " No run configurations are available."
        } else {
            " Available configurations: ${names.joinToString(", ")}"
        }
        return if (configurationName.isNullOrBlank()) {
            "No selected run configuration found.$suffix"
        } else {
            "Run configuration not found: $configurationName.$suffix"
        }
    }

    private fun attachProcessListener(record: DebugRunRecord?, descriptor: RunContentDescriptor) {
        if (record == null || record.listenerAttached) return
        val handler = descriptor.processHandler ?: return
        record.listenerAttached = true
        record.markRunning()
        handler.addProcessListener(object : ProcessListener {
            override fun startNotified(event: ProcessEvent) {
                record.markRunning()
            }

            override fun onTextAvailable(event: ProcessEvent, outputType: Key<*>) {
                record.appendOutput(event.text)
            }

            override fun processWillTerminate(event: ProcessEvent, willBeDestroyed: Boolean) {
                record.markStopping()
            }

            override fun processTerminated(event: ProcessEvent) {
                record.markTerminated(event.exitCode)
            }
        })
        if (handler.isProcessTerminated) {
            record.markTerminated(handler.exitCode)
        }
    }

    private fun ExecutionManager.isDebugDescriptor(descriptor: RunContentDescriptor): Boolean {
        return getExecutors(descriptor).any { executor ->
            executor.id == DefaultDebugExecutor.EXECUTOR_ID
        }
    }

    private fun RunContentDescriptor.state(): String {
        val handler = processHandler ?: return "unknown"
        return when {
            handler.isProcessTerminated -> "terminated"
            handler.isProcessTerminating -> "stopping"
            else -> "running"
        }
    }

    private fun <T> invokeOnIdeThread(action: () -> T): T {
        val app = ApplicationManager.getApplication()
        if (app.isDispatchThread) return action()

        val future = CompletableFuture<T>()
        app.invokeLater {
            try {
                future.complete(action())
            } catch (t: Throwable) {
                future.completeExceptionally(t)
            }
        }
        return future.get(30, TimeUnit.SECONDS)
    }

    private class DebugRunRecord(
        val requestId: String,
        val sessionId: String,
        val projectName: String,
        val configurationName: String
    ) {
        @Volatile var state: String = "requested"
        @Volatile var message: String = "Debug start requested"
        @Volatile var exitCode: Int? = null
        @Volatile var listenerAttached: Boolean = false
        private val output = StringBuilder()
        private val createdAt = Instant.now().toString()
        @Volatile private var updatedAt = createdAt

        @Synchronized fun markRequested() {
            state = "requested"
            message = "Debug start requested"
            touch()
        }

        @Synchronized fun markRunning() {
            state = "running"
            message = "Debug session is running"
            touch()
        }

        @Synchronized fun markStopping() {
            if (state != "terminated" && state != "failed") {
                state = "stopping"
                message = "Debug session is stopping"
                touch()
            }
        }

        @Synchronized fun markTerminated(code: Int?) {
            exitCode = code
            state = if (code == 0 || code == null) "terminated" else "failed"
            message = if (state == "failed") {
                "Debug process terminated with exit code $code"
            } else {
                "Debug process terminated"
            }
            touch()
        }

        @Synchronized fun markFailed(reason: String) {
            state = "failed"
            message = reason
            appendOutput("$reason\n")
            touch()
        }

        @Synchronized fun markTimeout(waitSeconds: Int) {
            if (state == "requested") {
                message = "Debug start was requested, but no debug session was observed within $waitSeconds seconds"
                touch()
            }
        }

        @Synchronized fun appendOutput(text: String) {
            output.append(text)
            if (output.length > MAX_OUTPUT_CHARS) {
                output.delete(0, output.length - MAX_OUTPUT_CHARS)
            }
            touch()
        }

        @Synchronized fun toActionResult(): DebugActionResult {
            return DebugActionResult(
                ok = state != "failed",
                state = state,
                message = message,
                requestId = requestId,
                sessionId = sessionId,
                configurationName = configurationName
            )
        }

        @Synchronized fun toStatusResult(): DebugStatusResult {
            return DebugStatusResult(
                ok = true,
                requestId = requestId,
                sessionId = sessionId,
                projectName = projectName,
                configurationName = configurationName,
                state = state,
                message = message,
                exitCode = exitCode,
                createdAt = createdAt,
                updatedAt = updatedAt
            )
        }

        @Synchronized fun toOutputResult(maxChars: Int, mode: String): DebugOutputResult {
            val source = output.toString()
            val text = if (mode == "raw") {
                source.takeLast(maxChars)
            } else {
                extractErrorOutput(source, maxChars)
            }
            return DebugOutputResult(
                ok = true,
                requestId = requestId,
                sessionId = sessionId,
                state = state,
                message = message,
                exitCode = exitCode,
                output = text,
                mode = mode,
                truncated = source.length > text.length
            )
        }

        private fun touch() {
            updatedAt = Instant.now().toString()
        }

        private fun extractErrorOutput(source: String, maxChars: Int): String {
            if (source.isBlank()) return ""

            val lines = source.lines()
            val keywords = listOf(
                "exception",
                "error",
                "failed",
                "failure",
                "fatal",
                "caused by",
                "traceback",
                "compilation failed",
                "build failed",
                "could not",
                "cannot",
                "unresolved",
                "not found"
            )
            val selectedRanges = linkedSetOf<Int>()

            lines.forEachIndexed { index, line ->
                val lower = line.lowercase()
                if (keywords.any { lower.contains(it) }) {
                    val start = (index - 3).coerceAtLeast(0)
                    val end = (index + 12).coerceAtMost(lines.lastIndex)
                    for (i in start..end) selectedRanges += i
                }
            }

            val selected = if (selectedRanges.isEmpty()) {
                lines.takeLast(80).joinToString("\n")
            } else {
                selectedRanges.sorted().joinToString("\n") { lines[it] }
            }

            return selected.takeLast(maxChars)
        }
    }
}
