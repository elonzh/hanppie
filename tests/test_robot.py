from __future__ import annotations

import socket
import struct
import threading
from collections.abc import Callable, Sequence
from dataclasses import replace
from typing import cast

import pytest

from hanppie import protocol
from hanppie.connection import AppConnection, AppConnectionInfo
from hanppie.robot import (
    Robot,
    _SetupEntry,
    _SetupEntryWithFlags,
    build_chassis_control_payload,
    build_gimbal_speed_payload,
    build_led_payload,
    decode_gimbal,
)

__all__: list[str] = []


class FakeConnection(AppConnection):
    def __init__(self, *, return_code: int = 0) -> None:
        super().__init__("192.0.2.10", "b6359877")
        self.connected = True
        self.socket = cast("socket.socket", object())
        self.info = AppConnectionInfo(self.robot_ip, "b6359877", "idle")
        self.return_code = return_code
        self.sequence = 100
        self._tx_lock = threading.RLock()
        self._control_generation = 0
        self.fail_ack = False
        self.fail_next_send = False
        self.rx_fresh = True
        self.controls: list[tuple[bytes, float | None]] = []
        self.periodic: list[tuple[str, object, float | None]] = []
        self.periodic_on_expire: list[tuple[str, object]] = []
        self.stop_obligations: list[tuple[str, object]] = []
        self.keepalives: list[tuple[bytes, bool]] = []
        self.duss: list[tuple[object, ...]] = []
        self._sync_hooks: list[Callable[[str], None]] = []

    def is_rx_fresh(self, now: float | None = None) -> bool:
        del now
        return self.connected and self.rx_fresh

    def _add_sync_disconnect_hook(self, hook: Callable[[str], None]) -> None:
        self._sync_hooks.append(hook)

    def register_stop_obligation(
        self,
        name: str,
        stop_command: tuple[int, int, int, int, int, bytes],
        *,
        expected_generation: int | None = None,
    ) -> None:
        if expected_generation is not None and expected_generation != self.control_generation:
            raise RuntimeError("control authorization was revoked")
        self.stop_obligations.append((name, stop_command))

    def stop_periodic_duss(
        self,
        name: str,
        stop_command: tuple[int, int, int, int, int, bytes],
    ) -> None:
        self.periodic.append((name, None, None))
        self.periodic_on_expire.append((name, stop_command))
        if self.connected and self.socket is not None:
            try:
                self.send_duss(*stop_command)
            except (OSError, RuntimeError):
                pass

    def revoke_control_and_stop(
        self,
        extra_stops: Sequence[tuple[int, int, int, int, int, bytes]] = (),
    ) -> int:
        with self._tx_lock:
            self._control_generation += 1
            self.controls.append((protocol.NEUTRAL_CONTROL, None))
            self.periodic.append(("revoked", None, None))
            for sender, receiver, attr, cmdset, cmdid, payload in extra_stops:
                self.send_duss(sender, receiver, attr, cmdset, cmdid, payload)
            return self.control_generation

    def set_control_payload(
        self,
        payload: bytes,
        *,
        lease_seconds: float | None = None,
        expected_generation: int | None = None,
    ) -> None:
        if expected_generation is not None and expected_generation != self.control_generation:
            raise RuntimeError("control authorization was revoked")
        self.controls.append((payload, lease_seconds))

    def set_periodic_duss(
        self,
        name: str,
        command: tuple[int, int, int, int, int, bytes] | None,
        *,
        lease_seconds: float | None = None,
        on_expire: tuple[int, int, int, int, int, bytes] | None = None,
        expected_generation: int | None = None,
    ) -> None:
        if expected_generation is not None and expected_generation != self.control_generation:
            raise RuntimeError("control authorization was revoked")
        self.periodic.append((name, command, lease_seconds))
        self.periodic_on_expire.append((name, on_expire))

    def configure_mode_keepalive(self, payload: bytes, *, send_sdk_ready: bool) -> None:
        self.keepalives.append((payload, send_sdk_ready))

    def send_control(self, payload: bytes = protocol.NEUTRAL_CONTROL) -> int:
        self.controls.append((payload, None))
        self.sequence += 1
        return self.sequence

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
        if self.fail_next_send:
            self.fail_next_send = False
            raise OSError("send failed")
        self.duss.append((sender, receiver, attr, cmdset, cmdid, payload, flags))
        self.sequence += 1
        return self.sequence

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
        del ack, timeout
        if self.fail_ack:
            return None
        return protocol.DussFrame(
            0,
            sender if sender is not None else 0x09,
            receiver if receiver is not None else 0x02,
            sequence,
            0xC0,
            cmdset if cmdset is not None else 0,
            cmdid if cmdid is not None else 0,
            bytes((self.return_code,)),
            True,
        )

    def close(self) -> None:
        self.connected = False


