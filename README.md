# IDEA MCP Bridge

IntelliJ IDEA plugin that exposes project diagnostics and debug controls to AI coding tools through local MCP and HTTP endpoints.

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
curl "http://127.0.0.1:39397/debug/status?requestId=<request-id>"
curl "http://127.0.0.1:39397/debug/output?requestId=<request-id>&maxChars=12000"
curl "http://127.0.0.1:39397/debug/output?requestId=<request-id>&mode=raw&maxChars=20000"
curl http://127.0.0.1:39397/debug/stop-all
```

If multiple projects are open, select one by path:

```bash
curl "http://127.0.0.1:39397/problems?projectPath=/absolute/project/path"
```

By default, `/problems` runs project make and returns compiler diagnostics.
Use `scope=openFiles` to return current editor highlighting errors only.
Use `scope=project` to scan code source files for PSI syntax errors.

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

## Current Scope

`/problems` runs project make and returns compiler errors and warnings by default. This is slower, but can catch unresolved classes, missing imports, and type errors.
`/problems?scope=openFiles` returns IDEA highlighting errors for files currently open in the editor.
`/problems?scope=project` scans code source files for PSI syntax errors.

Debug tools use IntelliJ run configurations. `idea.debug.start` uses the currently selected run configuration unless `configurationName` is provided. It returns a stable `requestId` and `sessionId`. Use `idea.debug.status` and `idea.debug.output` to inspect delayed failures. `idea.debug.output` defaults to error-related excerpts; set `mode=raw` to retrieve trailing raw console output.

Next good steps:

- Add known project problem files via IntelliJ's problem tracking APIs.
