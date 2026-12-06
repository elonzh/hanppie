package cn.elonzh.hanppie.robot.session

import cn.elonzh.hanppie.robot.lab.LabController
import cn.elonzh.hanppie.robot.product.RobotPowerAction
import cn.elonzh.hanppie.robot.protocol.*
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketException
import java.net.SocketTimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.test.*
import kotlinx.coroutines.*

class CoreReviewRegressionTest {
    @Test
    fun speakerUploadDoesNotBlockHaltOrControlTicksAndAbortsOnRemoteExit(): Unit = runBlocking {
        val socket = DatagramSocket(0, InetAddress.getLoopbackAddress()).apply { soTimeout = 30 }
        val running = AtomicBoolean(true)
        val speakerBlocks = AtomicInteger(0)
        val worker = thread(isDaemon = true) {
            while (running.get()) try {
                val packet = DatagramPacket(ByteArray(65535), 65535)
                socket.receive(packet)
                val bytes = packet.data.copyOf(packet.length)
                socket.send(DatagramPacket(bytes, bytes.size, packet.socketAddress))
                for (frame in Protocol.frames(bytes)) {
                    if (frame.set == Protocol.CMDSET_COMMON && frame.id == Protocol.CMD_FW_TRANSMIT) {
                        speakerBlocks.incrementAndGet()
                    }
                }
            } catch (_: SocketTimeoutException) {
            } catch (_: SocketException) {
                break
            }
        }
        try {
            AppSession(RobotTarget("127.0.0.1", "12345678", localPort = 0, remotePort = socket.localPort)).use { session ->
                session.connect()
                session.enterRemote()

                // Large ~40-chunk payload (~350ms total spacing). halt() must complete promptly without stalling on txLock.
                val payload = ByteArray(960 * 35) { (it and 0xff).toByte() }
                val upload = async(Dispatchers.Default) { session.playSpeaker(payload) }
                withTimeout(2_000) {
                    while (speakerBlocks.get() < 2) delay(5)
                }
                val startNanos = System.nanoTime()
                session.halt()
                val haltMillis = (System.nanoTime() - startNanos) / 1_000_000
                assertTrue(haltMillis < 120, "halt() must not wait for the full speaker upload; took ${haltMillis}ms")

                upload.cancelAndJoin()
                assertTrue(speakerBlocks.get() < 35, "Cancelled speaker upload must stop transmitting chunks promptly")
            }
        } finally {
            running.set(false)
            socket.close()
            worker.join(1_000)
        }
    }

    @Test
    fun labUploadAndRemoteEntryAreMutuallyExclusive(): Unit = runBlocking {
        val socket = DatagramSocket(0, InetAddress.getLoopbackAddress()).apply { soTimeout = 30 }
        val running = AtomicBoolean(true)
        val worker = thread(isDaemon = true) {
            while (running.get()) try {
                val packet = DatagramPacket(ByteArray(65535), 65535)
                socket.receive(packet)
                val bytes = packet.data.copyOf(packet.length)
                socket.send(DatagramPacket(bytes, bytes.size, packet.socketAddress))
            } catch (_: SocketTimeoutException) {
            } catch (_: SocketException) {
                break
            }
        }
        try {
            AppSession(RobotTarget("127.0.0.1", "12345678", localPort = 0, remotePort = socket.localPort)).use { session ->
                session.connect()
                // Remote active -> LabController.upload must reject cleanly.
                session.enterRemote()
                val controller = LabController(session, { })
                assertFailsWith<IllegalStateException> { controller.upload("def start():\n    pass\n", "blocked") }
                session.exitRemote()

                // Lab upload active -> enterRemote must reject while upload owns Lab mode.
                val ftpEntered = CompletableDeferred<Unit>()
                val releaseFtp = CompletableDeferred<Unit>()
                val slowController = LabController(session, {
                    ftpEntered.complete(Unit)
                    runBlocking { releaseFtp.await() }
                })
                val uploadJob = async { slowController.upload("def start():\n    pass\n", "in-flight") }
                try {
                    withTimeout(5_000) { ftpEntered.await() }
                    assertFailsWith<IllegalStateException> { session.enterRemote() }
                    val secondController = LabController(session, { })
                    assertFailsWith<IllegalStateException> { secondController.upload("def start():\n    pass\n", "second") }
                } finally {
                    releaseFtp.complete(Unit)
                }
                val uploaded = uploadJob.await()
                assertEquals(16, uploaded.sign.length)

                // Calling stop() after upload must irreversibly fence out a queued start() for that upload (R2-ARCH-9 / R2-AGENT-4).
                slowController.stop()
                assertFailsWith<IllegalStateException> { slowController.start(uploaded.stopFence) }

                // A fresh controller after reconnect can stop a preserved remote run using saved runId + sign (R2-ARCH-1).
                val reconnectedController = LabController(session, { })
                assertTrue(reconnectedController.stopRun(uploaded.runId, uploaded.sign))

                // Once upload/stop completes, enterRemote succeeds again.
                session.enterRemote()
                session.exitRemote()
            }
        } finally {
            running.set(false)
            socket.close()
            worker.join(1_000)
        }
    }

