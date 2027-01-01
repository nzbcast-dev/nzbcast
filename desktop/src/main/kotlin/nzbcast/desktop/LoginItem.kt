package nzbcast.desktop

import java.io.IOException

/** Whether the app starts at login. Each system keeps this its own way, so each has its own implementation. */
interface LoginItem {
    @Throws(IOException::class)
    fun isEnabled(): Boolean

    @Throws(IOException::class)
    fun setEnabled(enabled: Boolean)
}
