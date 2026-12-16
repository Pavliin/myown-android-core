package app.myown.core.text

/**
 * En-tête YAML d'une note Markdown (`---` … `---` en tout début de fichier), format compris par
 * Obsidian et la plupart des éditeurs. On n'y lit et n'écrit que `tags:` ; toute autre clé est
 * gardée telle quelle.
 *
 * ```
 * ---
 * tags: [maison, courses]
 * ---
 * ```
 */
object FrontMatter {

    data class Parsed(val yamlLines: List<String>?, val body: String)

    fun split(content: String): Parsed {
        val normalized = content.replace("\r\n", "\n")
        if (!normalized.startsWith("---\n")) return Parsed(null, content)
        val end = normalized.indexOf("\n---", 3)
        if (end < 0) return Parsed(null, content)
        val afterMarker = end + 4
        if (afterMarker < normalized.length && normalized[afterMarker] != '\n') return Parsed(null, content)
        val yaml = normalized.substring(4, end).split('\n').let { if (it == listOf("")) emptyList() else it }
        val body = if (afterMarker >= normalized.length) "" else normalized.substring(afterMarker + 1)
        return Parsed(yaml, body)
    }

    fun tags(content: String): List<String> {
        val yaml = split(content).yamlLines ?: return emptyList()
        val idx = yaml.indexOfFirst { it.trimStart().startsWith("tags:") && !it.startsWith(" ") }
        if (idx < 0) return emptyList()
        val inline = yaml[idx].substringAfter("tags:").trim()
        val raw = when {
            inline.startsWith("[") -> inline.trim('[', ']').split(',')
            inline.isNotEmpty() -> inline.split(',')
            else -> yaml.drop(idx + 1).takeWhile { it.trimStart().startsWith("- ") || it.isBlank() }
                .filter { it.isNotBlank() }.map { it.trimStart().removePrefix("- ") }
        }
        return raw.map { it.trim().trim('"', '\'').removePrefix("#") }.filter { it.isNotEmpty() }.distinct()
    }

    fun body(content: String): String = split(content).body

    /** Réécrit uniquement la clé `tags` (et retire l'en-tête s'il ne contient plus rien). */
    fun withTags(content: String, tags: List<String>): String {
        val parsed = split(content)
        val yaml = parsed.yamlLines?.toMutableList() ?: mutableListOf()
        val idx = yaml.indexOfFirst { it.trimStart().startsWith("tags:") && !it.startsWith(" ") }
        if (idx >= 0) {
            var end = idx + 1
            if (yaml[idx].substringAfter("tags:").isBlank()) {
                while (end < yaml.size && (yaml[end].trimStart().startsWith("- ") || yaml[end].isBlank())) end++
            }
            repeat(end - idx) { yaml.removeAt(idx) }
        }
        val clean = tags.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (clean.isNotEmpty()) {
            val line = "tags: [" + clean.joinToString(", ") { if (it.any { c -> c in ",[]:#\"'" }) "\"${it.replace("\"", "")}\"" else it } + "]"
            yaml.add(if (idx >= 0) idx else 0, line)
        }
        return if (yaml.all { it.isBlank() }) parsed.body
        else "---\n" + yaml.joinToString("\n") + "\n---\n" + parsed.body
    }
}
