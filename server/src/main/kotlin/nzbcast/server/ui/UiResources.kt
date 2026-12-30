package nzbcast.server.ui

private const val UI_TOKENS_RESOURCE = "ui/tokens.css"

/** Shared Midnight Obsidian & Broadcast Teal design tokens (`:root` custom properties) for server-rendered pages. */
internal val UI_TOKENS_STYLE: String by lazy {
    loadTextResource(UI_TOKENS_RESOURCE)
}

internal fun loadTextResource(path: String): String {
    val stream = object {}.javaClass.classLoader.getResourceAsStream(path)
        ?: error("Missing UI resource: $path")
    return stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
}