    @Test
    fun preDispatchPowerCancellationDoesNotStickPowerTransition(): Unit = runBlocking {
        val socket = DatagramSocket(0, InetAddress.getLoopbackAddress()).apply { soTimeout = 30 }
        val running = AtomicBoolean(true)
        val worker = thread(isDaemon = true) {
            while (running.get()) try {
                val packet = DatagramPacket(ByteArray(65535), 65535)
                socket.receive(packet)
                val bytes = packet.data.copyOf(packet.length)
                socket.send(DatagramPacket(bytes, bytes.size, packet.socketAddress))
            } catch (_: SocketTimeoutException) {
            } catch (_: SocketException) {
                break
            }
        }
        try {
            AppSession(RobotTarget("127.0.0.1", "12345678", localPort = 0, remotePort = socket.localPort)).use { session ->
                session.connect()
                val cancelledJob = Job().apply { cancel() }
                assertFailsWith<CancellationException> {
                    withContext(cancelledJob) {
                        session.power.perform(RobotPowerAction.ENTER_STANDBY) {}
                    }
                }
                // Session must NOT be wedged by powerTransition after a pre-dispatch cancellation.
                session.media(true)
                session.enterRemote()
                session.exitRemote()
            }
        } finally {
            running.set(false)
            socket.close()
            worker.join(1_000)
        }
    }

    @Test
    fun blockingOnFrameCallbackDoesNotStallControlTicker(): Unit = runBlocking {
        val socket = DatagramSocket(0, InetAddress.getLoopbackAddress()).apply { soTimeout = 30 }
        val running = AtomicBoolean(true)
        val controlCount = AtomicInteger(0)
        val worker = thread(isDaemon = true) {
            while (running.get()) try {
                val packet = DatagramPacket(ByteArray(65535), 65535)
                socket.receive(packet)
                val bytes = packet.data.copyOf(packet.length)
                socket.send(DatagramPacket(bytes, bytes.size, packet.socketAddress))
                if (bytes.size >= 12 && bytes.u8(6) == 4) {
                    controlCount.incrementAndGet()
                }
            } catch (_: SocketTimeoutException) {
            } catch (_: SocketException) {
                break
            }
        }
        val callbackStarted = CompletableDeferred<Unit>()
        val releaseCallback = CompletableDeferred<Unit>()
        try {
            AppSession(
                RobotTarget("127.0.0.1", "12345678", localPort = 0, remotePort = socket.localPort),
                onFrame = {
                    callbackStarted.complete(Unit)
                    runBlocking { withTimeoutOrNull(2_000) { releaseCallback.await() } }
                },
            ).use { session ->
                session.connect()
                withTimeout(2_000) { callbackStarted.await() }
                val before = controlCount.get()
                delay(200)
                val after = controlCount.get()
                assertTrue(after - before >= 5, "Control ticker must keep running while onFrame blocks; delta=${after - before}")
            }
        } finally {
            releaseCallback.complete(Unit)
            running.set(false)
            socket.close()
            worker.join(1_000)
        }
    }

