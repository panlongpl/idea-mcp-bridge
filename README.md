# IDEA MCP Bridge

IntelliJ IDEA plugin that exposes project diagnostics and debug controls to AI coding tools through local MCP and HTTP endpoints.

## Requirements

- IntelliJ IDEA 2024.3 or 2025.1.
- Compatible IDE build range: `243` to `251.*`.
- Requires the IntelliJ Java plugin. The current package targets IntelliJ IDEA, not GoLand or other JetBrains IDEs.

## Run

```bash
./gradlew runIde
```

## Package

```bash
./gradlew buildPlugin
```

The plugin ZIP is written to:

```text
build/distributions/idea-mcp-bridge-0.1.0.zip
```

Open a project in the sandbox IDE, then test:

```bash
curl http://127.0.0.1:39397/health
curl http://127.0.0.1:39397/projects
curl http://127.0.0.1:39397/open-files
curl http://127.0.0.1:39397/problems
curl "http://127.0.0.1:39397/problems?scope=openFiles"
curl "http://127.0.0.1:39397/problems?scope=project"
curl "http://127.0.0.1:39397/problems?scope=build"
curl http://127.0.0.1:39397/debug/configurations
curl http://127.0.0.1:39397/debug/sessions
curl "http://127.0.0.1:39397/debug/start?waitSeconds=30"
curl "http://127.0.0.1:39397/debug/breakpoint/add?file=/absolute/path/src/main/java/demo/App.java&line=42"
curl http://127.0.0.1:39397/debug/breakpoints
curl "http://127.0.0.1:39397/debug/variables?sessionId=<session-id>&timeoutMs=3000"
curl "http://127.0.0.1:39397/debug/breakpoint/remove?file=/absolute/path/src/main/java/demo/App.java&line=42"
curl http://127.0.0.1:39397/debug/breakpoints/remove-all
curl "http://127.0.0.1:39397/debug/status?requestId=<request-id>"
curl "http://127.0.0.1:39397/debug/output?requestId=<request-id>&maxChars=12000"
curl "http://127.0.0.1:39397/debug/output?requestId=<request-id>&mode=raw&maxChars=20000"
curl "http://127.0.0.1:39397/debug/resume?sessionId=<session-id>"
curl http://127.0.0.1:39397/debug/stop-all
```

If multiple projects are open, select one by path:

```bash
curl "http://127.0.0.1:39397/problems?projectPath=/absolute/project/path"
```

By default, `/problems` runs project make and returns compiler diagnostics.
Use `scope=openFiles` to return current editor highlighting errors only.
Use `scope=project` to scan code source files for PSI syntax errors.

## HTTP API

All HTTP APIs listen on `http://127.0.0.1:39397`. Project-aware APIs accept optional `projectPath`, which can be an IntelliJ project base path or project name.

### Health

`/health` checks whether the plugin HTTP service is alive:

```bash
curl http://127.0.0.1:39397/health
```

Response:

```json
{"ok":true,"service":"idea-problems-mcp"}
```

### Projects

`/projects` lists currently open IntelliJ projects:

```bash
curl http://127.0.0.1:39397/projects
```

Response fields:

| Field | Description |
| --- | --- |
| `name` | IntelliJ project name. |
| `basePath` | Project base path, or `null` if IDEA does not expose one. |

### Open Files

`/open-files` lists files currently open in the IntelliJ editor:

```bash
curl http://127.0.0.1:39397/open-files
curl "http://127.0.0.1:39397/open-files?projectPath=/absolute/project/path"
```

Response fields:

| Field | Description |
| --- | --- |
| `projectName` | IntelliJ project name. |
| `file` | Absolute local file path. |

### Problems

`/problems` returns IntelliJ diagnostics:

```bash
curl http://127.0.0.1:39397/problems
curl "http://127.0.0.1:39397/problems?scope=build"
curl "http://127.0.0.1:39397/problems?scope=openFiles"
curl "http://127.0.0.1:39397/problems?scope=project"
curl "http://127.0.0.1:39397/problems?projectPath=/absolute/project/path&scope=build"
```

Query parameters:

| Parameter | Description |
| --- | --- |
| `projectPath` | Optional IntelliJ project base path or project name. |
| `scope` | Optional scope. Defaults to `build`. |

Supported `scope` values:

| Scope | Description |
| --- | --- |
| `build` | Runs project make and returns compiler diagnostics. Use this for unresolved classes, missing imports, type errors, and messages such as `Cannot resolve symbol`. |
| `openFiles` | Returns IDEA highlighting errors for files currently open in the editor. Faster, but only covers opened/analyzed files. |
| `project` | Scans project source files for PSI syntax errors. It does not run compiler diagnostics. |

