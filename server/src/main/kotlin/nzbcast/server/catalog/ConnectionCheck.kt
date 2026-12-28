package nzbcast.server.catalog

/** Result of checking credentials and reachability against a metadata service. */
sealed interface ConnectionCheck {
    val message: String
    val detail: String?
}
