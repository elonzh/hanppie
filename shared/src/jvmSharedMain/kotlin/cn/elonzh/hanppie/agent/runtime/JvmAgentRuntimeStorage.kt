package cn.elonzh.hanppie.agent.runtime

import androidx.room3.Room
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.channels.OverlappingFileLockException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.util.concurrent.ConcurrentHashMap

private val activeRuntimeOwners = ConcurrentHashMap.newKeySet<String>()

private class RuntimeOwnerLock(
    private val key: String,
    private val channel: FileChannel?,
    private val lock: FileLock?,
    val owned: Boolean,
) {
    fun release() {
        if (!owned) return
        try {
            runCatching { lock?.release() }
            runCatching { channel?.close() }
        } finally {
            activeRuntimeOwners.remove(key)
        }
    }
}

private fun tryAcquireRuntimeOwner(eventDirectory: Path): RuntimeOwnerLock {
    val lockPath = eventDirectory.toAbsolutePath().normalize().resolve(".runtime-owner.lock")
    val key = lockPath.toString()
    if (!activeRuntimeOwners.add(key)) {
        return RuntimeOwnerLock(key, null, null, owned = false)
    }
    var channel: FileChannel? = null
    return try {
        channel = FileChannel.open(lockPath, StandardOpenOption.CREATE, StandardOpenOption.WRITE)
        val lock = channel.tryLock()
        if (lock != null) {
            RuntimeOwnerLock(key, channel, lock, owned = true)
        } else {
            runCatching { channel.close() }
            activeRuntimeOwners.remove(key)
            RuntimeOwnerLock(key, null, null, owned = false)
        }
    } catch (_: OverlappingFileLockException) {
        runCatching { channel?.close() }
        activeRuntimeOwners.remove(key)
        RuntimeOwnerLock(key, null, null, owned = false)
    } catch (_: Exception) {
        runCatching { channel?.close() }
        activeRuntimeOwners.remove(key)
        RuntimeOwnerLock(key, null, null, owned = false)
    }
}

internal fun openAgentRuntimeStorage(
    databasePath: Path,
    eventDirectory: Path,
): AgentRuntimeStorage {
    Files.createDirectories(requireNotNull(databasePath.parent) { "Agent runtime database needs a parent directory" })
    Files.createDirectories(eventDirectory)
    val ownerLock = tryAcquireRuntimeOwner(eventDirectory)
    val database = try {
        buildAgentRuntimeDatabase(
            Room.databaseBuilder<AgentRuntimeDatabase>(name = databasePath.toString()),
        )
    } catch (error: Exception) {
        ownerLock.release()
        throw error
    }
    return try {
        AgentRuntimeStorage(
            sessions = SessionRepository(
                events = JsonlSessionEventStore(JvmJournalDirectory(eventDirectory)),
                dao = database.sessionProjectionDao(),
                database = database,
                recoverActiveRuns = ownerLock.owned,
                allowWrites = ownerLock.owned,
            ),
            database = database,
            onClose = ownerLock::release,
        )
    } catch (error: Exception) {
        database.close()
        ownerLock.release()
        throw error
    }
}
