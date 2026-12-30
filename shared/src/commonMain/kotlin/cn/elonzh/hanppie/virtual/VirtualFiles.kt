package cn.elonzh.hanppie.virtual

import cn.elonzh.hanppie.robot.files.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.io.Sink
import kotlinx.io.Source
import kotlinx.io.readByteArray
import kotlin.time.Clock

/** A private, bounded tree. Paths here are never resolved against the host filesystem. */
internal class VirtualFiles : RobotFileService {
    private val files = mutableMapOf<String, ByteArray?>("/python" to null, "/audio" to null)
    private val mutex = Mutex()
    private val modified = mutableMapOf<String, Long>()

    private fun entry(path: String): RobotFileEntry {
        val bytes = files.getValue(path)
        return RobotFileEntry(path, path.substringAfterLast('/'),
            if (bytes == null) RobotFileKind.DIRECTORY else RobotFileKind.FILE,
            bytes?.size?.toLong() ?: 0, modified[path])
    }

    override suspend fun list(path: String) = mutex.withLock {
        require(path == "/" || files.getValue(path) == null)
        files.keys.filter { RobotFilePath.parent(it) == path }.sorted().map(::entry)
    }

    private fun add(parent: String, name: String, bytes: ByteArray?): RobotFileEntry {
        val path = RobotFilePath.child(parent, RobotFilePath.requireName(name))
        require(parent == "/" || files.getValue(parent) == null)
        require(path !in files && !RobotFilePath.isProtected(path))
        files[path] = bytes
        modified[path] = Clock.System.now().toEpochMilliseconds()
        return entry(path)
    }

    override suspend fun createDirectory(parent: String, name: String) = mutex.withLock { add(parent, name, null) }

    override suspend fun upload(directory: String, preferredName: String, source: Source) = mutex.withLock {
        val available = 16 * 1024 * 1024 - files.values.sumOf { it?.size ?: 0 }
        require(!source.request(available.toLong() + 1))
        add(directory, RobotFilePath.portableUploadName(preferredName), source.readByteArray())
    }

    override suspend fun download(path: String, destination: Sink) {
        destination.write(mutex.withLock { checkNotNull(files.getValue(path)) })
    }

    override suspend fun rename(path: String, newName: String) = mutex.withLock {
        val target = RobotFilePath.child(RobotFilePath.parent(path), RobotFilePath.requireName(newName))
        require(path in files && target !in files && !RobotFilePath.isProtected(path) && !RobotFilePath.isProtected(target))
        files.keys.filter { it == path || it.startsWith("$path/") }.forEach { old ->
            val replacement = target + old.removePrefix(path)
            files[replacement] = files.remove(old)
            modified.remove(old)?.let { modified[replacement] = it }
        }
        target
    }

    override suspend fun delete(entry: RobotFileEntry) {
        mutex.withLock {
            require(!entry.isProtected && entry.path in files && files.keys.none { it.startsWith("${entry.path}/") })
            files.remove(entry.path)
            modified.remove(entry.path)
        }
    }

    override fun close() = Unit
}
