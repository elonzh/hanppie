from __future__ import annotations

import socket
import threading
import time
from typing import cast

import pytest

from hanppie import protocol
from hanppie.connection import AppConnection, open_udp
from hanppie.protocol import build_duss

__all__: list[str] = []


def _wrap_outer(session: bytes, duss: bytes, *, channel: int = 1) -> bytes:
    outer = bytearray(34) + bytearray(duss)
    total = len(outer)
    outer[0] = total & 0xFF
    outer[1] = 0x80 | ((total >> 8) & 0x0F)
    outer[2:4] = session
    outer[6] = channel
    outer[7] = protocol.xor_header(outer[:7])
    outer[32:34] = len(duss).to_bytes(2, "little")
    return bytes(outer)


class FakeSocket:
    def __init__(self, incoming: list[tuple[bytes, tuple[str, int]]] | None = None) -> None:
        self.incoming = list(incoming or [])
        self.sent: list[tuple[bytes, tuple[str, int]]] = []
        self.closed = False
        self.bound: tuple[str, int] | None = None
        self.timeout: float | None = None

    def sendto(self, payload: bytes, target: tuple[str, int]) -> None:
        self.sent.append((payload, target))

    def setsockopt(self, *_args: object) -> None:
        return None

    def bind(self, target: tuple[str, int]) -> None:
        self.bound = target

    def settimeout(self, timeout: float) -> None:
        self.timeout = timeout

    def setblocking(self, _blocking: bool) -> None:
        return None

    def recvfrom(self, _size: int) -> tuple[bytes, tuple[str, int]]:
        if not self.incoming:
            raise OSError("closed")
        return self.incoming.pop(0)

    def close(self) -> None:
        self.closed = True


def test_open_udp(monkeypatch: pytest.MonkeyPatch) -> None:
    fake = FakeSocket()
    monkeypatch.setattr("hanppie.connection.socket.socket", lambda *_args: fake)
    sock: object = open_udp("127.0.0.1", 12345, broadcast=True)
    assert sock is fake
    assert fake.bound == ("127.0.0.1", 12345)


