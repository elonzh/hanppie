package cn.elonzh.hanppie.robot.lab

/** The Lab lifecycle needs a persistent command channel, not a host Python interpreter. */
interface LabChannel {
    val connected: Boolean
    fun send(receiver: Int, attr: Int, set: Int, id: Int, payload: ByteArray = byteArrayOf(),
             sender: Int = 2, flags: ByteArray = byteArrayOf(attr.toByte(), 0)): Int
    /** Correlated scratch_sys reply, retaining its raw selector-specific response bytes. */
    suspend fun requestLab(id: Int, payload: ByteArray): ByteArray
    /** Null retires run-scoped UI and sensor subscriptions; a new owner precedes the execute packet. */
    fun setLabRun(runId: String?)
    fun labMode(running: Boolean = false)
    /** Reserves exclusive Lab session ownership across upload/start/stop so remote control or a second controller cannot interleave. */
    suspend fun <T> withLabAccess(owner: Any = this, action: suspend () -> T): T = action()
    /** Returns true when no other controller currently owns the session Lab channel. */
    fun isLabOwner(owner: Any): Boolean = true
    /** Atomically retires run-scoped subscriptions only when [owner] still owns (or nobody owns) Lab access. */
    fun clearLabRunIfOwner(owner: Any): Boolean {
        if (!isLabOwner(owner)) return false
        setLabRun(null)
        return true
    }
}
