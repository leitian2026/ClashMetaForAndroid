package com.github.kr328.clash.custom

// CUSTOM (CUSTOM.md #46, not upstream): the name a provider's file is shown under in the built-in editor. Files
// without a `path` are named by a hash and have no extension, so the provider's name is used, with an extension
// that tells the editor how to colour it. Pure logic, tested by ProviderFileNameTests.kt.
object ProviderFileName {
    private val textTypes = setOf("yaml", "yml", "json", "txt", "conf", "ini", "js", "list", "toml")

    /** null: the file is binary (mrs) and cannot be shown as text. */
    fun of(provider: String, fileName: String, format: String): String? {
        val extension = fileName.substringAfterLast('.', "").lowercase()

        if (extension == "mrs" || format.equals("mrs", ignoreCase = true)) return null

        val shown = when {
            extension in textTypes -> extension
            format.equals("text", ignoreCase = true) -> "txt"
            else -> "yaml"
        }

        return if (provider.lowercase().endsWith(".$shown")) provider else "$provider.$shown"
    }
}