Response fields:

| Field | Description |
| --- | --- |
| `projectName` | IntelliJ project name. |
| `file` | Absolute local file path. |
| `line` | 1-based line number. |
| `column` | 1-based column number. |
| `severity` | Diagnostic severity, such as `ERROR` or `WARNING`. |
| `message` | Diagnostic message. |

### Debug Configurations

`/debug/configurations` lists IntelliJ run configurations:

```bash
curl http://127.0.0.1:39397/debug/configurations
curl "http://127.0.0.1:39397/debug/configurations?projectPath=/absolute/project/path"
```

Response fields:

| Field | Description |
| --- | --- |
| `name` | Run configuration name. |
| `type` | Run configuration type display name. |
| `selected` | Whether this configuration is currently selected in IntelliJ IDEA. |

### Debug Start

`/debug/start` starts debugging. By default it uses the run configuration currently selected in IntelliJ IDEA:

```bash
curl "http://127.0.0.1:39397/debug/start?waitSeconds=30"
curl "http://127.0.0.1:39397/debug/start?configurationName=Application&waitSeconds=30"
```

Query parameters:

| Parameter | Description |
| --- | --- |
| `projectPath` | Optional IntelliJ project base path or project name. |
| `configurationName` | Optional run configuration name. Omit it to use the selected configuration. |
| `waitSeconds` | Optional seconds to wait for a debug session to appear. Defaults to `5`, max `120`. |

Response fields:

| Field | Description |
| --- | --- |
| `ok` | Whether the request was accepted or completed without known failure. |
| `state` | Debug state, such as `requested`, `running`, `failed`, `stopping`, or `terminated`. |
| `message` | Human-readable state message. |
| `requestId` | Stable id for this debug start request. Prefer this for `/debug/status` and `/debug/output`. |
| `sessionId` | Debug session id. IDEA may later report a different real session id in `/debug/sessions`. |
| `configurationName` | Run configuration used. |

### Debug Sessions

`/debug/sessions` lists current IntelliJ Debug sessions:

```bash
curl http://127.0.0.1:39397/debug/sessions
curl "http://127.0.0.1:39397/debug/sessions?projectPath=/absolute/project/path"
```

Use it to confirm whether Debug is running and to get the real session `id` for `/debug/variables`.

Response fields:

| Field | Description |
| --- | --- |
| `id` | IDEA's real debug session id. |
| `requestId` | Stable request id. If the session was not started by this plugin, this may be `external-<id>`. |
| `displayName` | Debug tab display name. |
| `state` | Cached debug state. |
| `exitCode` | Process exit code, if terminated. |
| `processHandlerPresent` | Whether IDEA exposes a process handler. |
| `terminating` | Whether the process is terminating. |
| `terminated` | Whether the process has terminated. |

### Debug Status

`/debug/status` returns cached state for a debug run:

```bash
curl "http://127.0.0.1:39397/debug/status?requestId=<request-id>"
curl "http://127.0.0.1:39397/debug/status?sessionId=<session-id>"
```

Query parameters:

| Parameter | Description |
| --- | --- |
| `projectPath` | Optional IntelliJ project base path or project name. |
| `requestId` | Debug request id returned by `/debug/start`. |
| `sessionId` | Debug session id returned by `/debug/start` or `/debug/sessions`. |

### Debug Output

`/debug/output` returns Debug console output:

```bash
curl "http://127.0.0.1:39397/debug/output?requestId=<request-id>&mode=raw&maxChars=20000"
curl "http://127.0.0.1:39397/debug/output?sessionId=<session-id>&mode=errors&maxChars=12000"
```

Query parameters:

| Parameter | Description |
| --- | --- |
| `projectPath` | Optional IntelliJ project base path or project name. |
| `requestId` | Debug request id returned by `/debug/start`. Recommended because it is stable. |
| `sessionId` | Debug session id returned by `/debug/start` or `/debug/sessions`. Use this when no `requestId` is available. |
| `mode` | `errors` returns excerpts with clear error signals such as `ERROR`, `SEVERE`, `FATAL`, exceptions, tracebacks, or failure messages. It is the default. `raw` returns trailing raw console output. |
| `maxChars` | Maximum number of trailing output characters to return. Defaults to `12000`. |

