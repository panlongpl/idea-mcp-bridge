package com.example.ideaproblemsmcp

import com.sun.net.httpserver.HttpExchange
import java.nio.charset.StandardCharsets

fun HttpExchange.respondJson(status: Int, body: String) {
    val bytes = body.toByteArray(StandardCharsets.UTF_8)
    responseHeaders.add("Content-Type", "application/json; charset=utf-8")
    responseHeaders.add("Access-Control-Allow-Origin", "*")
    responseHeaders.add("Access-Control-Allow-Headers", "content-type")
    responseHeaders.add("Access-Control-Allow-Methods", "GET,POST,OPTIONS")
    sendResponseHeaders(status, bytes.size.toLong())
    responseBody.use { output -> output.write(bytes) }
}
