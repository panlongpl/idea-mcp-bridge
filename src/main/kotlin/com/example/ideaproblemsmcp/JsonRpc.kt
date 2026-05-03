package com.example.ideaproblemsmcp

object JsonRpc {
    fun result(id: String, resultJson: String): String {
        return """{"jsonrpc":"2.0","id":$id,"result":$resultJson}"""
    }

    fun error(id: String, code: Int, message: String): String {
        return """
            {
              "jsonrpc": "2.0",
              "id": $id,
              "error": {
                "code": $code,
                "message": ${JsonUtil.quote(message)}
              }
            }
        """.trimIndent()
    }

    fun extractId(json: String): String {
        val number = Regex(""""id"\s*:\s*(-?\d+)""").find(json)?.groupValues?.get(1)
        if (number != null) return number

        val string = extractStringField(json, "id")
        if (string != null) return JsonUtil.quote(string)

        return "null"
    }

    fun extractStringField(json: String, field: String): String? {
        val pattern = Regex(""""${Regex.escape(field)}"\s*:\s*"((?:\\.|[^"\\])*)"""")
        return pattern.find(json)?.groupValues?.get(1)?.let(::unescape)
    }

    fun extractIntField(json: String, field: String): Int? {
        val pattern = Regex(""""${Regex.escape(field)}"\s*:\s*(-?\d+)""")
        return pattern.find(json)?.groupValues?.get(1)?.toIntOrNull()
    }

    private fun unescape(value: String): String {
        return buildString {
            var index = 0
            while (index < value.length) {
                val char = value[index]
                if (char == '\\' && index + 1 < value.length) {
                    when (val next = value[index + 1]) {
                        '\\' -> append('\\')
                        '"' -> append('"')
                        'n' -> append('\n')
                        'r' -> append('\r')
                        't' -> append('\t')
                        else -> append(next)
                    }
                    index += 2
                } else {
                    append(char)
                    index += 1
                }
            }
        }
    }
}
