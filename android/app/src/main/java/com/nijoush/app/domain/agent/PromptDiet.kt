package com.nijoush.app.domain.agent

/**
 * Collapses pretty-printed JSON before it is sent to Gemma or Vertex.
 * Prose clinical snapshots are returned unchanged.
 */
object PromptDiet {
    fun minify(text: String): String {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return text
        val head = trimmed.first()
        if (head != '{' && head != '[') return text
        val out = StringBuilder(trimmed.length)
        var inString = false
        var escape = false
        for (ch in trimmed) {
            if (escape) {
                out.append(ch)
                escape = false
                continue
            }
            if (ch == '\\' && inString) {
                out.append(ch)
                escape = true
                continue
            }
            if (ch == '"') {
                inString = !inString
                out.append(ch)
                continue
            }
            if (!inString && ch.isWhitespace()) continue
            out.append(ch)
        }
        return out.toString()
    }
}
