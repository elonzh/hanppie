package cn.elonzh.hanppie.agent.runtime

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** In-process ownership keyed by canonical journal directory. Stale or repeated release cannot remove another lease. */
internal object RuntimeDirectoryOwners {
    private val active = MutableStateFlow<Map<String, Any>>(emptyMap())

    fun acquire(directory: String): AutoCloseable? {
        val token = Any()
        while (true) {
            val current = active.value
            if (directory in current) return null
            if (active.compareAndSet(current, current + (directory to token))) break
        }
        return AutoCloseable { active.update { if (it[directory] === token) it - directory else it } }
    }
}