`/debug/output` first tries to read the current IntelliJ Debug Console text. If that is unavailable, it falls back to output cached by the plugin's process listener. In `errors` mode, `output` is empty when no clear error signal is found. If the application writes logs only to a file or external log system instead of the IDEA Debug Console, this endpoint cannot read those logs.

### Debug Breakpoints

`/debug/breakpoint/add` adds one line breakpoint. `line` is 1-based, matching IntelliJ IDEA:

```bash
curl "http://127.0.0.1:39397/debug/breakpoint/add?file=/absolute/path/src/main/java/demo/App.java&line=42"
```

`/debug/breakpoint/remove` removes line breakpoint(s) at one file line:

```bash
curl "http://127.0.0.1:39397/debug/breakpoint/remove?file=/absolute/path/src/main/java/demo/App.java&line=42"
```

Query parameters:

| Parameter | Description |
| --- | --- |
| `projectPath` | Optional IntelliJ project base path or project name. |
| `file` | Absolute local file path. |
| `line` | 1-based source line number. |

`/debug/breakpoints` lists non-default breakpoints:

```bash
curl http://127.0.0.1:39397/debug/breakpoints
```

`/debug/breakpoints/remove-all` removes all non-default breakpoints and returns the removed breakpoints:

```bash
curl http://127.0.0.1:39397/debug/breakpoints/remove-all
```

Breakpoint response fields:

| Field | Description |
| --- | --- |
| `type` | IntelliJ breakpoint type. |
| `enabled` | Whether the breakpoint is enabled. |
| `file` | Absolute local file path, if available. |
| `line` | 1-based line number, if available. |
| `suspendPolicy` | IntelliJ suspend policy, if available. |

### Debug Variables

`/debug/variables` reads top-level variables from the current stack frame. The Debug session must be suspended at a breakpoint or manually paused:

```bash
curl "http://127.0.0.1:39397/debug/variables?sessionId=<session-id>&timeoutMs=3000"
```

Query parameters:

| Parameter | Description |
| --- | --- |
| `projectPath` | Optional IntelliJ project base path or project name. |
| `sessionId` | Optional debug session id from `/debug/sessions`. If omitted, uses the current Debug session. |
| `timeoutMs` | Optional variable collection timeout in milliseconds. Defaults to `3000`. |

Response fields:

| Field | Description |
| --- | --- |
| `state` | `suspended` when variables were collected, `running` when the session is not paused. |
| `position` | Current source position as `file:line`, if available. |
| `variables` | Top-level variables from the current stack frame. |
| `variables[].name` | Variable name. |
| `variables[].type` | Variable type, if available. |
| `variables[].value` | Rendered variable value. |
| `variables[].hasChildren` | Whether the variable has expandable children in IDEA. |

### Debug Resume

`/debug/resume` resumes a suspended Debug session after it stops at a breakpoint or manual pause:

```bash
curl "http://127.0.0.1:39397/debug/resume?sessionId=<session-id>"
curl "http://127.0.0.1:39397/debug/resume?requestId=<request-id>"
```

Query parameters:

| Parameter | Description |
| --- | --- |
| `projectPath` | Optional IntelliJ project base path or project name. |
| `requestId` | Optional debug request id returned by `/debug/start`. |
| `sessionId` | Optional debug session id from `/debug/sessions`. If omitted, uses the current Debug session. |

If the session is already running, the endpoint returns `ok: true` with message `Debug session is already running`.

### Debug Stop

`/debug/stop-all` terminates all running Debug sessions for the selected project:

```bash
curl http://127.0.0.1:39397/debug/stop-all
curl "http://127.0.0.1:39397/debug/stop-all?projectPath=/absolute/project/path"
```

### MCP Endpoint

`/mcp` is the HTTP MCP endpoint. MCP clients call it with JSON-RPC methods such as `initialize`, `tools/list`, and `tools/call`:

```bash
curl -X POST http://127.0.0.1:39397/mcp \
  -H 'Content-Type: application/json' \
  -d '{"jsonrpc":"2.0","id":1,"method":"tools/list","params":{}}'
```

## MCP

HTTP MCP endpoint:

```text
http://127.0.0.1:39397/mcp
```

Configure your MCP client with this local HTTP endpoint after installing the plugin and opening a project in IntelliJ IDEA. A typical MCP client entry looks like:

```json
{
  "mcpServers": {
    "idea-mcp-bridge": {
      "type": "http",
      "url": "http://127.0.0.1:39397/mcp"
    }
  }
}
```

If your MCP client asks for the transport type, choose HTTP or streamable HTTP. The plugin does not require a token because it only listens on `127.0.0.1`.

