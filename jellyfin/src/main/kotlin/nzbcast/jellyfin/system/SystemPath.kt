package nzbcast.jellyfin.system

import nzbcast.jellyfin.http.JellyfinPath

/** Paths for finding the server, its users and signing in. */
internal object SystemPath {
    const val PUBLIC_SYSTEM_INFO = "/System/Info/Public"
    const val SYSTEM_INFO = "/System/Info"
    const val SYSTEM_ENDPOINT = "/System/Endpoint"
    const val SYSTEM_PING = "/System/Ping"
    const val SESSIONS = "/Sessions"
    const val LOGOUT = "/Sessions/Logout"
    const val PUBLIC_USERS = "/Users/Public"
    const val AUTHENTICATE_BY_NAME = "/Users/AuthenticateByName"
    const val CURRENT_USER = "/Users/Me"
    const val USER_CONFIGURATION = "/Users/Configuration"
    const val USER_CONFIGURATION_BY_ID = "${JellyfinPath.USERS_PREFIX}/Configuration"
    const val SOCKET = "/socket"
}
