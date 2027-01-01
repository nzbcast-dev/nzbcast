package nzbcast.desktop

import java.io.IOException

/** Remembers the choice in memory, or refuses every change when it is not [writable]. */
class FakeLoginItem(private val writable: Boolean = true) : LoginItem {
    private var enabled = false

    override fun isEnabled(): Boolean = enabled

    override fun setEnabled(enabled: Boolean) {
        if (!writable) throw IOException("Read-only")

        this.enabled = enabled
    }
}