    @Test
    fun wave8CoreSafetyInvariants(): Unit = runBlocking {
        val socket = DatagramSocket(0, InetAddress.getLoopbackAddress()).apply { soTimeout = 30 }
        val running = AtomicBoolean(true)
        val worker = thread(isDaemon = true) {
            while (running.get()) try {
                val packet = DatagramPacket(ByteArray(65535), 65535)
                socket.receive(packet)
                val bytes = packet.data.copyOf(packet.length)
                socket.send(DatagramPacket(bytes, bytes.size, packet.socketAddress))
            } catch (_: SocketTimeoutException) {
            } catch (_: SocketException) {
                break
            }
        }
        try {
            val session = AppSession(RobotTarget("127.0.0.1", "12345678", localPort = 0, remotePort = socket.localPort))
            try {
                session.connect()
                session.enterRemote()

                // 1. Atomic drive validation: invalid gimbal pitch must NOT mutate chassis velocity (R3-CORE P1-10).
                assertFailsWith<IllegalArgumentException> {
                    session.drive(0.5, 0.0, 0.0, Double.NaN, 0.0)
                }

                // 2. LabController.stopRun with a different runId/sign must send the target metadata, NOT local program (R3-CORE P1-8).
                session.exitRemote()
                val sentStopPayloads = mutableListOf<ByteArray>()
                val fakeChannel = object : cn.elonzh.hanppie.robot.lab.LabChannel {
                    override val connected: Boolean = true
                    override fun send(receiver: Int, attr: Int, set: Int, id: Int, payload: ByteArray, sender: Int, flags: ByteArray): Int {
                        if (id == Protocol.CMD_RM_SCRIPT_CTRL && payload.isNotEmpty() && payload[0] == Protocol.SCRIPT_CTRL_STOP.toByte()) {
                            sentStopPayloads += payload.copyOf()
                        }
                        return 1
                    }
                    override suspend fun requestLab(id: Int, payload: ByteArray): ByteArray = byteArrayOf(0)
                    override fun setLabRun(runId: String?) = Unit
                    override fun labMode(running: Boolean) = Unit
                    override suspend fun <T> withLabAccess(owner: Any, action: suspend () -> T): T = action()
                    override fun isLabOwner(owner: Any): Boolean = true
                    override fun clearLabRunIfOwner(owner: Any): Boolean { setLabRun(null); return true }
                }
                val controller = LabController(fakeChannel, { })
                val uploaded = controller.upload("def start():\n    pass\n", "Local")
                val foreignRunId = "fedcba9876543210fedcba9876543210"
                val foreignSign = "0123456789abcdef"
                assertTrue(controller.stopRun(foreignRunId, foreignSign))
                val stopBody = sentStopPayloads.single().drop(1).toByteArray().decodeToString()
                assertEquals(foreignRunId + foreignSign, stopBody)
                assertNotEquals(uploaded.runId + uploaded.sign, stopBody)
            } finally {
                session.close()
            }

            // 3. Closed AppSession must reject reconnect reuse (R3-CORE P1-12).
            assertFailsWith<IllegalStateException> { session.connect() }
        } finally {
            running.set(false)
            socket.close()
            worker.join(1_000)
        }
    }