def make_robot(*, return_code: int = 0) -> tuple[Robot, FakeConnection]:
    robot = Robot(robot_ip="192.0.2.10", appid="b6359877")
    connection = FakeConnection(return_code=return_code)
    robot.connection = connection
    robot.base = connection
    return robot, connection


def test_direct_payload_builders_are_bounded_and_deterministic() -> None:
    neutral = build_chassis_control_payload(0, 0, 0)
    assert len(neutral) == 14
    assert neutral == bytes.fromhex("00042000010800000200040c0004")
    assert build_chassis_control_payload(99, -99, 999) == build_chassis_control_payload(1, -1, 150)

    assert build_gimbal_speed_payload(120, 0) == bytes.fromhex("080500fc0000")
    assert build_gimbal_speed_payload(-999, 999) == bytes.fromhex("0805ff0300fc")

    led = build_led_payload(0x3F, red=300, green=-1, blue=7, effect="flash")
    component, mask, mode, red, green, blue, count, on_ms, off_ms = struct.unpack("<IHBBBBBHH", led)
    assert (component, mask, mode) == (0x3F, 0xFF, 0x73)
    assert (red, green, blue, count, on_ms, off_ms) == (255, 0, 7, 0, 250, 250)
    with pytest.raises(ValueError, match="effect"):
        build_led_payload(1, red=0, green=0, blue=0, effect="rainbow")