def test_app_connection_builds_setup_and_dispatches_video_and_battery(
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    connection = AppConnection("192.0.2.10", "b6359877")
    fake_sock = FakeSocket()
    connection.socket = cast("socket.socket", fake_sock)
    monkeypatch.setattr("hanppie.connection.time.sleep", lambda _seconds: None)

    connection._send_connection_setup()
    assert len(fake_sock.sent) == 19
    assert connection._sequence == 10091

    videos: list[object] = []
    connection.on("video", videos.append)
    video = bytearray(24)
    video[0] = 24
    video[1] = 0x80
    video[2:4] = connection.envelope.session
    video[6] = 2
    video[7] = protocol.xor_header(video[:7])
    video[20:] = b"h264"
    connection._handle_packet(bytes(video))
    assert videos == [b"h264"]

    payload = bytearray(62)
    payload[10] = 76
    frame = build_duss(0x09, 0x02, 0x80, 0x48, 0x08, bytes(payload), 1)
    battery_events: list[object] = []
    connection.on("duss", battery_events.append)
    connection._handle_packet(_wrap_outer(connection.envelope.session, frame))
    assert connection.get_battery() == 76
    assert len(battery_events) == 1

    audio_events: list[object] = []
    connection.on("audio", audio_events.append)
    audio = build_duss(0x01, 0x02, 0x80, 0x3F, 0x1D, b"opus", 2)
    connection._handle_packet(_wrap_outer(connection.envelope.session, audio))
    assert audio_events == [b"opus"]

    # Spoofed peer IP, wrong port, invalid XOR header, or mismatched outer session must be dropped.
    before_rx = connection._last_rx
    connection._handle_packet(
        _wrap_outer(connection.envelope.session, audio),
        peer=("198.51.100.99", protocol.ROBOT_CONTROL_PORT),
    )
    connection._handle_packet(
        _wrap_outer(connection.envelope.session, audio), peer=("192.0.2.10", 20020)
    )
    bad_xor = bytearray(_wrap_outer(connection.envelope.session, audio))
    bad_xor[7] ^= 0xFF
    connection._handle_packet(bytes(bad_xor), peer=("192.0.2.10", protocol.ROBOT_CONTROL_PORT))
    connection._handle_packet(
        _wrap_outer(b"\x00\x00", audio), peer=("192.0.2.10", protocol.ROBOT_CONTROL_PORT)
    )
    connection._handle_packet(audio, peer=("192.0.2.10", protocol.ROBOT_CONTROL_PORT))
    assert audio_events == [b"opus"]
    assert connection._last_rx == before_rx


def test_app_connection_callbacks_initialize_and_close(monkeypatch: pytest.MonkeyPatch) -> None:
    connection = AppConnection("192.0.2.10", "b6359877")
    calls: list[object] = []
    control_socket = FakeSocket()

    class Thread:
        def __init__(self, **_kwargs: object) -> None:
            self.joined = False

        def start(self) -> None:
            calls.append("thread-start")

        def join(self, *, timeout: float) -> None:
            self.joined = timeout == 1
            calls.append("thread-join")

    callback = calls.append
    assert connection.on("event", callback) is callback
    connection._emit("event", 3)
    assert calls == [3]
    assert connection.off("event", callback)
    assert not connection.off("event", callback)
    connection.on("event", callback)
    assert connection.off("event")

    monkeypatch.setattr(
        connection, "_claim_appid", lambda timeout: calls.append(("claim", timeout))
    )
    monkeypatch.setattr(
        connection, "_open_outer_session", lambda timeout: calls.append(("outer", timeout))
    )
    monkeypatch.setattr(connection, "_send_connection_setup", lambda: calls.append("setup"))
    monkeypatch.setattr("hanppie.connection.open_udp", lambda *_args, **_kwargs: control_socket)
    monkeypatch.setattr("hanppie.connection.threading.Thread", Thread)
    monkeypatch.setattr("hanppie.connection.time.sleep", lambda _seconds: None)

    assert connection.initialize(timeout=2)
    assert connection.initialize(timeout=2)
    assert connection.connected
    connection.close()
    assert not connection.connected
    assert control_socket.closed
    with pytest.raises(RuntimeError, match="not initialized"):
        connection._send(b"packet")


def test_app_connection_waits_for_early_ack_and_expires_control_leases() -> None:
    connection = AppConnection("192.0.2.10", "b6359877")
    ack = build_duss(0x09, 0x02, 0xC0, 0x3F, 0x33, b"\x00", 123)
    connection._handle_packet(_wrap_outer(connection.envelope.session, ack))

    received = connection.wait_for_duss(
        123,
        cmdset=0x3F,
        cmdid=0x33,
        ack=True,
        sender=0x09,
        receiver=0x02,
        timeout=0,
    )
    assert received is not None
    assert received.payload == b"\x00"
    assert (
        connection.wait_for_duss(
            123,
            cmdset=0x3F,
            cmdid=0x33,
            ack=True,
            sender=0x01,
            receiver=0x02,
            timeout=0,
        )
        is None
    )

    tick_sock = FakeSocket()
    connection.socket = cast("socket.socket", tick_sock)
    connection.connected = True
    connection.set_control_payload(b"motion", lease_seconds=1)
    zero_cmd = (2, 4, 0, 4, 0x69, b"zero")
    connection.set_periodic_duss(
        "gimbal",
        (2, 4, 0, 4, 0x69, b"moving"),
        lease_seconds=1,
        on_expire=zero_cmd,
    )
    assert connection._control_deadline is not None
    deadline = connection._control_deadline
    connection._last_rx = deadline

    tick_sock.sent.clear()
    connection._run_control_tick(deadline - 0.1)
    active_frames = [
        f for raw, _ in tick_sock.sent for f in protocol.parse_duss_frames(raw) if f.valid
    ]
    assert any(f.payload == b"motion" for f in active_frames)
    assert any(f.cmdset == 4 and f.cmdid == 0x69 and f.payload == b"moving" for f in active_frames)

    tick_sock.sent.clear()
    connection._run_control_tick(deadline + 0.1)
    expired_frames = [
        f for raw, _ in tick_sock.sent for f in protocol.parse_duss_frames(raw) if f.valid
    ]
    assert any(f.payload == protocol.NEUTRAL_CONTROL for f in expired_frames)
    assert any(f.cmdset == 4 and f.cmdid == 0x69 and f.payload == b"zero" for f in expired_frames)
    assert not connection._pending_stops

    tick_sock.sent.clear()
    connection._run_control_tick(deadline + 0.2)
    after_frames = [
        f for raw, _ in tick_sock.sent for f in protocol.parse_duss_frames(raw) if f.valid
    ]
    assert not any(f.cmdset == 4 and f.cmdid == 0x69 for f in after_frames)

    # Public scheduling API must reject unbounded or unstopped mechanical leases.
    with pytest.raises(ValueError, match="lease_seconds"):
        connection.set_control_payload(b"motion", lease_seconds=None)
    with pytest.raises(ValueError, match="lease_seconds"):
        connection.set_control_payload(b"motion", lease_seconds=5.0)
    with pytest.raises(ValueError, match="on_expire"):
        connection.set_periodic_duss("gimbal", (2, 4, 0, 4, 0x69, b"moving"), lease_seconds=0.5)


def test_open_outer_session_raises_on_timeout(monkeypatch: pytest.MonkeyPatch) -> None:
    connection = AppConnection("192.0.2.10", "b6359877")
    connection.socket = cast("socket.socket", FakeSocket())
    monkeypatch.setattr("hanppie.connection.select.select", lambda *_args: ([], [], []))
    with pytest.raises(TimeoutError, match="preconnect timed out"):
        connection._open_outer_session(timeout=0.02)


def test_pinned_ip_ignores_unrelated_broadcast_and_periodic_on_expire_emits_zero(
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    # Build a valid broadcast frame from an unrelated robot IP.
    raw = bytearray(24)
    raw[0:2] = b"\x5a\x5b"
    raw[6:10] = bytes((198, 51, 100, 77))
    raw[10:16] = bytes((1, 2, 3, 4, 5, 6))
    raw[16:24] = b"b6359877"
    key = 7
    encoded = bytearray()
    for b in raw:
        encoded.append(b ^ key)
        key = ((key + 7) ^ 178) & 0xFF

    fake_sock = FakeSocket([(bytes(encoded), ("198.51.100.77", 40927))])
    monkeypatch.setattr("hanppie.connection.open_udp", lambda *_a, **_k: fake_sock)
    monkeypatch.setattr(
        "hanppie.connection.select.select",
        lambda socks, *_a: (socks if fake_sock.incoming else [], [], []),
    )

    connection = AppConnection("192.0.2.10", "b6359877")
    connection._claim_appid(timeout=0.05)
    # Unrelated broadcast from 198.51.100.77 must be ignored; pinned IP and empty MAC stay intact.
    assert connection.robot_ip == "192.0.2.10"
    assert connection.info.state == "reconnect"
    assert connection.info.mac == ""

    # Expiry stop command must be emitted once when a periodic lease expires.
    tick_sock = FakeSocket()
    connection.socket = cast("socket.socket", tick_sock)
    connection.connected = True
    zero_cmd = (2, 4, 0, 4, 0x69, b"zero")
    connection.set_periodic_duss(
        "gimbal",
        (2, 4, 0, 4, 0x69, b"moving"),
        lease_seconds=0.2,
        on_expire=zero_cmd,
    )
    deadline = connection._periodic_duss["gimbal"][1]
    assert deadline is not None
    connection._last_rx = deadline
    connection._run_control_tick(deadline + 0.01)
    first_frames = [
        f for raw, _ in tick_sock.sent for f in protocol.parse_duss_frames(raw) if f.valid
    ]
    assert any(f.cmdset == 4 and f.cmdid == 0x69 and f.payload == b"zero" for f in first_frames)
    assert not connection._pending_stops

    tick_sock.sent.clear()
    connection._run_control_tick(deadline + 0.05)
    after_frames = [
        f for raw, _ in tick_sock.sent for f in protocol.parse_duss_frames(raw) if f.valid
    ]
    assert not any(f.cmdset == 4 and f.cmdid == 0x69 for f in after_frames)


def test_blocking_user_callback_does_not_deadlock_ack_delivery() -> None:
    connection = AppConnection("192.0.2.10", "b6359877")
    connection.connected = True
    connection._callback_thread = threading.Thread(
        target=connection._callback_loop, name="test-cb", daemon=True
    )
    connection._callback_thread.start()
    callback_started = threading.Event()
    release_callback = threading.Event()

    def slow_listener(_frame: object) -> None:
        callback_started.set()
        release_callback.wait(timeout=2.0)

    connection.on("duss", slow_listener)
    try:
        first = build_duss(0x09, 0x02, 0x80, 0x3F, 0x12, b"\x01", 10)
        second_ack = build_duss(0x09, 0x02, 0xC0, 0x3F, 0x33, b"\x00", 11)
        connection._handle_packet(_wrap_outer(connection.envelope.session, first))
        assert callback_started.wait(timeout=1.0)
        # While slow_listener is blocked on the callback thread, _handle_packet can still deliver ACKs.
        connection._handle_packet(_wrap_outer(connection.envelope.session, second_ack))
        ack = connection.wait_for_duss(11, cmdset=0x3F, cmdid=0x33, ack=True, timeout=0.5)
        assert ack is not None
    finally:
        release_callback.set()
        connection.close()


def test_rx_timeout_disconnects_sends_failsafe_zeroes_and_wakes_waiters(
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    connection = AppConnection("192.0.2.10", "b6359877", rx_timeout=0.05)
    fake_sock = FakeSocket()
    connection.socket = cast("socket.socket", fake_sock)
    connection.connected = True
    connection._last_rx = time.monotonic() - 1.0
    zero_cmd = (2, 4, 0, 4, 0x69, b"zero")
    connection.set_control_payload(b"motion", lease_seconds=0.5)
    connection.set_periodic_duss(
        "gimbal", (2, 4, 0, 4, 0x69, b"moving"), lease_seconds=0.5, on_expire=zero_cmd
    )
    sync_disconnected: list[str] = []
    connection._add_sync_disconnect_hook(sync_disconnected.append)
    disconnected: list[object] = []
    connection.on("disconnected", disconnected.append)
    monkeypatch.setattr("hanppie.connection.select.select", lambda *_args: ([], [], []))

    connection._receive_loop()
    assert not connection.connected
    assert fake_sock.closed
    assert len(fake_sock.sent) >= 2  # neutral control + gimbal zero sent before socket close
    assert sync_disconnected == ["receive timeout"]
    assert disconnected
    assert connection.wait_for_duss(99, timeout=1.0) is None


def test_expired_stop_obligation_survives_first_send_failure_and_truncated_outer_is_dropped() -> (
    None
):
    connection = AppConnection("192.0.2.10", "b6359877")
    fail_first = True

    class FlakySocket(FakeSocket):
        def sendto(self, payload: bytes, target: tuple[str, int]) -> None:
            nonlocal fail_first
            if fail_first:
                fail_first = False
                raise OSError("transient send error")
            super().sendto(payload, target)

    sock = FlakySocket()
    connection.socket = cast("socket.socket", sock)
    connection.connected = True
    connection._last_rx = time.monotonic()

    zero_cmd = (2, 4, 0, 4, 0x69, b"zero")
    connection.set_periodic_duss(
        "gimbal",
        (2, 4, 0, 4, 0x69, b"moving"),
        lease_seconds=0.1,
        on_expire=zero_cmd,
    )
    deadline = connection._periodic_duss["gimbal"][1]
    assert deadline is not None

    # First control tick fails on send_control BEFORE sending the expired gimbal stop.
    with pytest.raises(OSError, match="transient send error"):
        connection._run_control_tick(deadline + 0.01)

    # Link-loss cleanup must STILL transmit the preserved expired stop obligation (R3-CORE P1-1).
    connection._handle_link_lost("control send failed")
    sent_frames = [f for raw, _ in sock.sent for f in protocol.parse_duss_frames(raw) if f.valid]
    assert any(f.cmdset == 4 and f.cmdid == 0x69 and f.payload == b"zero" for f in sent_frames)

    # Truncated outer packet (declared length > actual bytes) or payload-less garbage must NOT refresh _last_rx (R3-CORE P1-5).
    fresh = AppConnection("192.0.2.10", "b6359877")
    fresh._last_rx = 123.0
    truncated = bytearray(20)
    truncated[0] = 40
    truncated[1] = 0x80
    truncated[2:4] = fresh.envelope.session
    truncated[6] = 5
    truncated[7] = protocol.xor_header(truncated[:7])
    fresh._handle_packet(bytes(truncated), peer=("192.0.2.10", protocol.ROBOT_CONTROL_PORT))
    assert fresh._last_rx == 123.0

    bad_payload_direct = bytearray(33)
    bad_payload_direct[0] = 33
    bad_payload_direct[1] = 0x80
    bad_payload_direct[2:4] = fresh.envelope.session
    bad_payload_direct[6] = 5
    bad_payload_direct[7] = protocol.xor_header(bad_payload_direct[:7])
    fresh._handle_packet(
        bytes(bad_payload_direct), peer=("192.0.2.10", protocol.ROBOT_CONTROL_PORT)
    )
    assert fresh._last_rx == 123.0


def test_unidirectional_rx_staleness_zeroes_control_tick() -> None:
    connection = AppConnection("192.0.2.10", "b6359877", rx_timeout=5.0)
    sock = FakeSocket()
    connection.socket = cast("socket.socket", sock)
    connection.connected = True
    now = time.monotonic()
    connection._last_rx = now - 0.6  # > 0.5s freshness threshold, < 5.0s hard timeout
    zero_cmd = (2, 4, 0, 4, 0x69, b"zero")
    connection.set_control_payload(b"motion", lease_seconds=0.5)
    connection.set_periodic_duss(
        "gimbal",
        (2, 4, 0, 4, 0x69, b"moving"),
        lease_seconds=0.5,
        on_expire=zero_cmd,
    )
    connection._run_control_tick(now)
    sent_frames = [f for raw, _ in sock.sent for f in protocol.parse_duss_frames(raw) if f.valid]
    assert any(f.payload == protocol.NEUTRAL_CONTROL for f in sent_frames)
    assert any(f.cmdset == 4 and f.cmdid == 0x69 and f.payload == b"zero" for f in sent_frames)
    assert not any(f.payload == b"moving" for f in sent_frames)