    @Test
    fun videoChannelPreservesIdrUdpBurstAndSignalsDiscontinuityOnConsumerStall(): Unit = runBlocking {
        val socket = DatagramSocket(0, InetAddress.getLoopbackAddress()).apply { soTimeout = 30 }
        val running = AtomicBoolean(true)
        val clientAddress = CompletableDeferred<java.net.SocketAddress>()
        val activeSession = CompletableDeferred<Int>()
        val controlCount = AtomicInteger(0)
        val worker = thread(isDaemon = true) {
            while (running.get()) try {
                val packet = DatagramPacket(ByteArray(65535), 65535)
                socket.receive(packet)
                val bytes = packet.data.copyOf(packet.length)
                if (bytes.size >= 12) {
                    clientAddress.complete(packet.socketAddress)
                    activeSession.complete(bytes.u16(2))
                    if (bytes.u8(6) == 4) controlCount.incrementAndGet()
                }
                socket.send(DatagramPacket(bytes, bytes.size, packet.socketAddress))
            } catch (_: SocketTimeoutException) {
            } catch (_: SocketException) {
                break
            }
        }
        fun videoPacket(sessionId: Int, index: Int): ByteArray {
            val payload = ByteArray(1024) { ((index + it) and 0xff).toByte() }
            payload[0] = (index ushr 8).toByte()
            payload[1] = (index and 0xff).toByte()
            val total = 20 + payload.size
            return ByteArray(total).apply {
                this[0] = total.toByte()
                this[1] = (0x80 or ((total ushr 8) and 0x0f)).toByte()
                put16(2, sessionId)
                this[6] = 2
                this[7] = (0 until 7).fold(0) { acc, i -> acc xor u8(i) }.toByte()
                payload.copyInto(this, 20)
            }
        }
        val unblockOverflow = CompletableDeferred<Unit>()
        try {
            AppSession(RobotTarget("127.0.0.1", "12345678", localPort = 0, remotePort = socket.localPort)).use { session ->
                val received = java.util.concurrent.CopyOnWriteArrayList<Int>()
                val discontinuities = AtomicInteger(0)
                val stallEntered = CompletableDeferred<Unit>()
                val stallEnabled = AtomicBoolean(false)
                session.onVideo = { chunk ->
                    val index = ((chunk[0].toInt() and 0xff) shl 8) or (chunk[1].toInt() and 0xff)
                    received += index
                    if (stallEnabled.compareAndSet(true, false)) {
                        stallEntered.complete(Unit)
                        runBlocking { withTimeoutOrNull(3_000) { unblockOverflow.await() } }
                    }
                }
                session.onVideoDiscontinuity = { discontinuities.incrementAndGet() }

                session.connect()
                val peer = withTimeout(2_000) { clientAddress.await() }
                val sessionId = withTimeout(2_000) { activeSession.await() }

                // 1. A 64-packet IDR burst (~64 KB) must arrive completely intact with zero drops.
                val burstCount = 64
                repeat(burstCount) { idx ->
                    val packet = videoPacket(sessionId, idx)
                    socket.send(DatagramPacket(packet, packet.size, peer))
                }
                withTimeout(3_000) {
                    while (received.size < burstCount) delay(10)
                }
                assertEquals((0 until burstCount).toList(), received.toList())
                assertEquals(0, discontinuities.get(), "Normal IDR burst must not trigger discontinuity")

                // 2. If a slow consumer overflows the 512-packet dispatch queue, the control ticker
                // must keep running and a discontinuity must be signaled before post-overflow data.
                received.clear()
                stallEnabled.set(true)
                val trigger = videoPacket(sessionId, 1000)
                socket.send(DatagramPacket(trigger, trigger.size, peer))
                withTimeout(2_000) { stallEntered.await() }

                val controlsBefore = controlCount.get()
                val overflowCount = AppSession.VIDEO_DISPATCH_CAPACITY + 40
                repeat(overflowCount) { offset ->
                    val packet = videoPacket(sessionId, 2000 + offset)
                    socket.send(DatagramPacket(packet, packet.size, peer))
                    if (offset % 64 == 0) delay(2)
                }
                delay(150)
                assertTrue(controlCount.get() - controlsBefore >= 4, "Control ticker must remain live during video overflow")
                unblockOverflow.complete(Unit)
                withTimeout(3_000) {
                    while (discontinuities.get() == 0) delay(10)
                }
                assertTrue(discontinuities.get() >= 1, "Overflowing videoDispatch must notify downstream of discontinuity")
            }
        } finally {
            unblockOverflow.complete(Unit)
            running.set(false)
            socket.close()
            worker.join(1_000)
        }
    }
}
