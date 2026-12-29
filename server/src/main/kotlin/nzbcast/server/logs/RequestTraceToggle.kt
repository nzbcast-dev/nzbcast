package nzbcast.server.logs

/** Thread-safe runtime switch for HTTP request tracing, initialized from `NZBCAST_LOG_REQUESTS`. */
class RequestTraceToggle(initial: Boolean = false) {
    @Volatile
    var enabled: Boolean = initial
}
