"""RoboMaster App-compatible UDP session used to reach the native Lab subsystem."""

from __future__ import annotations

import math
import queue
import select
import socket
import threading
import time
from collections import deque
from collections.abc import Callable, Sequence
from dataclasses import dataclass, field, replace

from . import protocol
from .product import RobotProduct, updated_product

__all__ = ["MAX_MOTION_LEASE_SECONDS", "AppConnection", "AppConnectionInfo", "open_udp"]

MAX_MOTION_LEASE_SECONDS = 1.0
_MOTION_RX_FRESHNESS_SECONDS = 0.5
_PeriodicCommand = tuple[int, int, int, int, int, bytes]
_PRECONNECT_CHANNELS = frozenset((0, 1, 3))
_SESSION_CHANNELS = frozenset((1, 2, 3, 4, 5))
_MIN_OUTER_LENGTHS: dict[int, int] = {
    0: 12,
    1: 28,
    2: 21,
    3: 12,
    4: 34,
    5: 20,
}


def _validate_motion_lease(lease_seconds: float | None) -> float:
    if (
        lease_seconds is None
        or not math.isfinite(lease_seconds)
        or lease_seconds <= 0
        or lease_seconds > MAX_MOTION_LEASE_SECONDS
    ):
        raise ValueError(
            f"lease_seconds must be a finite number in (0, {MAX_MOTION_LEASE_SECONDS}]"
        )
    return float(lease_seconds)


def _is_valid_outer_header(data: bytes, *, allowed_channels: frozenset[int]) -> bool:
    if len(data) < 12:
        return False
    channel = data[6]
    if channel not in allowed_channels:
        return False
    if data[7] != protocol.xor_header(data[:7]):
        return False
    if (data[1] & 0x80) == 0:
        return False
    declared_len = data[0] | ((data[1] & 0x0F) << 8)
    min_len = _MIN_OUTER_LENGTHS.get(channel, 12)
    if declared_len < min_len or declared_len != len(data):
        return False
    if channel == 1:
        if len(data) == 28:
            return True
        if len(data) < 34:
            return False
        duss_len = int.from_bytes(data[32:34], "little")
        return 34 + duss_len == len(data)
    if channel == 4:
        duss_len = int.from_bytes(data[32:34], "little")
        return 34 + duss_len == len(data)
    return True


@dataclass(frozen=True)
class AppConnectionInfo:
    ip: str
    appid: str
    state: str
    mac: str = ""
    product: RobotProduct = field(default_factory=RobotProduct)


def open_udp(bind_ip: str, port: int, *, broadcast: bool = False) -> socket.socket:
    connection = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    connection.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    if broadcast:
        connection.setsockopt(socket.SOL_SOCKET, socket.SO_BROADCAST, 1)
    connection.bind((bind_ip, port))
    connection.setblocking(False)
    return connection