Available tools include:

```text
idea.get_problems
idea.debug.configurations
idea.debug.start
idea.debug.sessions
idea.debug.breakpoint.add
idea.debug.breakpoint.remove
idea.debug.breakpoints.list
idea.debug.breakpoints.remove_all
idea.debug.variables
idea.debug.resume
idea.debug.status
idea.debug.output
idea.debug.stop_all
```

Example JSON-RPC call:

```bash
curl -X POST http://127.0.0.1:39397/mcp \
  -H 'Content-Type: application/json' \
  -d '{"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"idea.get_problems","arguments":{}}}'
```

`idea.get_problems` accepts an optional `scope` argument:

```json
{
  "name": "idea.get_problems",
  "arguments": {}
}
```

The default scope is `build`. It runs project make and returns compiler errors and warnings. Use this when you need unresolved classes, missing imports, type errors, or messages such as `Cannot resolve symbol`.

```json
{
  "name": "idea.get_problems",
  "arguments": {
    "scope": "openFiles"
  }
}
```

`openFiles` returns IDEA highlighting errors for files currently open in the editor. It is faster than build diagnostics, but only reports files IDEA has opened and analyzed.

```json
{
  "name": "idea.get_problems",
  "arguments": {
    "scope": "project"
  }
}
```

`project` scans project source files for PSI syntax errors. It is useful for syntax-level errors, but it does not run compiler diagnostics.

To start debugging from MCP using the run configuration currently selected in IntelliJ IDEA, call `idea.debug.start` with empty arguments:

```json
{
  "name": "idea.debug.start",
  "arguments": {}
}
```

Optionally pass `waitSeconds` to wait for a debug session to appear:

```json
{
  "name": "idea.debug.start",
  "arguments": {
    "waitSeconds": 30
  }
}
```

To add a line breakpoint while the project is running or before startup, call `idea.debug.breakpoint.add`:

```json
{
  "name": "idea.debug.breakpoint.add",
  "arguments": {
    "file": "/absolute/path/src/main/java/demo/App.java",
    "line": 42
  }
}
```

`line` is 1-based, matching the line number shown in IntelliJ IDEA. The plugin chooses the first compatible IntelliJ line breakpoint type for that file.

To list current breakpoints:

```json
{
  "name": "idea.debug.breakpoints.list",
  "arguments": {}
}
```

The result includes each breakpoint's type, enabled state, file, 1-based line, and suspend policy.

When the debug session hits a breakpoint or is manually paused, call `idea.debug.variables` to read variables from the current stack frame:

```json
{
  "name": "idea.debug.variables",
  "arguments": {
    "sessionId": "<session-id>",
    "timeoutMs": 3000
  }
}
```

`sessionId` is optional when there is only one current debug session. `timeoutMs` is optional and defaults to `3000`. If the session is still running, the tool returns `state: "running"` and asks you to hit a breakpoint or pause first.

To continue after a breakpoint or manual pause:

```json
{
  "name": "idea.debug.resume",
  "arguments": {
    "sessionId": "<session-id>"
  }
}
```

To remove a line breakpoint:

```json
{
  "name": "idea.debug.breakpoint.remove",
  "arguments": {
    "file": "/absolute/path/src/main/java/demo/App.java",
    "line": 42
  }
}
```

To remove all current breakpoints:

```json
{
  "name": "idea.debug.breakpoints.remove_all",
  "arguments": {}
}
```

This removes non-default IntelliJ breakpoints and returns the breakpoints that were removed.

## Current Scope

`/problems` runs project make and returns compiler errors and warnings by default. This is slower, but can catch unresolved classes, missing imports, and type errors.
`/problems?scope=openFiles` returns IDEA highlighting errors for files currently open in the editor.
`/problems?scope=project` scans code source files for PSI syntax errors.

Debug tools use IntelliJ run configurations. `idea.debug.start` uses the currently selected run configuration unless `configurationName` is provided. It returns a stable `requestId` and `sessionId`. Use `idea.debug.status` and `idea.debug.output` to inspect delayed failures. `idea.debug.output` defaults to error-related excerpts; set `mode=raw` to retrieve trailing raw console output. Use `idea.debug.breakpoint.add` to set a line breakpoint, `idea.debug.breakpoints.list` to inspect current breakpoints, `idea.debug.variables` after the debug session is suspended at that breakpoint, and `idea.debug.resume` to continue running.

Next good steps:

- Add known project problem files via IntelliJ's problem tracking APIs.
