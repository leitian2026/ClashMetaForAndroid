package com.github.kr328.clash.custom

import com.github.kr328.clash.design.custom.editor.YamlRename

internal object EditorRenameNames {
    // CUSTOM: recover the new scalar from the definition edit without reparsing the YAML document.
    fun renamedName(source: String, plan: YamlRename.Plan): String? {
        val definition = plan.changes.firstOrNull { change ->
            val lineStart = source.lastIndexOf('\n', (change.start - 1).coerceAtLeast(0)) + 1
            val prefix = source.substring(lineStart, change.start).trimEnd()
            prefix.endsWith("name:") || prefix.endsWith("'name':") || prefix.endsWith("\"name\":")
        } ?: return null
        val previous = source.getOrNull(definition.start - 1)
        val raw = definition.replacement
        return when {
            previous == '\'' -> raw.replace("''", "'")
            previous == '"' -> decodeYamlDoubleQuoted(raw)
            raw.length >= 2 && raw.first() == '"' && raw.last() == '"' ->
                decodeYamlDoubleQuoted(raw.substring(1, raw.length - 1))
            else -> raw
        }
    }

    private fun decodeYamlDoubleQuoted(value: String): String {
        val result = StringBuilder(value.length)
        var index = 0
        while (index < value.length) {
            if (value[index] == '\\' && index + 1 < value.length) {
                val next = value[index + 1]
                result.append(when (next) { 'n' -> '\n'; 'r' -> '\r'; 't' -> '\t'; else -> next })
                index += 2
            } else {
                result.append(value[index++])
            }
        }
        return result.toString()
    }
}
