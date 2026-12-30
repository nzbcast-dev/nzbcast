package nzbcast.server.logs

private const val SECRET_NAME = "api_?key|token|pass(?:word)?|pw"

/** A quoted secret, as in a client's `Token="..."` header or a JSON body's `"Pw":"..."`. */
private val QUOTED_SECRET = Regex("""(?i)($SECRET_NAME)(="|"\s*:\s*")[^"]*""")

/** A secret in a URL or a message, such as an indexer's ?apikey=... or USENET_PASS=... */
private val PLAIN_SECRET = Regex("""(?i)($SECRET_NAME)=[^"&\s]+""")

/** The line with its keys, tokens and passwords hidden. */
internal fun String.redacted(): String = this
    .replace(QUOTED_SECRET) { "${it.groupValues[1]}${it.groupValues[2]}***" }
    .replace(PLAIN_SECRET) { "${it.groupValues[1]}=***" }

/** The error's message (or class name if missing) with keys, tokens and passwords hidden. */
internal fun Throwable.redactedMessage(): String = (message ?: this::class.simpleName.orEmpty()).redacted()