def test_direct_robot_requires_arm_and_uses_command_leases(
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    robot, connection = make_robot()
    monkeypatch.setattr("hanppie.robot.time.sleep", lambda _seconds: None)

    with pytest.raises(RuntimeError, match="arm"):
        robot.chassis.drive_speed(x=0.1)

    setup_sequences = robot.enter_control_mode()
    assert setup_sequences
    assert robot.control_mode
    assert not robot.armed
    assert connection.keepalives[0] == (bytes.fromhex("0b0300"), False)
    # Captured App vectors: remove message 10, then subscribe to one UID at 10 Hz.
    assert [(item[4], item[5]) for item in connection.duss if item[3] == 0x48] == [
        (4, bytes.fromhex("00020a")),
        (3, bytes.fromhex("020a000001973c9bf7090002000a00")),
    ]

    robot.arm()
    robot.chassis.drive_speed(x=0.1, lease_seconds=0.25)
    robot.gimbal.drive_speed(yaw_speed=15, lease_seconds=0.2)
    assert connection.controls[-1][1] == 0.25
    assert connection.periodic[-1][2] == 0.2

    robot.disarm()
    assert not robot.armed
    assert connection.controls[-1] == (protocol.NEUTRAL_CONTROL, None)
    assert connection.periodic[-1][1] is None


def test_direct_request_requires_success_ack() -> None:
    robot, connection = make_robot()
    ack = robot.set_led(red=1, green=2, blue=3)
    assert ack.accepted
    assert connection.duss[-1][3:5] == (0x3F, 0x33)

    vol_ack = robot.set_speaker_volume(50)
    assert vol_ack.accepted
    assert connection.duss[-1][3:5] == (0x3F, 0x1B)
    assert connection.duss[-1][5] == b"\x32"

    rejected, _ = make_robot(return_code=5)
    with pytest.raises(RuntimeError, match="rejected with 5"):
        rejected.play_sound(0x107)


def test_direct_robot_decodes_native_telemetry() -> None:
    robot, _ = make_robot()
    odometry = bytearray(62)
    odometry[10] = 83
    struct.pack_into("<f", odometry, 12, 12.5)
    for index, offset in enumerate(range(26, 62, 4)):
        struct.pack_into("<f", odometry, offset, index + 0.25)
    robot._handle_duss(protocol.DussFrame(0, 9, 2, 7, 0x80, 0x48, 0x08, bytes(odometry), True))

    assert robot.odometry is not None
    assert robot.odometry.battery_percent == 83
    assert robot.odometry.x == pytest.approx(0.25)
    assert robot.odometry.y == pytest.approx(1.25)
    assert robot.odometry.raw_motion_values == pytest.approx((2.25, 3.25, 4.25))

    gimbal = b"\x00\x0a" + struct.pack("<hhhhB", 10, -20, 30, -40, 3)
    robot._handle_duss(protocol.DussFrame(0, 9, 2, 8, 0x80, 0x48, 0x08, gimbal, True))
    assert robot.gimbal_telemetry is not None
    assert robot.gimbal_telemetry.values == (10, -20, 30, -40)
    assert robot.gimbal_telemetry.flag == 3


def test_gimbal_wire_angles_and_invalid_envelopes() -> None:
    # Independent signed 0.1-degree values, including yaw beyond +/-180 degrees.
    payload = bytes.fromhex("000ae2046fff0af7850085")
    frame = protocol.DussFrame(24, 9, 2, 8, 0, 0x48, 8, payload, True)
    result = decode_gimbal(frame)
    assert result is not None
    assert result.ground_yaw_degrees == 125.0
    assert result.ground_pitch_degrees == -14.5
    assert result.yaw_degrees == -229.4
    assert result.pitch_degrees == 13.3
    assert result.flag == 0x85  # Preserve reserved bits; do not interpret them as completion.
    for length in range(len(payload)):
        assert decode_gimbal(replace(frame, payload=payload[:length])) is None
    for invalid in (
        replace(frame, valid=False),
        replace(frame, cmdset=0x3F),
        replace(frame, cmdid=4),
        replace(frame, payload=b"\x01" + payload[1:]),
        replace(frame, payload=b"\x00\x09" + payload[2:]),
        replace(frame, payload=payload + b"\x00"),
    ):
        assert decode_gimbal(invalid) is None


def test_motion_leases_are_capped_and_wheels_and_gimbal_zero_on_expiry_and_disarm(
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    robot, connection = make_robot()
    monkeypatch.setattr("hanppie.robot.time.sleep", lambda _seconds: None)
    robot.enter_control_mode()
    robot.arm()

    for bad_lease in (0.0, -0.5, float("nan"), float("inf"), 5.0):
        with pytest.raises(ValueError, match="lease_seconds"):
            robot.chassis.drive_speed(x=0.1, lease_seconds=bad_lease)
        with pytest.raises(ValueError, match="lease_seconds"):
            robot.chassis.drive_wheels(100, 100, 100, 100, lease_seconds=bad_lease)
        with pytest.raises(ValueError, match="lease_seconds"):
            robot.gimbal.drive_speed(yaw_speed=10, lease_seconds=bad_lease)

    robot.chassis.drive_wheels(150, 150, 150, 150, lease_seconds=0.3)
    assert connection.periodic[-1][0] == "chassis-wheels"
    assert connection.periodic[-1][2] == 0.3
    assert connection.periodic_on_expire[-1][0] == "chassis-wheels"
    assert connection.periodic_on_expire[-1][1] is not None

    robot.gimbal.drive_speed(yaw_speed=20, lease_seconds=0.25)
    assert connection.periodic_on_expire[-1][0] == "gimbal-speed"
    assert connection.periodic_on_expire[-1][1] is not None

    robot.disarm()
    assert not robot.armed
    # Disarm must explicitly send zero wheels AND zero gimbal speed.
    zero_wheels = [
        item
        for item in connection.duss
        if item[3] == protocol.CMDSET_RM
        and item[4] == protocol.CMD_RM_WHEEL_SPEED_SET
        and item[5] == struct.pack("<hhhh", 0, 0, 0, 0)
    ]
    zero_gimbal = [
        item
        for item in connection.duss
        if item[3] == protocol.CMDSET_GIMBAL
        and item[4] == protocol.CMD_GIMBAL_ROTATE_SPEED
        and item[5] == build_gimbal_speed_payload(0, 0)
    ]
    assert zero_wheels
    assert zero_gimbal


def test_non_finite_velocity_rejected_and_stops_motion(monkeypatch: pytest.MonkeyPatch) -> None:
    robot, connection = make_robot()
    monkeypatch.setattr("hanppie.robot.time.sleep", lambda _seconds: None)
    robot.enter_control_mode()
    robot.arm()

    for bad in (float("nan"), float("inf"), float("-inf")):
        with pytest.raises(ValueError, match="finite"):
            build_chassis_control_payload(bad, 0.0, 0.0)
        with pytest.raises(ValueError, match="finite"):
            build_gimbal_speed_payload(bad, 0.0)

    robot.chassis.drive_speed(x=0.3, lease_seconds=0.25)
    with pytest.raises(ValueError, match="finite"):
        robot.chassis.drive_speed(x=float("nan"), lease_seconds=0.25)
    assert connection.controls[-1][0] == protocol.NEUTRAL_CONTROL

    robot.gimbal.drive_speed(yaw_speed=20.0, lease_seconds=0.25)
    with pytest.raises(ValueError, match="finite"):
        robot.gimbal.drive_speed(yaw_speed=float("nan"), lease_seconds=0.25)
    assert connection.periodic[-1] == ("gimbal-speed", None, None)


def test_drive_wheels_registers_lease_before_ack_and_sync_disconnect_disarms(
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    robot, connection = make_robot()
    monkeypatch.setattr("hanppie.robot.time.sleep", lambda _seconds: None)
    robot.enter_control_mode()
    robot.arm()

    # Even if the ACK times out, expiry zeroing must already be registered before sending.
    connection.fail_ack = True
    with pytest.raises(TimeoutError):
        robot.chassis.drive_wheels(120, 120, 120, 120, lease_seconds=0.2, timeout=0.01)
    assert connection.periodic[-1][0] == "chassis-wheels"
    assert connection.periodic_on_expire[-1][1] is not None

    # Synchronous disconnect on real AppConnection immediately revokes armed/control_mode.
    real_robot = Robot(robot_ip="192.0.2.10", appid="b6359877")
    real_robot.connection.connected = True
    real_robot._control_mode = True
    real_robot._armed = True
    real_robot.connection._handle_link_lost("receive timeout")
    assert not real_robot.armed
    assert not real_robot.control_mode
    assert not real_robot.connected


def test_wave8_python_safety_invariants(monkeypatch: pytest.MonkeyPatch) -> None:
    robot, connection = make_robot()
    monkeypatch.setattr("hanppie.robot.time.sleep", lambda _seconds: None)
    robot.enter_control_mode()
    robot.arm()

    # 1. First wheel send failure must NOT install periodic non-zero re-send (R3-CORE P1-2).
    connection.fail_next_send = True
    with pytest.raises(OSError, match="send failed"):
        robot.chassis.drive_wheels(150, 150, 150, 150, lease_seconds=0.3)
    assert connection.periodic[-1] == ("chassis-wheels", None, None)
    assert connection.stop_obligations[-1][0] == "chassis-wheels"

    # 2. Stale receive freshness blocks motion admission immediately (R3-CORE P1-11).
    connection.rx_fresh = False
    with pytest.raises(RuntimeError, match="freshness"):
        robot.chassis.drive_speed(x=0.2, lease_seconds=0.2)
    connection.rx_fresh = True

    # 3. exit_control_mode closes admission BEFORE sending exit teardown frames (R3-CORE P1-3).
    arm_error_during_exit: list[Exception] = []
    original_send_setup = robot._send_setup

    def intercept_exit(
        entries: Sequence[_SetupEntry | _SetupEntryWithFlags],
        *,
        include_flags: bool,
        expected_mode_generation: int | None = None,
    ) -> list[int]:
        try:
            robot.arm()
        except Exception as exc:
            arm_error_during_exit.append(exc)
        return original_send_setup(
            entries,
            include_flags=include_flags,
            expected_mode_generation=expected_mode_generation,
        )

    monkeypatch.setattr(robot, "_send_setup", intercept_exit)
    robot.exit_control_mode()
    assert not robot.control_mode
    assert not robot.armed
    assert arm_error_during_exit and "enter_control_mode()" in str(arm_error_during_exit[0])


def test_superseded_enter_control_mode_preserves_newer_remote_keepalive(
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    robot, connection = make_robot()
    monkeypatch.setattr("hanppie.robot.time.sleep", lambda _seconds: None)
    original_send_setup = robot._send_setup

    entry_a_paused = threading.Event()
    release_entry_a = threading.Event()
    entry_b_paused = threading.Event()
    release_entry_b = threading.Event()
    call_count = 0
    call_lock = threading.Lock()

    def paused_send_setup(
        entries: Sequence[
            tuple[str, int, int, int, int, int, bytes]
            | tuple[str, int, int, int, int, int, bytes, bytes]
        ],
        *,
        include_flags: bool,
        expected_mode_generation: int | None = None,
    ) -> list[int]:
        nonlocal call_count
        if include_flags:
            with call_lock:
                call_count += 1
                current = call_count
            if current == 1:
                entry_a_paused.set()
                assert release_entry_a.wait(timeout=2.0)
            elif current == 2:
                entry_b_paused.set()
                assert release_entry_b.wait(timeout=2.0)
        return original_send_setup(
            entries,
            include_flags=include_flags,
            expected_mode_generation=expected_mode_generation,
        )

    monkeypatch.setattr(robot, "_send_setup", paused_send_setup)

    entry_a_errors: list[BaseException] = []
    entry_b_errors: list[BaseException] = []

    thread_a = threading.Thread(
        target=lambda: _run_catching(robot.enter_control_mode, entry_a_errors)
    )
    thread_a.start()
    assert entry_a_paused.wait(timeout=2.0)

    # Exit supersedes A and restores NORMAL, then B starts and installs REMOTE.
    robot.exit_control_mode()
    assert connection.keepalives[-1] == (bytes.fromhex(protocol.MODE_NORMAL), True)

    thread_b = threading.Thread(
        target=lambda: _run_catching(robot.enter_control_mode, entry_b_errors)
    )
    thread_b.start()
    assert entry_b_paused.wait(timeout=2.0)
    assert connection.keepalives[-1] == (bytes.fromhex(protocol.MODE_REMOTE), False)

    # Resume A: it must fail with supersession WITHOUT clobbering B's REMOTE keepalive.
    release_entry_a.set()
    thread_a.join(timeout=2.0)
    assert not thread_a.is_alive()
    assert len(entry_a_errors) == 1
    assert "superseded" in str(entry_a_errors[0])
    assert connection.keepalives[-1] == (bytes.fromhex(protocol.MODE_REMOTE), False)

    # Resume B: B succeeds with control_mode=True and REMOTE keepalive intact.
    release_entry_b.set()
    thread_b.join(timeout=2.0)
    assert not thread_b.is_alive()
    assert not entry_b_errors
    assert robot.control_mode
    assert connection.keepalives[-1] == (bytes.fromhex(protocol.MODE_REMOTE), False)

    # Isolated failure (not superseded) must still restore NORMAL keepalive.
    robot.exit_control_mode()
    connection.fail_next_send = True
    monkeypatch.setattr(robot, "_send_setup", original_send_setup)
    with pytest.raises(OSError, match="send failed"):
        robot.enter_control_mode()
    assert not robot.control_mode
    assert connection.keepalives[-1] == (bytes.fromhex(protocol.MODE_NORMAL), True)


def _run_catching(fn: Callable[[], object], errors: list[BaseException]) -> None:
    try:
        fn()
    except BaseException as exc:
        errors.append(exc)
