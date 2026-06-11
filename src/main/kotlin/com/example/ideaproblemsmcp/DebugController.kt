package com.example.ideaproblemsmcp

import com.intellij.execution.ExecutionException
import com.intellij.execution.ExecutionManager
import com.intellij.execution.ProgramRunnerUtil
import com.intellij.execution.impl.ConsoleViewImpl
import com.intellij.execution.RunManager
import com.intellij.execution.RunnerAndConfigurationSettings
import com.intellij.execution.executors.DefaultDebugExecutor
import com.intellij.execution.process.ProcessEvent
import com.intellij.execution.process.ProcessListener
import com.intellij.execution.runners.ExecutionEnvironmentBuilder
import com.intellij.execution.ui.RunContentDescriptor
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.editor.colors.TextAttributesKey
import com.intellij.openapi.project.Project
import com.intellij.openapi.util.Condition
import com.intellij.openapi.util.Key
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.ui.SimpleTextAttributes
import com.intellij.xdebugger.XDebugSession
import com.intellij.xdebugger.XDebuggerManager
import com.intellij.xdebugger.breakpoints.XBreakpointManager
import com.intellij.xdebugger.breakpoints.XBreakpointProperties
import com.intellij.xdebugger.breakpoints.XBreakpointType
import com.intellij.xdebugger.breakpoints.XLineBreakpoint
import com.intellij.xdebugger.breakpoints.XLineBreakpointType
import com.intellij.xdebugger.frame.XCompositeNode
import com.intellij.xdebugger.frame.XDebuggerTreeNodeHyperlink
import com.intellij.xdebugger.frame.XStackFrame
import com.intellij.xdebugger.frame.XValue
import com.intellij.xdebugger.frame.XValueChildrenList
import com.intellij.xdebugger.frame.XValueNode
import com.intellij.xdebugger.frame.XValuePlace
import com.intellij.xdebugger.frame.presentation.XValuePresentation
import com.intellij.xdebugger.frame.presentation.XValuePresentation.XValueTextRenderer
import java.time.Instant
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import javax.swing.Icon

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

        waitForSession(project, requested.requestId, requested.sessionId, boundedWaitSeconds)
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
                    val record = recordForDescriptor(project, sessionId, descriptor)
                    attachProcessListener(record, descriptor)
                    DebugSessionInfo(
                        id = sessionId,
                        requestId = record.requestId,
                        displayName = descriptor.displayName,
                        state = record.state,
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
            ?: return DebugStatusResult(
                ok = false,
                requestId = requestId,
                sessionId = sessionId,
                projectName = project.name,
                state = "unknown",
                message = "Debug run not found"
            )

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
            ?: return DebugOutputResult(
                ok = false,
                requestId = requestId,
                sessionId = sessionId,
                state = "unknown",
                message = "Debug run not found"
            )

        val consoleText = readConsoleText(project, record)
        return record.toOutputResult(
            maxChars = maxChars?.coerceIn(1, MAX_OUTPUT_CHARS) ?: 12_000,
            mode = if (mode == "raw") "raw" else "errors",
            consoleText = consoleText
        )
    }

    fun addLineBreakpoint(project: Project, filePath: String?, line: Int?): DebugBreakpointResult {
        if (filePath.isNullOrBlank()) {
            return DebugBreakpointResult(ok = false, message = "Missing file path")
        }
        val oneBasedLine = line ?: return DebugBreakpointResult(ok = false, message = "Missing line")
        if (oneBasedLine <= 0) {
            return DebugBreakpointResult(ok = false, message = "Line must be 1-based and positive", file = filePath, line = oneBasedLine)
        }

        return invokeOnIdeThread {
            val file = LocalFileSystem.getInstance().findFileByPath(filePath)
                ?: return@invokeOnIdeThread DebugBreakpointResult(ok = false, message = "File not found: $filePath", file = filePath, line = oneBasedLine)
            val zeroBasedLine = oneBasedLine - 1
            val type = lineBreakpointTypes().firstOrNull { breakpointType ->
                breakpointType.canPutAt(file, zeroBasedLine, project)
            } ?: return@invokeOnIdeThread DebugBreakpointResult(
                ok = false,
                message = "No compatible line breakpoint type for $filePath:$oneBasedLine",
                file = filePath,
                line = oneBasedLine
            )

            val breakpointManager = XDebuggerManager.getInstance(project).breakpointManager
            val existing = breakpointManager.findBreakpointAtLine(type, file, zeroBasedLine)
            if (existing != null) {
                return@invokeOnIdeThread DebugBreakpointResult(
                    ok = true,
                    message = "Breakpoint already exists",
                    file = file.path,
                    line = oneBasedLine,
                    breakpointType = type.title
                )
            }

            addLineBreakpointUnchecked(breakpointManager, type, file, zeroBasedLine)
            DebugBreakpointResult(
                ok = true,
                message = "Breakpoint added",
                file = file.path,
                line = oneBasedLine,
                breakpointType = type.title
            )
        }
    }

    fun removeLineBreakpoint(project: Project, filePath: String?, line: Int?): DebugBreakpointResult {
        if (filePath.isNullOrBlank()) {
            return DebugBreakpointResult(ok = false, message = "Missing file path")
        }
        val oneBasedLine = line ?: return DebugBreakpointResult(ok = false, message = "Missing line")
        if (oneBasedLine <= 0) {
            return DebugBreakpointResult(ok = false, message = "Line must be 1-based and positive", file = filePath, line = oneBasedLine)
        }

        return invokeOnIdeThread {
            val file = LocalFileSystem.getInstance().findFileByPath(filePath)
                ?: return@invokeOnIdeThread DebugBreakpointResult(ok = false, message = "File not found: $filePath", file = filePath, line = oneBasedLine)
            val zeroBasedLine = oneBasedLine - 1
            val breakpointManager = XDebuggerManager.getInstance(project).breakpointManager
            var removedTypeTitle: String? = null
            val breakpoints = lineBreakpointTypes().flatMap { type ->
                val found = breakpointManager.findBreakpointsAtLine(type, file, zeroBasedLine)
                if (found.isNotEmpty() && removedTypeTitle == null) {
                    removedTypeTitle = type.title
                }
                found
            }.distinct()
            val failures = removeBreakpointsSafely(breakpointManager, breakpoints)
            val removedCount = breakpoints.size - failures.size
            DebugBreakpointResult(
                ok = failures.isEmpty(),
                message = if (failures.isEmpty()) {
                    "Removed $removedCount breakpoint(s)"
                } else {
                    "Removed $removedCount breakpoint(s), failed ${failures.size}: ${failures.joinToString("; ")}"
                },
                file = file.path,
                line = oneBasedLine,
                breakpointType = removedTypeTitle
            )
        }
    }

    fun breakpoints(project: Project): DebugBreakpointsResult {
        return invokeOnIdeThread {
            val breakpointManager = XDebuggerManager.getInstance(project).breakpointManager
            val breakpoints = breakpointManager.allBreakpoints
                .filterNot { breakpointManager.isDefaultBreakpoint(it) }
                .map { breakpoint -> breakpoint.toInfo() }
            DebugBreakpointsResult(
                ok = true,
                message = "Found ${breakpoints.size} breakpoint(s)",
                count = breakpoints.size,
                breakpoints = breakpoints
            )
        }
    }

    fun removeAllBreakpoints(project: Project): DebugBreakpointsResult {
        return invokeOnIdeThread {
            val breakpointManager = XDebuggerManager.getInstance(project).breakpointManager
            val breakpoints = breakpointManager.allBreakpoints
                .filterNot { breakpointManager.isDefaultBreakpoint(it) }
            val removed = breakpoints.map { breakpoint -> breakpoint.toInfo() }
            val failures = removeBreakpointsSafely(breakpointManager, breakpoints)
            val removedCount = breakpoints.size - failures.size
            DebugBreakpointsResult(
                ok = failures.isEmpty(),
                message = if (failures.isEmpty()) {
                    "Removed $removedCount breakpoint(s)"
                } else {
                    "Removed $removedCount breakpoint(s), failed ${failures.size}: ${failures.joinToString("; ")}"
                },
                count = removedCount,
                breakpoints = removed
            )
        }
    }

    fun variables(project: Project, sessionId: String?, timeoutMs: Int?): DebugVariablesResult {
        val boundedTimeoutMs = timeoutMs?.coerceIn(100, 10_000) ?: 3_000
        val context = invokeOnIdeThread {
            val session = findDebugSession(project, sessionId)
                ?: return@invokeOnIdeThread DebugVariablesResult(ok = false, state = "unknown", message = "No debug session found", sessionId = sessionId)
            val actualSessionId = session.runContentDescriptor.executionId.takeIf { it > 0 }?.toString()
            if (!session.isSuspended) {
                return@invokeOnIdeThread DebugVariablesResult(
                    ok = false,
                    state = "running",
                    message = "Debug session is not suspended. Hit a breakpoint or pause the session before reading variables.",
                    sessionId = actualSessionId
                )
            }
            val frame = session.currentStackFrame
                ?: return@invokeOnIdeThread DebugVariablesResult(ok = false, state = "suspended", message = "No current stack frame", sessionId = actualSessionId)

            val position = session.currentPosition?.let { sourcePosition ->
                "${sourcePosition.file.path}:${sourcePosition.line + 1}"
            }
            VariableCollectionContext(actualSessionId, position, frame)
        }
        if (context is DebugVariablesResult) return context

        val variableContext = context as VariableCollectionContext
        val variables = VariableCollector(boundedTimeoutMs).collect(variableContext.frame)
        return DebugVariablesResult(
            ok = true,
            state = "suspended",
            message = "Collected ${variables.size} variable(s)",
            sessionId = variableContext.sessionId,
            position = variableContext.position,
            variables = variables
        )
    }

    fun resume(project: Project, requestId: String?, sessionId: String?): DebugActionResult {
        sessions(project)
        return invokeOnIdeThread {
            val record = findRecord(requestId, sessionId)
            val targetSessionId = sessionId ?: record?.sessionId
            val session = findDebugSession(project, targetSessionId)
                ?: return@invokeOnIdeThread DebugActionResult(
                    ok = false,
                    state = "unknown",
                    message = "No debug session found",
                    requestId = requestId,
                    sessionId = sessionId
                )
            val actualSessionId = session.runContentDescriptor.executionId.takeIf { it > 0 }?.toString()
            val actualRecord = record ?: actualSessionId?.let { recordsBySessionId[it] }
            if (!session.isSuspended) {
                actualRecord?.markRunning()
                return@invokeOnIdeThread DebugActionResult(
                    ok = true,
                    state = "running",
                    message = "Debug session is already running",
                    requestId = actualRecord?.requestId ?: requestId,
                    sessionId = actualSessionId ?: targetSessionId,
                    configurationName = actualRecord?.configurationName
                )
            }

            session.resume()
            actualRecord?.markRunning()
            DebugActionResult(
                ok = true,
                state = "running",
                message = "Debug session resumed",
                requestId = actualRecord?.requestId ?: requestId,
                sessionId = actualSessionId ?: targetSessionId,
                configurationName = actualRecord?.configurationName
            )
        }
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

    private fun waitForSession(project: Project, requestId: String?, sessionId: String, waitSeconds: Int) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(waitSeconds.toLong())
        while (System.nanoTime() < deadline) {
            sessions(project)
            val record = findRecord(requestId, sessionId)
            if (record != null && record.state != "requested") return
            Thread.sleep(100)
        }
        findRecord(requestId, sessionId)?.markTimeout(waitSeconds)
    }

    private fun findRecord(requestId: String?, sessionId: String?): DebugRunRecord? {
        return sessionId?.let { recordsBySessionId[it] }
            ?: requestId?.let { recordsByRequestId[it] }
    }

    private fun findDebugSession(project: Project, sessionId: String?): XDebugSession? {
        val sessions = XDebuggerManager.getInstance(project).debugSessions
        if (sessionId.isNullOrBlank()) return XDebuggerManager.getInstance(project).currentSession ?: sessions.firstOrNull()
        return sessions.firstOrNull { session ->
            session.runContentDescriptor.executionId.takeIf { it > 0 }?.toString() == sessionId
        }
    }

    private fun lineBreakpointTypes(): List<XLineBreakpointType<*>> {
        return XBreakpointType.EXTENSION_POINT_NAME.extensionList.filterIsInstance<XLineBreakpointType<*>>()
    }

    private fun com.intellij.xdebugger.breakpoints.XBreakpoint<*>.toInfo(): DebugBreakpointInfo {
        val position = sourcePosition
        return DebugBreakpointInfo(
            type = type.title,
            enabled = isEnabled,
            file = position?.file?.path,
            line = position?.line?.plus(1),
            suspendPolicy = suspendPolicy?.name
        )
    }

    private fun removeBreakpointsSafely(
        breakpointManager: XBreakpointManager,
        breakpoints: List<com.intellij.xdebugger.breakpoints.XBreakpoint<*>>
    ): List<String> {
        return breakpoints.mapNotNull { breakpoint ->
            runCatching {
                breakpointManager.removeBreakpoint(breakpoint)
            }.exceptionOrNull()?.let { error ->
                val position = breakpoint.sourcePosition
                val location = position?.let { "${it.file.path}:${it.line + 1}" } ?: breakpoint.type.title
                "$location -> ${error.message ?: error.javaClass.simpleName}"
            }
        }
    }

    private data class VariableCollectionContext(
        val sessionId: String?,
        val position: String?,
        val frame: XStackFrame
    )

    @Suppress("UNCHECKED_CAST")
    private fun addLineBreakpointUnchecked(
        breakpointManager: XBreakpointManager,
        type: XLineBreakpointType<*>,
        file: VirtualFile,
        zeroBasedLine: Int
    ): XLineBreakpoint<*> {
        val typed = type as XLineBreakpointType<XBreakpointProperties<*>>
        return breakpointManager.addLineBreakpoint(typed, file.url, zeroBasedLine, typed.createBreakpointProperties(file, zeroBasedLine))
    }

    private fun recordForDescriptor(
        project: Project,
        sessionId: String,
        descriptor: RunContentDescriptor
    ): DebugRunRecord {
        recordsBySessionId[sessionId]?.let { return it }

        val displayName = descriptor.displayName ?: "External debug session"
        val pendingRecord = recordsByRequestId.values
            .filter { record -> record.matchesPendingDescriptor(project.name, displayName) }
            .maxByOrNull { record -> record.createdAtNanos }
        if (pendingRecord != null) {
            remapSessionId(pendingRecord, sessionId)
            pendingRecord.markRunning()
            return pendingRecord
        }

        val requestId = "external-$sessionId"
        val record = DebugRunRecord(
            requestId = requestId,
            sessionId = sessionId,
            projectName = project.name,
            configurationName = displayName
        )
        record.markRunning()
        recordsBySessionId[sessionId] = record
        recordsByRequestId[requestId] = record
        return record
    }

    private fun remapSessionId(record: DebugRunRecord, actualSessionId: String) {
        if (record.sessionId == actualSessionId) {
            recordsBySessionId[actualSessionId] = record
            return
        }
        recordsBySessionId.remove(record.sessionId, record)
        record.updateSessionId(actualSessionId)
        recordsBySessionId[actualSessionId] = record
    }

    private fun readConsoleText(project: Project, record: DebugRunRecord): String? {
        return invokeOnIdeThread {
            val executionManager = ExecutionManager.getInstance(project)
            val descriptor = executionManager.getRunningDescriptors(Condition<RunnerAndConfigurationSettings> { true })
                .filter { descriptor -> executionManager.isDebugDescriptor(descriptor) }
                .firstOrNull { descriptor ->
                    descriptor.executionId.takeIf { it > 0 }?.toString() == record.sessionId ||
                        descriptor.displayName == record.configurationName
                } ?: return@invokeOnIdeThread null
            val console = descriptor.executionConsole as? ConsoleViewImpl
            console?.flushDeferredText()
            console?.text
        }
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

    private class VariableCollector(private val timeoutMs: Int) {
        fun collect(frame: XStackFrame): List<DebugVariableInfo> {
            val childrenLatch = CountDownLatch(1)
            val childLists = mutableListOf<XValueChildrenList>()
            var errorMessage: String? = null
            frame.computeChildren(object : XCompositeNode {
                override fun addChildren(childrenList: XValueChildrenList, last: Boolean) {
                    synchronized(childLists) {
                        childLists += childrenList
                    }
                    if (last) childrenLatch.countDown()
                }

                override fun tooManyChildren(remaining: Int) {
                    childrenLatch.countDown()
                }

                override fun setAlreadySorted(alreadySorted: Boolean) = Unit

                override fun setErrorMessage(errorMessageValue: String) {
                    errorMessage = errorMessageValue
                    childrenLatch.countDown()
                }

                override fun setErrorMessage(errorMessageValue: String, link: XDebuggerTreeNodeHyperlink?) {
                    errorMessage = errorMessageValue
                    childrenLatch.countDown()
                }

                override fun setMessage(
                    message: String,
                    icon: Icon?,
                    attributes: SimpleTextAttributes,
                    link: XDebuggerTreeNodeHyperlink?
                ) {
                    errorMessage = message
                    childrenLatch.countDown()
                }
            })

            childrenLatch.await(timeoutMs.toLong(), TimeUnit.MILLISECONDS)
            if (errorMessage != null) {
                return listOf(DebugVariableInfo(name = "<error>", type = null, value = errorMessage, hasChildren = false))
            }

            val variables = mutableListOf<DebugVariableInfo>()
            val children = synchronized(childLists) { childLists.toList() }
            children.forEach { childrenList ->
                val normalSize = childrenList.size()
                for (index in 0 until normalSize) {
                    variables += presentValue(childrenList.getName(index), childrenList.getValue(index))
                }
                childrenList.topValues.forEach { topValue ->
                    variables += presentValue(topValue.name, topValue)
                }
            }
            return variables
        }

        private fun presentValue(name: String, value: XValue): DebugVariableInfo {
            val latch = CountDownLatch(1)
            var type: String? = null
            var renderedValue: String? = value.toString()
            var hasChildren = false
            value.computePresentation(object : XValueNode {
                override fun setPresentation(icon: Icon?, typeValue: String?, valueValue: String, hasChildrenValue: Boolean) {
                    type = typeValue
                    renderedValue = valueValue
                    hasChildren = hasChildrenValue
                    latch.countDown()
                }

                override fun setPresentation(icon: Icon?, presentation: XValuePresentation, hasChildrenValue: Boolean) {
                    type = presentation.type
                    renderedValue = renderPresentation(presentation)
                    hasChildren = hasChildrenValue
                    latch.countDown()
                }

                override fun setFullValueEvaluator(fullValueEvaluator: com.intellij.xdebugger.frame.XFullValueEvaluator) = Unit
            }, XValuePlace.TREE)
            latch.await(timeoutMs.toLong(), TimeUnit.MILLISECONDS)
            return DebugVariableInfo(name = name, type = type, value = renderedValue, hasChildren = hasChildren)
        }

        private fun renderPresentation(presentation: XValuePresentation): String {
            val builder = StringBuilder()
            presentation.renderValue(object : XValueTextRenderer {
                override fun renderValue(value: String) {
                    builder.append(value)
                }

                override fun renderStringValue(value: String) {
                    builder.append(value)
                }

                override fun renderNumericValue(value: String) {
                    builder.append(value)
                }

                override fun renderKeywordValue(value: String) {
                    builder.append(value)
                }

                override fun renderValue(value: String, key: TextAttributesKey) {
                    builder.append(value)
                }

                override fun renderStringValue(value: String, additionalSpecialCharsToHighlight: String?, maxLength: Int) {
                    builder.append(value)
                }

                override fun renderComment(comment: String) {
                    builder.append(comment)
                }

                override fun renderSpecialSymbol(symbol: String) {
                    builder.append(symbol)
                }

                override fun renderError(error: String) {
                    builder.append(error)
                }
            })
            return builder.toString()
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
        sessionId: String,
        val projectName: String,
        val configurationName: String
    ) {
        @Volatile var sessionId: String = sessionId
            private set
        @Volatile var state: String = "requested"
        @Volatile var message: String = "Debug start requested"
        @Volatile var exitCode: Int? = null
        @Volatile var listenerAttached: Boolean = false
        val createdAtNanos: Long = System.nanoTime()
        private val output = StringBuilder()
        private val createdAt = Instant.now().toString()
        @Volatile private var updatedAt = createdAt

        @Synchronized fun updateSessionId(newSessionId: String) {
            sessionId = newSessionId
            touch()
        }

        fun matchesPendingDescriptor(projectName: String, displayName: String): Boolean {
            return this.projectName == projectName &&
                configurationName == displayName &&
                state == "requested"
        }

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

        @Synchronized fun toOutputResult(maxChars: Int, mode: String, consoleText: String? = null): DebugOutputResult {
            val cachedOutput = output.toString()
            val source = consoleText?.takeIf { it.isNotBlank() } ?: cachedOutput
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
            val levelPattern = Regex("""(^|\s)(ERROR|SEVERE|FATAL)\s""")
            val keywords = listOf(
                "failed",
                "failure",
                "caused by",
                "traceback",
                "compilation failed",
                "build failed",
                "unresolved"
            )
            val selectedRanges = linkedSetOf<Int>()

            lines.forEachIndexed { index, line ->
                val lower = line.lowercase()
                val isErrorLike = levelPattern.containsMatchIn(line) ||
                    line.contains("Exception") ||
                    line.contains("Error") ||
                    keywords.any { lower.contains(it) }
                if (isErrorLike) {
                    val start = (index - 3).coerceAtLeast(0)
                    val end = (index + 12).coerceAtMost(lines.lastIndex)
                    for (i in start..end) selectedRanges += i
                }
            }

            if (selectedRanges.isEmpty()) return ""
            val selected = selectedRanges.sorted().joinToString("\n") { lines[it] }

            return selected.takeLast(maxChars)
        }
    }
}