class AppConnection:
    """Own the AppID claim, outer session and DUSS receive loop."""

    def __init__(
        self,
        robot_ip: str,
        appid: str,
        *,
        local_ip: str = "0.0.0.0",
        local_port: int = protocol.LOCAL_CONTROL_PORT,
        debug: bool = False,
        rx_timeout: float = 5.0,
    ) -> None:
        if not math.isfinite(rx_timeout) or rx_timeout <= 0:
            raise ValueError("rx_timeout must be a positive finite number")
        self.robot_ip = robot_ip.strip()
        self._pinned_robot_ip = self.robot_ip
        self.appid = protocol.normalize_appid(appid)
        self.local_ip = local_ip
        self.local_port = int(local_port)
        self.debug = debug
        self._rx_timeout = float(rx_timeout)
        self.info = AppConnectionInfo(self.robot_ip, self.appid, "disconnected")
        self.envelope = protocol.AppEnvelope()
        self.socket: socket.socket | None = None
        self.connected = False
        self.suspend_idle_keepalive = False
        self._sequence = protocol.INITIAL_DUSS_SEQUENCE
        self._stop = threading.Event()
        self._thread: threading.Thread | None = None
        self._session_generation = 0
        self._control_generation = 0
        self._callback_queue: queue.Queue[tuple[int, str, object] | None] = queue.Queue(maxsize=256)
        self._callback_thread: threading.Thread | None = None
        self._tx_lock = threading.RLock()
        self._state_lock = threading.RLock()
        self._callbacks: dict[str, list[Callable[[object], None]]] = {}
        self._sync_disconnect_hooks: list[Callable[[str], None]] = []
        self._battery: int | None = None
        self._last_rx = 0.0
        self._control_payload = protocol.NEUTRAL_CONTROL
        self._control_deadline: float | None = None
        self._periodic_duss: dict[
            str, tuple[_PeriodicCommand, float | None, _PeriodicCommand | None]
        ] = {}
        self._pending_stops: dict[str, _PeriodicCommand] = {}
        self._replaced_stop_seq = 0
        self._mode_keepalive = bytes.fromhex(protocol.MODE_NORMAL)
        self._send_sdk_ready = True
        self._frame_condition = threading.Condition()
        self._recent_frames: deque[protocol.DussFrame] = deque(maxlen=256)

    @property
    def control_generation(self) -> int:
        with self._tx_lock:
            return self._control_generation

    def is_rx_fresh(self, now: float | None = None) -> bool:
        """Return whether a verified packet arrived within the motion freshness bound."""

        with self._tx_lock:
            if not self.connected or self._last_rx <= 0.0:
                return False
            current = time.monotonic() if now is None else now
            limit = min(_MOTION_RX_FRESHNESS_SECONDS, self._rx_timeout)
            return (current - self._last_rx) < limit

    def _add_sync_disconnect_hook(self, hook: Callable[[str], None]) -> None:
        with self._state_lock:
            self._sync_disconnect_hooks.append(hook)

    def on(self, event: str, callback: Callable[[object], None]) -> Callable[[object], None]:
        with self._state_lock:
            self._callbacks.setdefault(event, []).append(callback)
        return callback

    def off(self, event: str, callback: Callable[[object], None] | None = None) -> bool:
        with self._state_lock:
            callbacks = self._callbacks.get(event, [])
            if not callbacks:
                return False
            if callback is None:
                callbacks.clear()
                return True
            try:
                callbacks.remove(callback)
            except ValueError:
                return False
            return True

    def _dispatch_callbacks(self, event: str, value: object) -> None:
        with self._state_lock:
            listeners = tuple(self._callbacks.get(event, ()))
        for callback in listeners:
            try:
                callback(value)
            except Exception as error:  # pragma: no cover - application callback
                self._log(f"callback {event!r} failed: {error}")

    def _emit(self, event: str, value: object, *, session_gen: int | None = None) -> None:
        with self._tx_lock:
            worker = self._callback_thread
            target_queue = self._callback_queue
            gen = self._session_generation if session_gen is None else session_gen
        if worker is None or not worker.is_alive():
            self._dispatch_callbacks(event, value)
            return
        try:
            target_queue.put_nowait((gen, event, value))
        except queue.Full:
            try:
                target_queue.get_nowait()
            except queue.Empty:
                pass
            try:
                target_queue.put_nowait((gen, event, value))
            except queue.Full:
                pass

    def _callback_loop(
        self,
        worker_queue: queue.Queue[tuple[int, str, object] | None] | None = None,
        worker_generation: int | None = None,
    ) -> None:
        active_queue = self._callback_queue if worker_queue is None else worker_queue
        while True:
            item = active_queue.get()
            if item is None:
                return
            item_gen, event, value = item
            if worker_generation is not None:
                with self._tx_lock:
                    current_gen = self._session_generation
                if item_gen != worker_generation or item_gen != current_gen:
                    continue
            self._dispatch_callbacks(event, value)

    def _stop_callback_worker(
        self,
        worker: threading.Thread | None,
        worker_queue: queue.Queue[tuple[int, str, object] | None] | None,
    ) -> None:
        if worker is None or worker_queue is None:
            return
        while True:
            try:
                worker_queue.get_nowait()
            except queue.Empty:
                break
        try:
            worker_queue.put_nowait(None)
        except queue.Full:
            pass
        if worker is not threading.current_thread():
            worker.join(timeout=1.0)

    def initialize(self, *, timeout: float = 20.0) -> bool:
        if self.connected:
            return True
        self._stop.clear()
        try:
            self._claim_appid(timeout)
            time.sleep(0.2)
            sock = open_udp(self.local_ip, self.local_port)
            sock.setsockopt(socket.SOL_SOCKET, socket.SO_RCVBUF, 4 * 1024 * 1024)
            with self._tx_lock:
                old_worker = self._callback_thread
                old_queue = self._callback_queue
                self._callback_thread = None
                self.envelope = protocol.AppEnvelope()
                self._sequence = protocol.INITIAL_DUSS_SEQUENCE
                self._control_payload = protocol.NEUTRAL_CONTROL
                self._control_deadline = None
                self._periodic_duss.clear()
                self._pending_stops.clear()
                self._session_generation += 1
                self._control_generation += 1
                session_gen = self._session_generation
                self.socket = sock
            self._stop_callback_worker(old_worker, old_queue)
            self._open_outer_session(timeout=min(timeout, 5.0))
            self._last_rx = time.monotonic()
            self._send_connection_setup()
            self.connected = True
            worker_queue: queue.Queue[tuple[int, str, object] | None] = queue.Queue(maxsize=256)
            worker = threading.Thread(
                target=self._callback_loop,
                args=(worker_queue, session_gen),
                name=f"hanppie-callbacks-{session_gen}",
                daemon=True,
            )
            with self._tx_lock:
                self._callback_queue = worker_queue
                self._callback_thread = worker
            worker.start()
            self._thread = threading.Thread(
                target=self._receive_loop, name="hanppie-app", daemon=True
            )
            self._thread.start()
            return True
        except Exception:
            self.close()
            raise

    def close(self) -> None:
        # Atomically revoke motion, zero actuators, and mark offline before halting loops (R3-CORE P1-3).
        with self._tx_lock:
            self._stop.set()
            if self.connected and self.socket is not None:
                self.revoke_control_and_stop()
            self.connected = False
        thread = self._thread
        self._thread = None
        if thread is not None and thread is not threading.current_thread():
            thread.join(timeout=1.0)
        self._teardown_transport(emit_disconnect=False, reason=None)
        with self._tx_lock:
            callback_thread = self._callback_thread
            callback_queue = self._callback_queue
            self._callback_thread = None
        self._stop_callback_worker(callback_thread, callback_queue)

    def _queue_stop_obligation_locked(self, name: str, stop_command: _PeriodicCommand) -> None:
        existing = self._pending_stops.get(name)
        if existing is not None and existing != stop_command:
            self._replaced_stop_seq += 1
            self._pending_stops[f"{name}#prev:{self._replaced_stop_seq}"] = existing
        self._pending_stops[name] = stop_command

    def register_stop_obligation(
        self,
        name: str,
        stop_command: _PeriodicCommand,
        *,
        expected_generation: int | None = None,
    ) -> None:
        """Record a stop command that must be attempted before clearing even if activation fails."""

        with self._tx_lock:
            if expected_generation is not None and expected_generation != self._control_generation:
                raise RuntimeError("control authorization was revoked")
            self._queue_stop_obligation_locked(name, stop_command)

    def stop_periodic_duss(self, name: str, stop_command: _PeriodicCommand) -> None:
        """Remove a periodic DUSS command and attempt its stop while retaining it on send failure."""

        with self._tx_lock:
            previous = self._periodic_duss.pop(name, None)
            if previous is not None and previous[2] is not None and previous[2] != stop_command:
                self._queue_stop_obligation_locked(name, previous[2])
            self._queue_stop_obligation_locked(name, stop_command)
            if self.socket is not None and self.connected:
                try:
                    self.send_duss(*stop_command)
                except (OSError, RuntimeError):
                    return
                if self._pending_stops.get(name) == stop_command:
                    self._pending_stops.pop(name, None)

    def revoke_control_and_stop(
        self,
        extra_stops: Sequence[_PeriodicCommand] = (),
    ) -> int:
        """Atomically revoke active motion leases and best-effort zero every actuator."""

        with self._tx_lock:
            self._control_generation += 1
            generation = self._control_generation
            for name, (_, _, on_expire) in list(self._periodic_duss.items()):
                if on_expire is not None:
                    self._queue_stop_obligation_locked(name, on_expire)
            self._control_payload = protocol.NEUTRAL_CONTROL
            self._control_deadline = None
            self._periodic_duss.clear()
            if self.socket is not None and self.connected:
                try:
                    self.send_control(protocol.NEUTRAL_CONTROL)
                except (OSError, RuntimeError):
                    pass
                delivered: list[_PeriodicCommand] = []
                for key, stop_cmd in list(self._pending_stops.items()):
                    try:
                        self.send_duss(*stop_cmd)
                    except (OSError, RuntimeError):
                        continue
                    self._pending_stops.pop(key, None)
                    delivered.append(stop_cmd)
                for extra in extra_stops:
                    if extra in delivered:
                        continue
                    try:
                        self.send_duss(*extra)
                    except (OSError, RuntimeError):
                        pass
            return generation

    def _send_failsafe_zeroes(self) -> None:
        self.revoke_control_and_stop()

    def _teardown_transport(
        self,
        *,
        emit_disconnect: bool,
        reason: str | None,
        revoke_before_disconnect: bool = False,
    ) -> None:
        with self._tx_lock:
            was_connected = self.connected
            if revoke_before_disconnect and self.connected and self.socket is not None:
                self.revoke_control_and_stop()
            self.connected = False
            self._control_generation += 1
            session_gen = self._session_generation
            self._control_payload = protocol.NEUTRAL_CONTROL
            self._control_deadline = None
            self._periodic_duss.clear()
            self._pending_stops.clear()
            sock = self.socket
            self.socket = None
        with self._state_lock:
            hooks = tuple(self._sync_disconnect_hooks)
            self._mode_keepalive = bytes.fromhex(protocol.MODE_NORMAL)
            self._send_sdk_ready = True
        disconnect_reason = reason or "link lost"
        for hook in hooks:
            try:
                hook(disconnect_reason)
            except Exception as error:  # pragma: no cover - defensive hook guard
                self._log(f"sync disconnect hook failed: {error}")
        if sock is not None:
            try:
                sock.close()
            except OSError:
                pass
        self.info = AppConnectionInfo(self.robot_ip, self.appid, "disconnected", self.info.mac)
        with self._frame_condition:
            self._recent_frames.clear()
            self._frame_condition.notify_all()
        if emit_disconnect and was_connected:
            self._emit("disconnected", disconnect_reason, session_gen=session_gen)

    def _handle_link_lost(self, reason: str) -> None:
        self._log(f"link lost: {reason}")
        self._stop.set()
        self._teardown_transport(
            emit_disconnect=True,
            reason=reason,
            revoke_before_disconnect=True,
        )

    def _claim_appid(self, timeout: float) -> None:
        claim = self.appid.encode("ascii")
        connection = open_udp("0.0.0.0", protocol.APP_PORT, broadcast=True)
        deadline = time.monotonic() + timeout
        broadcast_deadline = min(deadline, time.monotonic() + 4.0)
        last_claim = 0.0
        saw_broadcast = False
        try:
            if self.robot_ip:
                connection.sendto(claim, (self.robot_ip, protocol.ROBOT_APP_PORT))
                last_claim = time.monotonic()
            while time.monotonic() < deadline:
                now = time.monotonic()
                if self.robot_ip and not saw_broadcast and now >= broadcast_deadline:
                    self.info = AppConnectionInfo(self.robot_ip, self.appid, "reconnect")
                    return
                if self.robot_ip and saw_broadcast and now - last_claim >= 1.0:
                    connection.sendto(claim, (self.robot_ip, protocol.ROBOT_APP_PORT))
                    last_claim = now
                readable, _, _ = select.select([connection], [], [], 0.2)
                for ready in readable:
                    data, address = ready.recvfrom(65535)
                    peer_ip = address[0]
                    broadcast = protocol.parse_robot_broadcast(data)
                    if broadcast is None:
                        continue
                    # Never let an unrelated robot broadcast hijack a caller-pinned target IP.
                    if self._pinned_robot_ip and peer_ip != self._pinned_robot_ip:
                        continue
                    saw_broadcast = True
                    target_ip = self._pinned_robot_ip or peer_ip or broadcast.robot_ip
                    self.robot_ip = target_ip
                    self.info = AppConnectionInfo(
                        target_ip,
                        broadcast.appid,
                        "pairing" if broadcast.pairing else "idle",
                        broadcast.robot_mac,
                    )
                    if broadcast.appid == self.appid:
                        connection.sendto(claim, (target_ip, protocol.ROBOT_APP_PORT))
                        return
                    if broadcast.appid == "00000000" or broadcast.pairing:
                        connection.sendto(claim, (target_ip, protocol.ROBOT_APP_PORT))
                        last_claim = time.monotonic()
            if self.robot_ip and not saw_broadcast:
                self.info = AppConnectionInfo(self.robot_ip, self.appid, "reconnect")
                return
            raise TimeoutError(f"AppID claim timed out for {self.appid}")
        finally:
            connection.close()

    def _open_outer_session(self, timeout: float) -> None:
        if self.socket is None:
            raise RuntimeError("control socket is not open")
        target = (self.robot_ip, protocol.ROBOT_CONTROL_PORT)
        deadline = time.monotonic() + timeout
        last_send = 0.0
        while time.monotonic() < deadline:
            now = time.monotonic()
            if now - last_send >= 0.2:
                with self._tx_lock:
                    packet = self.envelope.preconnect()
                    self.socket.sendto(packet, target)
                last_send = now
            readable, _, _ = select.select([self.socket], [], [], 0.03)
            for ready in readable:
                data, peer = ready.recvfrom(65535)
                if self.robot_ip and peer[0] != self.robot_ip:
                    continue
                if peer[1] != protocol.ROBOT_CONTROL_PORT:
                    continue
                if not _is_valid_outer_header(data, allowed_channels=_PRECONNECT_CHANNELS):
                    continue
                if data[2:4] == b"\x00\x00":
                    continue
                with self._tx_lock:
                    if data[2:4] == self.envelope.session:
                        self.envelope.observe(data)
                        return
                    self.envelope.session = protocol.next_session(data[2:4])
                last_send = 0.0
        raise TimeoutError(f"outer session preconnect timed out for {self.robot_ip}")

    def _next_sequence(self) -> int:
        with self._tx_lock:
            current = self._sequence
            self._sequence = (self._sequence + 1) & 0xFFFF
            return current

    def _send(self, packet: bytes) -> None:
        with self._tx_lock:
            if self.socket is None:
                raise RuntimeError("App connection is not initialized")
            self.socket.sendto(packet, (self.robot_ip, protocol.ROBOT_CONTROL_PORT))

    def send_duss(
        self,
        sender: int,
        receiver: int,
        attr: int,
        cmdset: int,
        cmdid: int,
        payload: bytes = b"",
        *,
        flags: bytes | None = None,
    ) -> int:
        with self._tx_lock:
            if self.socket is None:
                raise RuntimeError("App connection is not initialized")
            sequence = self._next_sequence()
            duss = protocol.build_duss(sender, receiver, attr, cmdset, cmdid, payload, sequence)
            packet = self.envelope.wrap_direct(duss, flags or bytes((attr, 0)))
            self.socket.sendto(packet, (self.robot_ip, protocol.ROBOT_CONTROL_PORT))
            return sequence

    def send_control(self, payload: bytes = protocol.NEUTRAL_CONTROL) -> int:
        with self._tx_lock:
            if self.socket is None:
                raise RuntimeError("App connection is not initialized")
            sequence = self._next_sequence()
            duss = protocol.build_duss(
                protocol.HOST_MOBILE,
                protocol.HOST_HDVT_UAV,
                protocol.ATTR_NO_ACK,
                protocol.CMDSET_SPECIAL,
                protocol.CMD_SPECIAL_RM_CONTROL,
                payload,
                sequence,
            )
            packet = self.envelope.wrap_control(duss)
            self.socket.sendto(packet, (self.robot_ip, protocol.ROBOT_CONTROL_PORT))
            return sequence

    def set_control_payload(
        self,
        payload: bytes,
        *,
        lease_seconds: float | None = None,
        expected_generation: int | None = None,
    ) -> None:
        """Set the control-channel payload repeated by the receive loop."""

        if not payload:
            raise ValueError("control payload must not be empty")
        raw_payload = bytes(payload)
        is_neutral = raw_payload == protocol.NEUTRAL_CONTROL
        bounded_lease = (
            None
            if (is_neutral and lease_seconds is None)
            else _validate_motion_lease(lease_seconds)
        )
        with self._tx_lock:
            if expected_generation is not None and expected_generation != self._control_generation:
                raise RuntimeError("control authorization was revoked")
            self._control_payload = raw_payload
            self._control_deadline = (
                None if bounded_lease is None else time.monotonic() + bounded_lease
            )

    def set_periodic_duss(
        self,
        name: str,
        command: _PeriodicCommand | None,
        *,
        lease_seconds: float | None = None,
        on_expire: _PeriodicCommand | None = None,
        expected_generation: int | None = None,
    ) -> None:
        """Add, replace, or remove one DUSS command sent with every control tick."""

        if command is not None:
            bounded_lease = _validate_motion_lease(lease_seconds)
            if on_expire is None:
                raise ValueError(
                    "periodic DUSS commands require an explicit on_expire stop command"
                )
        else:
            bounded_lease = None
        with self._tx_lock:
            if expected_generation is not None and expected_generation != self._control_generation:
                raise RuntimeError("control authorization was revoked")
            previous = self._periodic_duss.get(name)
            if command is None:
                self._periodic_duss.pop(name, None)
                if previous is not None and previous[2] is not None:
                    self._queue_stop_obligation_locked(name, previous[2])
            else:
                assert bounded_lease is not None
                if previous is not None and previous[2] is not None and previous[2] != on_expire:
                    self._queue_stop_obligation_locked(name, previous[2])
                elif on_expire is not None and self._pending_stops.get(name) == on_expire:
                    self._pending_stops.pop(name, None)
                deadline = time.monotonic() + bounded_lease
                self._periodic_duss[name] = (command, deadline, on_expire)

    def configure_mode_keepalive(self, payload: bytes, *, send_sdk_ready: bool) -> None:
        """Configure the one-second App mode keepalive used by the active backend."""

        with self._state_lock:
            self._mode_keepalive = bytes(payload)
            self._send_sdk_ready = bool(send_sdk_ready)

    def _prepare_control_tick(
        self,
        now: float,
        *,
        consume_stops: bool,
        enforce_rx_fresh: bool,
    ) -> tuple[bytes, tuple[_PeriodicCommand, ...], tuple[tuple[str, _PeriodicCommand], ...]]:
        """Expire command leases and stale links, returning active commands and stop obligations."""

        with self._tx_lock:
            stale_rx = enforce_rx_fresh and not self.is_rx_fresh(now)
            if stale_rx or (self._control_deadline is not None and now >= self._control_deadline):
                self._control_payload = protocol.NEUTRAL_CONTROL
                self._control_deadline = None
            expired = [
                name
                for name, (_, deadline, _) in self._periodic_duss.items()
                if stale_rx or (deadline is not None and now >= deadline)
            ]
            for name in expired:
                _, _, on_expire = self._periodic_duss.pop(name)
                if on_expire is not None:
                    self._queue_stop_obligation_locked(name, on_expire)
            active = tuple(command for command, _, _ in self._periodic_duss.values())
            stops = tuple(self._pending_stops.items())
            if consume_stops:
                self._pending_stops.clear()
            return self._control_payload, active, stops

    def _control_tick_state(self, now: float) -> tuple[bytes, tuple[_PeriodicCommand, ...]]:
        """Expire command leases, emit any expiry zero commands once, and snapshot a 50 Hz tick."""

        control_payload, active, stops = self._prepare_control_tick(
            now,
            consume_stops=True,
            enforce_rx_fresh=False,
        )
        return control_payload, active + tuple(command for _, command in stops)

    def _run_control_tick(self, now: float | None = None) -> None:
        """Atomically snapshot leases and transmit control/periodic/stop packets under _tx_lock."""

        with self._tx_lock:
            if not self.connected or self.socket is None:
                return
            current_now = time.monotonic()
            tick_now = current_now if now is None else max(now, current_now)
            control_payload, active, stops = self._prepare_control_tick(
                tick_now,
                consume_stops=False,
                enforce_rx_fresh=True,
            )
            self.send_control(control_payload)
            for sender, receiver, attr, cmdset, cmdid, payload in active:
                self.send_duss(sender, receiver, attr, cmdset, cmdid, payload)
            for key, stop_cmd in stops:
                self.send_duss(*stop_cmd)
                if self._pending_stops.get(key) == stop_cmd:
                    self._pending_stops.pop(key, None)

    def wait_for_duss(
        self,
        sequence: int,
        *,
        cmdset: int | None = None,
        cmdid: int | None = None,
        ack: bool | None = None,
        sender: int | None = None,
        receiver: int | None = None,
        timeout: float = 1.0,
    ) -> protocol.DussFrame | None:
        """Wait for a matching received DUSS frame without losing an early response."""

        def matches(frame: protocol.DussFrame) -> bool:
            return (
                frame.sequence == (sequence & 0xFFFF)
                and (cmdset is None or frame.cmdset == cmdset)
                and (cmdid is None or frame.cmdid == cmdid)
                and (ack is None or bool(frame.attr & 0x80) is ack)
                and (sender is None or frame.sender == sender)
                and (receiver is None or frame.receiver == receiver)
            )

        deadline = time.monotonic() + max(0.0, timeout)
        with self._frame_condition:
            while True:
                for frame in reversed(self._recent_frames):
                    if matches(frame):
                        return frame
                remaining = deadline - time.monotonic()
                if remaining <= 0 or not self.connected:
                    return None
                self._frame_condition.wait(remaining)

    def _send_connection_setup(self) -> None:
        for (
            kind,
            sender,
            receiver,
            attr,
            cmdset,
            cmdid,
            payload_hex,
            flags_hex,
        ) in protocol.APP_CONNECTION_SETUP:
            payload = bytes.fromhex(payload_hex)
            if kind == "control":
                self.send_control(payload)
                time.sleep(0.02)
            else:
                self.send_duss(
                    sender,
                    receiver,
                    attr,
                    cmdset,
                    cmdid,
                    payload,
                    flags=bytes.fromhex(flags_hex),
                )
                time.sleep(0.006)

    def _receive_loop(self) -> None:
        next_control = time.monotonic()
        next_keepalive = time.monotonic()
        while not self._stop.is_set():
            sock = self.socket
            if sock is None:
                return
            try:
                readable, _, _ = select.select([sock], [], [], 0.005)
            except (OSError, ValueError) as exc:
                if not self._stop.is_set():
                    self._handle_link_lost(f"select failed: {exc}")
                return
            for ready in readable:
                try:
                    data, peer = ready.recvfrom(65535)
                except BlockingIOError:
                    continue
                except OSError as exc:
                    if not self._stop.is_set():
                        self._handle_link_lost(f"recv failed: {exc}")
                    return
                self._handle_packet(data, peer=peer)
            now = time.monotonic()
            if self._last_rx > 0 and now - self._last_rx >= self._rx_timeout:
                self._handle_link_lost("receive timeout")
                return
            if now >= next_control:
                try:
                    self._run_control_tick(now)
                except (OSError, RuntimeError) as exc:
                    if not self._stop.is_set():
                        self._handle_link_lost(f"control send failed: {exc}")
                    return
                next_control = now + 0.02
            if now >= next_keepalive and not self.suspend_idle_keepalive:
                with self._state_lock:
                    mode_keepalive = self._mode_keepalive
                    send_sdk_ready = self._send_sdk_ready
                try:
                    self.send_duss(
                        protocol.HOST_MOBILE,
                        protocol.HOST_HDVT_UAV,
                        protocol.ATTR_NO_ACK,
                        protocol.CMDSET_RM,
                        protocol.CMD_RM_SPECIAL_CONTROL,
                        mode_keepalive,
                    )
                    if send_sdk_ready:
                        self.send_duss(
                            protocol.HOST_MOBILE,
                            protocol.HOST_WIFI,
                            protocol.ATTR_NEED_ACK,
                            protocol.CMDSET_WIFI,
                            protocol.CMD_WIFI_AP_KEEPALIVE,
                        )
                except (OSError, RuntimeError) as exc:
                    if not self._stop.is_set():
                        self._handle_link_lost(f"keepalive send failed: {exc}")
                    return
                next_keepalive = now + 1.0

    def _handle_packet(self, data: bytes, *, peer: tuple[str, int] | None = None) -> None:
        if peer is not None:
            if self.robot_ip and peer[0] != self.robot_ip:
                return
            if peer[1] != protocol.ROBOT_CONTROL_PORT:
                return
        if not _is_valid_outer_header(data, allowed_channels=_SESSION_CHANNELS):
            return
        channel = data[6]
        with self._tx_lock:
            session = self.envelope.session
            if session == b"\x00\x00" or data[2:4] != session:
                return
            session_gen = self._session_generation
            is_video = protocol.is_video_packet(data, session)
            if is_video:
                self._last_rx = time.monotonic()
        if is_video:
            self._emit("video", data[20:], session_gen=session_gen)
            return
        # Restrict DUSS parsing strictly to the channel's declared payload span before refreshing RX (R4-CORE P1-5).
        if channel in (1, 4):
            duss_len = int.from_bytes(data[32:34], "little") if len(data) >= 34 else 0
            payload_span = data[34 : 34 + duss_len] if duss_len > 0 else b""
            expects_duss = duss_len > 0
        else:
            payload_span = data[20:] if len(data) > 20 else b""
            expects_duss = len(payload_span) > 0
        frames = [frame for frame in protocol.parse_duss_frames(payload_span) if frame.valid]
        if expects_duss and not frames:
            return
        rx_time = time.monotonic()
        with self._tx_lock:
            if self._session_generation != session_gen or data[2:4] != self.envelope.session:
                return
            self._last_rx = rx_time
            self.envelope.observe(data)
        for frame in frames:
            stamped = replace(frame, received_at=rx_time)
            with self._frame_condition:
                self._recent_frames.append(stamped)
                self._frame_condition.notify_all()
            product = updated_product(self.info.product, stamped)
            if product is not None:
                self.info = replace(self.info, product=product)
                self._emit("product", product, session_gen=session_gen)
            self._emit("duss", stamped, session_gen=session_gen)
            if (
                stamped.cmdset == protocol.CMDSET_VIRTUAL_BUS
                and stamped.cmdid == protocol.CMD_VBUS_DATA_ANALYSIS
                and len(stamped.payload) == 62
            ):
                self._battery = stamped.payload[10]
            elif (
                stamped.cmdset == protocol.CMDSET_RM
                and stamped.cmdid == protocol.CMD_RM_AUDIO_TO_APP
            ):
                self._emit("audio", stamped.payload, session_gen=session_gen)

    def get_battery(self) -> int | None:
        return self._battery

    @property
    def product(self) -> RobotProduct:
        return self.info.product

    def _log(self, message: str) -> None:
        if self.debug:
            print(f"[app] {message}")
