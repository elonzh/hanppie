package cn.elonzh.hanppie.virtual

import cn.elonzh.hanppie.resources.*
import cn.elonzh.hanppie.robot.lab.LabAudioClip
import cn.elonzh.hanppie.robot.lab.LabScriptStatus
import cn.elonzh.hanppie.robot.lab.LabUpload
import cn.elonzh.hanppie.robot.protocol.Protocol
import cn.elonzh.hanppie.robot.session.RobotLabSession
import cn.elonzh.hanppie.robot.session.RobotLock
import cn.elonzh.hanppie.ui.i18n.tr
import kotlinx.coroutines.*
import kotlin.uuid.Uuid

/** Simulates the run lifecycle only. User Python is never interpreted on the host. */
internal class VirtualLab(private val scope: CoroutineScope, private val reports: VirtualReports) : RobotLabSession {
    private val lock = RobotLock()
    private var fence = 0L
    private var pending: LabUpload? = null
    private var running: Job? = null

    override fun invalidateMode() = Unit

    override suspend fun upload(source: String, title: String, audio: List<LabAudioClip>): LabUpload {
        val token = lock.withLock { fence }
        delay(320)
        return lock.withLock {
            check(token == fence && running == null)
            val id = Uuid.random().toHexString()
            LabUpload(id, id, id.take(16), token).also { pending = it }
        }
    }

    override suspend fun start() = start(lock.withLock { fence })

    override suspend fun start(expectedStopFence: Long): String = lock.withLock {
        val upload = checkNotNull(pending)
        check(expectedStopFence == fence && upload.stopFence == fence && running == null)
        running = scope.launch {
            delay(150)
            status(LabScriptStatus.STATUS_RUNNING, upload.runId)
            val text = tr(Res.string.virtual_script).encodeToByteArray()
            reports.send(Protocol.CMDSET_RM, Protocol.CMD_RM_SCRIPT_CUSTOM_INFO_PUSH,
                byteArrayOf(0, 0, text.size.toByte(), (text.size shr 8).toByte()) + text)
            delay(4_000)
            status(LabScriptStatus.STATUS_IDLE, upload.runId)
        }
        upload.runId
    }

    private fun status(code: Int, id: String) {
        reports.send(Protocol.CMDSET_RM, Protocol.CMD_RM_SCRIPT_BLOCK_STATUS_PUSH,
            byteArrayOf(code.toByte()) + id.encodeToByteArray())
    }

    override suspend fun stop() {
        cancelRun(null, null)
    }

    override suspend fun stopRun(runId: String, sign: String) = cancelRun(runId, sign)

    private suspend fun cancelRun(runId: String?, sign: String?): Boolean {
        val (job, token) = lock.withLock {
            if (runId != null && (pending?.runId != runId || pending?.sign != sign)) return@withLock null
            fence++
            pending = null
            (running to fence).also { running = null }
        } ?: return false
        job?.cancelAndJoin()
        scope.launch {
            delay(100)
            if (lock.withLock { fence == token && pending == null }) status(LabScriptStatus.STATUS_IDLE, "0".repeat(32))
        }
        return true
    }

    override suspend fun complete(runId: String) = lock.withLock {
        if (pending?.runId == runId) {
            pending = null
            running = null
            true
        } else false
    }
}
