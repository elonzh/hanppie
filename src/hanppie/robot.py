"""RoboMaster robot control over the App UDP protocol session."""

from __future__ import annotations

import math
import struct
import threading
import time
from collections.abc import Sequence
from dataclasses import dataclass

from . import protocol
from .connection import MAX_MOTION_LEASE_SECONDS, AppConnection, AppConnectionInfo
from .media.audio import Audio
from .media.camera import Camera

__all__ = [
    "LED_ARMOR_ALL_MASK",
    "LED_SUBCOMPONENT_ALL",
    "LED_SUBCOMPONENT_BOTTOM",
    "LED_SUBCOMPONENT_TOP",
    "MAX_MOTION_LEASE_SECONDS",
    "Chassis",
    "Gimbal",
    "GimbalTelemetry",
    "Odometry",
    "Robot",
    "RobotAck",
    "build_chassis_control_payload",
    "build_gimbal_speed_payload",
    "build_led_payload",
    "decode_gimbal",
    "decode_odometry",
]

_ZERO_WHEEL_PAYLOAD = struct.pack("<hhhh", 0, 0, 0, 0)
_ZERO_WHEEL_CMD = (
    protocol.HOST_MOBILE,
    protocol.HOST_CHASSIS_CAN,
    protocol.ATTR_NEED_ACK,
    protocol.CMDSET_RM,
    protocol.CMD_RM_WHEEL_SPEED_SET,
    _ZERO_WHEEL_PAYLOAD,
)
_SetupEntry = tuple[str, int, int, int, int, int, bytes]
_SetupEntryWithFlags = tuple[str, int, int, int, int, int, bytes, bytes]


def _validate_motion_lease(lease_seconds: float) -> float:
    if not isinstance(lease_seconds, int | float) or isinstance(lease_seconds, bool):
        raise ValueError("lease_seconds must be a positive finite number")
    value = float(lease_seconds)
    if not math.isfinite(value) or value <= 0 or value > MAX_MOTION_LEASE_SECONDS:
        raise ValueError(f"lease_seconds must be finite and within (0, {MAX_MOTION_LEASE_SECONDS}]")
    return value


def _require_finite_float(name: str, value: float) -> float:
    if not isinstance(value, int | float) or isinstance(value, bool):
        raise ValueError(f"{name} must be a finite number")
    numeric = float(value)
    if not math.isfinite(numeric):
        raise ValueError(f"{name} must be finite, got {value!r}")
    return numeric


_PAIR_HASH_1 = b"ba7dc15a96c84f408e436c7bca716ae67b2188f68100b217"
_PAIR_HASH_2 = b"ca01dd0a449f4c8f844008cc9aa9140e56b47e09372be5b2"

# Fixed App subscription, corroborated by the macOS SubscribeManager and SDK.
# See docs/architecture/robomaster.md, macOS client analysis; preserve the captured bytes.
_GIMBAL_SUBSCRIPTION_ID = 0x0A
_GIMBAL_SUBSCRIPTION_UID = 0x00020009F79B3C97
_GIMBAL_SUBSCRIPTION_HZ = 10
_GIMBAL_SUBSCRIPTION_REMOVE = bytes((0, 2, _GIMBAL_SUBSCRIPTION_ID))
_GIMBAL_SUBSCRIPTION_ADD = struct.pack(
    "<BBBBBQH",
    2,
    _GIMBAL_SUBSCRIPTION_ID,
    0,
    0,
    1,
    _GIMBAL_SUBSCRIPTION_UID,
    _GIMBAL_SUBSCRIPTION_HZ,
)

LED_ARMOR_ALL_MASK = 0xFF
LED_SUBCOMPONENT_ALL = 0x3F
LED_SUBCOMPONENT_TOP = 0x30
LED_SUBCOMPONENT_BOTTOM = 0x0F

# Protocol facts recovered from Windows RoboMaster App traffic. These entries
# continue after APP_CONNECTION_SETUP and deliberately regenerate the active
# session, tick, DUSS sequence and CRC rather than replaying captured packets.
_DIRECT_MODE_SETUP = (
    (
        "direct",
        protocol.HOST_MOBILE,
        protocol.HOST_HDVT_UAV,
        protocol.ATTR_NO_ACK,
        protocol.CMDSET_RM,
        protocol.CMD_RM_SPECIAL_CONTROL,
        bytes.fromhex(protocol.MODE_REMOTE),
        b"\x00\x00",
    ),
    (
        "direct",
        protocol.HOST_MOBILE,
        protocol.HOST_HDVT_UAV,
        protocol.ATTR_NEED_ACK,
        protocol.CMDSET_RM,
        protocol.CMD_RM_SAVE_PREF,
        b"\x01\x05\x00",
        b"\x00\x00",
    ),
    (
        "direct",
        protocol.HOST_MOBILE,
        protocol.HOST_CHASSIS_CAN,
        protocol.ATTR_NEED_ACK,
        protocol.CMDSET_RM,
        protocol.CMD_RM_WORK_MODE_SET,
        b"\x00",
        b"\x00\x00",
    ),
    (
        "direct",
        protocol.HOST_MOBILE,
        protocol.HOST_SYSTEM,
        protocol.ATTR_NEED_ACK,
        protocol.CMDSET_COMMON,
        protocol.CMD_GET_DEVICE_VERSION,
        b"",
        b"\x40\x00",
    ),
    (
        "direct",
        protocol.HOST_MOBILE,
        protocol.HOST_CHASSIS,
        protocol.ATTR_NEED_ACK,
        protocol.CMDSET_RM,
        protocol.CMD_RM_FC_RMC,
        b"\x02\x00",
        b"\x60\x40",
    ),
    (
        "direct",
        protocol.HOST_MOBILE,
        protocol.HOST_HDVT_UAV,
        protocol.ATTR_NEED_ACK,
        protocol.CMDSET_RM,
        protocol.CMD_RM_FC_RMC,
        b"\x02\x00",
        b"\x40\x00",
    ),
    (
        "direct",
        protocol.HOST_MOBILE,
        protocol.HOST_SCRATCH_SYS,
        protocol.ATTR_NEED_ACK,
        protocol.CMDSET_RM,
        protocol.CMD_RM_SCRIPT_CTRL,
        b"\xa9" + b"\x00" * 34,
        b"\x40\x00",
    ),
    (
        "direct",
        protocol.HOST_MOBILE,
        protocol.HOST_SCRATCH_SYS,
        protocol.ATTR_NEED_ACK,
        protocol.CMDSET_RM,
        protocol.CMD_RM_SCRIPT_CTRL,
        b"\x09" + b"\x00" * 34,
        b"\x00\x00",
    ),
    (
        "direct",
        protocol.HOST_MOBILE,
        protocol.HOST_SCRATCH_SYS,
        protocol.ATTR_NEED_ACK,
        protocol.CMDSET_RM,
        protocol.CMD_RM_SCRIPT_CTRL,
        b"\x51" + _PAIR_HASH_1,
        b"\x00\x00",
    ),
    (
        "direct",
        protocol.HOST_MOBILE,
        protocol.HOST_SCRATCH_SYS,
        protocol.ATTR_NEED_ACK,
        protocol.CMDSET_RM,
        protocol.CMD_RM_SCRIPT_CTRL,
        b"\x91" + _PAIR_HASH_2,
        b"\x00\x00",
    ),
    (
        "direct",
        protocol.HOST_MOBILE,
        protocol.HOST_HDVT_UAV,
        protocol.ATTR_NEED_ACK,
        protocol.CMDSET_VIRTUAL_BUS,
        protocol.CMD_VBUS_DEL_MSG,
        _GIMBAL_SUBSCRIPTION_REMOVE,
        b"\x00\x00",
    ),
    (
        "direct",
        protocol.HOST_MOBILE,
        protocol.HOST_HDVT_UAV,
        protocol.ATTR_NEED_ACK,
        protocol.CMDSET_VIRTUAL_BUS,
        protocol.CMD_VBUS_ADD_MSG,
        _GIMBAL_SUBSCRIPTION_ADD,
        b"\x00\x00",
    ),
    ("control", 0, 0, 0, 0, 0, protocol.NEUTRAL_CONTROL, b""),
    (
        "direct",
        protocol.HOST_MOBILE,
        protocol.HOST_SCRATCH_SYS,
        protocol.ATTR_NEED_ACK,
        protocol.CMDSET_RM,
        protocol.CMD_RM_SCRIPT_CTRL,
        b"\x08" + _PAIR_HASH_1,
        b"\x60\x00",
    ),
    (
        "direct",
        protocol.HOST_MOBILE,
        protocol.HOST_SCRATCH_SYS,
        protocol.ATTR_NEED_ACK,
        protocol.CMDSET_RM,
        protocol.CMD_RM_SCRIPT_CTRL,
        b"\xa8" + _PAIR_HASH_2,
        b"\x00\x00",
    ),
    ("control", 0, 0, 0, 0, 0, protocol.NEUTRAL_CONTROL, b""),
    ("control", 0, 0, 0, 0, 0, protocol.NEUTRAL_CONTROL, b""),
    (
        "direct",
        protocol.HOST_MOBILE,
        protocol.HOST_WIFI,
        protocol.ATTR_NEED_ACK,
        protocol.CMDSET_WIFI,
        protocol.CMD_WIFI_GET_WORK_MODE,
        b"",
        b"\x00\x00",
    ),
    ("control", 0, 0, 0, 0, 0, protocol.NEUTRAL_CONTROL, b""),
    ("control", 0, 0, 0, 0, 0, protocol.NEUTRAL_CONTROL, b""),
    ("control", 0, 0, 0, 0, 0, protocol.NEUTRAL_CONTROL, b""),
    ("control", 0, 0, 0, 0, 0, protocol.NEUTRAL_CONTROL, b""),
    (
        "direct",
        protocol.HOST_MOBILE,
        protocol.HOST_HDVT_UAV,
        protocol.ATTR_NO_ACK,
        protocol.CMDSET_RM,
        protocol.CMD_RM_SPECIAL_CONTROL,
        bytes.fromhex(protocol.MODE_REMOTE),
        b"\x00\x00",
    ),
)

_IR_GUN_CONFIG = bytes.fromhex(
    "0d000000e903000000000000ea03000001000000eb03000020bf0200ec030000b0040000"
    "ed03000064000000ef0300000a000000f003000000000000f1030000b80b0000f2030000"
    "dc0500000604000001000000070400000000000008040000010000000904000001000000"
    "05000000dd050000dc050000de050000c4090000df050000b80b0000e0050000b80b0000"
    "4006000000879303050000004d0400003075000001000000de0500004e04000010270000"
    "01000000dd0500004f0400003075000001000000df050000500400001027000001000000"
    "e0050000b0040000000000000100000040060000"
)

_DIRECT_MODE_EFFECT = (
    ("control", 0, 0, 0, 0, 0, protocol.NEUTRAL_CONTROL),
    (
        "direct",
        protocol.HOST_MOBILE,
        protocol.HOST_HDVT_UAV,
        protocol.ATTR_NEED_ACK,
        protocol.CMDSET_RM,
        protocol.CMD_RM_SAVE_PREF,
        bytes.fromhex("010301"),
    ),
    (
        "direct",
        protocol.HOST_MOBILE,
        protocol.HOST_HDVT_UAV,
        protocol.ATTR_NEED_ACK,
        protocol.CMDSET_RM,
        protocol.CMD_RM_SAVE_PREF,
        bytes.fromhex("010401"),
    ),
    (
        "direct",
        protocol.HOST_MOBILE,
        protocol.HOST_HDVT_UAV,
        protocol.ATTR_NEED_ACK,
        protocol.CMDSET_RM,
        protocol.CMD_RM_SAVE_PREF,
        bytes.fromhex("010201"),
    ),
    (
        "direct",
        protocol.HOST_MOBILE,
        protocol.HOST_HDVT_UAV,
        protocol.ATTR_NEED_ACK,
        protocol.CMDSET_RM,
        protocol.CMD_RM_PLAY_SOUND_TASK,
        bytes.fromhex("05049012516a00000000"),
    ),
    (
        "direct",
        protocol.HOST_MOBILE,
        protocol.HOST_HDVT_UAV,
        protocol.ATTR_NEED_ACK,
        protocol.CMDSET_RM,
        protocol.CMD_RM_SAVE_PREF,
        bytes.fromhex("010401"),
    ),
    (
        "direct",
        protocol.HOST_MOBILE,
        protocol.HOST_HDVT_UAV,
        protocol.ATTR_NEED_ACK,
        protocol.CMDSET_RM,
        protocol.CMD_RM_SAVE_PREF,
        bytes.fromhex("010201"),
    ),
    (
        "direct",
        protocol.HOST_MOBILE,
        protocol.HOST_HDVT_UAV,
        protocol.ATTR_NEED_ACK,
        protocol.CMDSET_RM,
        protocol.CMD_RM_SYSTEM_STATUS_CONFIG,
        b"\x01",
    ),
    (
        "direct",
        protocol.HOST_MOBILE,
        protocol.HOST_HDVT_UAV,
        protocol.ATTR_NEED_ACK,
        protocol.CMDSET_RM,
        protocol.CMD_RM_GAME_STATE_SYNC,
        _IR_GUN_CONFIG,
    ),
    (
        "direct",
        protocol.HOST_MOBILE,
        protocol.HOST_HDVT_UAV,
        protocol.ATTR_NO_ACK,
        protocol.CMDSET_RM,
        protocol.CMD_RM_SPECIAL_CONTROL,
        bytes.fromhex("010301"),
    ),
    (
        "direct",
        protocol.HOST_MOBILE,
        protocol.HOST_WIFI,
        protocol.ATTR_NEED_ACK,
        protocol.CMDSET_WIFI,
        protocol.CMD_WIFI_AP_KEEPALIVE,
        b"",
    ),
    (
        "direct",
        protocol.HOST_MOBILE,
        protocol.HOST_HDVT_UAV,
        protocol.ATTR_NEED_ACK,
        protocol.CMDSET_RM,
        protocol.CMD_RM_SYSTEM_FUNCTION_CONFIG,
        b"\x02",
    ),
    (
        "direct",
        protocol.HOST_MOBILE,
        protocol.HOST_HDVT_UAV,
        protocol.ATTR_NEED_ACK,
        protocol.CMDSET_RM,
        protocol.CMD_RM_GAME_STATE_SYNC,
        _IR_GUN_CONFIG,
    ),
    (
        "direct",
        protocol.HOST_MOBILE,
        protocol.HOST_HDVT_UAV,
        protocol.ATTR_NO_ACK,
        protocol.CMDSET_RM,
        protocol.CMD_RM_SPECIAL_CONTROL,
        bytes.fromhex("010301"),
    ),
    (
        "direct",
        protocol.HOST_MOBILE,
        protocol.HOST_HDVT_UAV,
        protocol.ATTR_NEED_ACK,
        protocol.CMDSET_RM,
        protocol.CMD_RM_GAMECTRL_CMD,
        bytes.fromhex("0100"),
    ),
    (
        "direct",
        protocol.HOST_MOBILE,
        protocol.HOST_CAMERA,
        protocol.ATTR_NEED_ACK,
        protocol.CMDSET_CAMERA,
        protocol.CMD_SET_ZOOM_PARAM,
        bytes.fromhex("0900006400"),
    ),
    (
        "direct",
        protocol.HOST_MOBILE,
        protocol.HOST_HDVT_UAV,
        protocol.ATTR_NEED_ACK,
        protocol.CMDSET_RM,
        protocol.CMD_RM_SYSTEM_FUNCTION_CONFIG,
        b"\x02",
    ),
    (
        "direct",
        protocol.HOST_MOBILE,
        protocol.HOST_VISION,
        protocol.ATTR_NEED_ACK,
        protocol.CMDSET_VISION,
        protocol.CMD_VISION_CUSTOM,
        bytes.fromhex("0000"),
    ),
    (
        "direct",
        protocol.HOST_MOBILE,
        protocol.HOST_VISION,
        protocol.ATTR_NEED_ACK,
        protocol.CMDSET_VISION,
        protocol.CMD_VISION_CUSTOM,
        bytes.fromhex("0000"),
    ),
)

_DIRECT_MODE_EXIT = (
    ("control", 0, 0, 0, 0, 0, protocol.NEUTRAL_CONTROL),
    (
        "direct",
        protocol.HOST_MOBILE,
        protocol.HOST_CAMERA,
        protocol.ATTR_NEED_ACK,
        protocol.CMDSET_CAMERA,
        protocol.CMD_SET_ZOOM_PARAM,
        bytes.fromhex("0900006400"),
    ),
    (
        "direct",
        protocol.HOST_MOBILE,
        protocol.HOST_HDVT_UAV,
        protocol.ATTR_NEED_ACK,
        protocol.CMDSET_RM,
        protocol.CMD_RM_SYSTEM_FUNCTION_CONFIG,
        b"\x00",
    ),
    (
        "direct",
        protocol.HOST_MOBILE,
        protocol.HOST_VISION,
        protocol.ATTR_NEED_ACK,
        protocol.CMDSET_VISION,
        protocol.CMD_VISION_CUSTOM,
        bytes.fromhex("0000"),
    ),
    (
        "direct",
        protocol.HOST_MOBILE,
        protocol.HOST_HDVT_UAV,
        protocol.ATTR_NEED_ACK,
        protocol.CMDSET_RM,
        protocol.CMD_RM_PLAY_SOUND_TASK,
        bytes.fromhex("06040000000000000000"),
    ),
    ("control", 0, 0, 0, 0, 0, protocol.NEUTRAL_CONTROL),
    (
        "direct",
        protocol.HOST_MOBILE,
        protocol.HOST_HDVT_UAV,
        protocol.ATTR_NO_ACK,
        protocol.CMDSET_RM,
        protocol.CMD_RM_SPECIAL_CONTROL,
        bytes.fromhex(protocol.MODE_NORMAL),
    ),
    (
        "direct",
        protocol.HOST_MOBILE,
        protocol.HOST_HDVT_UAV,
        protocol.ATTR_NEED_ACK,
        protocol.CMDSET_RM,
        protocol.CMD_RM_SAVE_PREF,
        bytes.fromhex(protocol.MODE_EXIT_PREF),
    ),
    (
        "direct",
        protocol.HOST_MOBILE,
        protocol.HOST_VISION,
        protocol.ATTR_NEED_ACK,
        protocol.CMDSET_VISION,
        protocol.CMD_VISION_CUSTOM,
        bytes.fromhex("0000"),
    ),
)

_TRIGGER_CONTROL = bytes.fromhex("0000042000010840000230")


@dataclass(frozen=True)
class RobotAck:
    sequence: int
    sender: int
    receiver: int
    cmdset: int
    cmdid: int
    payload: bytes

    @property
    def return_code(self) -> int | None:
        return self.payload[0] if self.payload else None

    @property
    def accepted(self) -> bool:
        return self.return_code in (None, 0)


@dataclass(frozen=True)
class Odometry:
    received_at: float
    sequence: int
    battery_percent: int
    heading_like: float
    values: tuple[float, ...]
    payload_hex: str

    @property
    def x(self) -> float | None:
        return self.values[0] if self.values else None

    @property
    def y(self) -> float | None:
        return self.values[1] if len(self.values) > 1 else None

    @property
    def raw_motion_values(self) -> tuple[float, float, float] | None:
        if len(self.values) < 5:
            return None
        return self.values[2], self.values[3], self.values[4]


@dataclass(frozen=True)
class GimbalTelemetry:
    received_at: float
    sequence: int
    values: tuple[int, int, int, int]
    flag: int
    payload_hex: str

    # SDK GimbalPosSubject wire angles, not a calibrated world orientation.
    @property
    def ground_yaw_degrees(self) -> float:
        return self.values[0] / 10.0

    @property
    def ground_pitch_degrees(self) -> float:
        return self.values[1] / 10.0

    @property
    def yaw_degrees(self) -> float:
        return self.values[2] / 10.0

    @property
    def pitch_degrees(self) -> float:
        return self.values[3] / 10.0


def decode_odometry(frame: protocol.DussFrame) -> Odometry | None:
    if frame.cmdset != 0x48 or frame.cmdid != 0x08 or len(frame.payload) != 62:
        return None
    sample_time = frame.received_at if frame.received_at is not None else time.monotonic()
    return Odometry(
        sample_time,
        frame.sequence,
        frame.payload[10],
        struct.unpack_from("<f", frame.payload, 12)[0],
        tuple(struct.unpack_from("<f", frame.payload, offset)[0] for offset in range(26, 62, 4)),
        frame.payload.hex(),
    )


def decode_gimbal(frame: protocol.DussFrame) -> GimbalTelemetry | None:
    if (
        not frame.valid
        or frame.cmdset != protocol.CMDSET_VIRTUAL_BUS
        or frame.cmdid != protocol.CMD_VBUS_DATA_ANALYSIS
        or len(frame.payload) != 11
        or frame.payload[:2] != bytes((0, _GIMBAL_SUBSCRIPTION_ID))
    ):
        return None
    sample_time = frame.received_at if frame.received_at is not None else time.monotonic()
    return GimbalTelemetry(
        sample_time,
        frame.sequence,
        tuple(struct.unpack_from("<hhhh", frame.payload, 2)),
        frame.payload[10],
        frame.payload.hex(),
    )


def build_chassis_control_payload(x: float, y: float, z: float) -> bytes:
    """Encode App control-channel chassis velocity in m/s and degrees/s."""

    x = max(-1.0, min(1.0, _require_finite_float("x", x)))
    y = max(-1.0, min(1.0, _require_finite_float("y", y)))
    z = max(-150.0, min(150.0, _require_finite_float("z", z))) / 150.0
    linear_x = max(0, min(2047, round(1024 + 256 * x)))
    linear_y = max(0, min(2047, round(1024 + 256 * y)))
    angular = max(-1024, min(1023, round(256 * z))) & 0x0FFF
    payload = bytearray(bytes.fromhex("0004200001084000000000000000"))
    payload[0] = linear_y & 0xFF
    payload[1] = ((linear_x << 3) & 0xF8) | ((linear_y >> 8) & 0x07)
    payload[2] = (payload[2] & 0xC0) | ((linear_x >> 5) & 0x3F)
    payload[5] = ((angular << 4) & 0xF0) | 0x08
    payload[6] = (angular >> 4) & 0xFF
    payload[8] = 0x02 | ((angular << 2) & 0xFF)
    payload[9] = (angular >> 6) & 0xFF
    payload[10:14] = bytes.fromhex("040c0004")
    return bytes(payload)


def build_gimbal_speed_payload(pitch: float, yaw: float) -> bytes:
    """Encode App direct-channel gimbal velocity in degrees/s."""

    pitch = max(-120.0, min(120.0, _require_finite_float("pitch", pitch))) / 120.0
    yaw = max(-120.0, min(120.0, _require_finite_float("yaw", yaw))) / 120.0
    pitch_raw = max(-1024, min(1023, round(-1024 * pitch)))
    yaw_raw = max(-1024, min(1023, round(-1024 * yaw)))
    return bytes.fromhex("0805") + struct.pack("<hh", pitch_raw, yaw_raw)


_ZERO_GIMBAL_CMD = (
    protocol.HOST_MOBILE,
    protocol.HOST_GIMBAL,
    protocol.ATTR_NO_ACK,
    protocol.CMDSET_GIMBAL,
    protocol.CMD_GIMBAL_ROTATE_SPEED,
    build_gimbal_speed_payload(0.0, 0.0),
)


def build_led_payload(
    component: int,
    *,
    red: int,
    green: int,
    blue: int,
    effect: str,
) -> bytes:
    modes = {"off": 0, "on": 1, "solid": 1, "breath": 2, "flash": 3}
    try:
        mode = modes[effect.lower()]
    except KeyError as exc:
        raise ValueError("effect must be off, on, solid, breath, or flash") from exc
    interval = 250 if mode == 3 else 1000
    return struct.pack(
        "<IHBBBBBHH",
        component & 0xFFFFFFFF,
        LED_ARMOR_ALL_MASK,
        0x70 | mode,
        max(0, min(255, int(red))),
        max(0, min(255, int(green))),
        max(0, min(255, int(blue))),
        0,
        interval,
        interval,
    )


class Chassis:
    def __init__(self, robot: Robot) -> None:
        self._robot = robot
        self._active_wheel_seq: int | None = None

    def drive_speed(
        self,
        x: float = 0.0,
        y: float = 0.0,
        z: float = 0.0,
        *,
        lease_seconds: float = 0.25,
    ) -> None:
        try:
            bounded_lease = _validate_motion_lease(lease_seconds)
            payload = build_chassis_control_payload(x, y, z)
        except ValueError:
            self.stop()
            raise
        with self._robot.connection._tx_lock:
            self._robot._require_armed()
            gen = self._robot.connection.control_generation
            self._robot.connection.set_control_payload(
                payload,
                lease_seconds=bounded_lease,
                expected_generation=gen,
            )

    def stop(self) -> None:
        with self._robot.connection._tx_lock:
            self._robot.connection.set_control_payload(protocol.NEUTRAL_CONTROL)
            if self._robot.connection.connected and self._robot.connection.socket is not None:
                try:
                    self._robot.connection.send_control(protocol.NEUTRAL_CONTROL)
                except (OSError, RuntimeError):
                    pass
            self._robot.connection.stop_periodic_duss("chassis-wheels", _ZERO_WHEEL_CMD)

    def drive_wheels(
        self,
        w1: int = 0,
        w2: int = 0,
        w3: int = 0,
        w4: int = 0,
        *,
        lease_seconds: float = 0.25,
        timeout: float = 1.0,
    ) -> RobotAck:
        try:
            bounded_lease = _validate_motion_lease(lease_seconds)
            values = tuple(
                max(-1000, min(1000, round(_require_finite_float(name, value))))
                for name, value in (("w1", w1), ("w2", w2), ("w3", w3), ("w4", w4))
            )
        except ValueError:
            self.stop()
            raise
        payload = struct.pack("<hhhh", *values)
        with self._robot.connection._tx_lock:
            self._robot._require_armed()
            gen = self._robot.connection.control_generation
            if any(values):
                # Record stop obligation BEFORE transmitting, without enabling periodic non-zero
                # re-send until the first packet is handed to transport (R3-CORE P1-2).
                self._robot.connection.register_stop_obligation(
                    "chassis-wheels",
                    _ZERO_WHEEL_CMD,
                    expected_generation=gen,
                )
                self._robot.connection.set_periodic_duss(
                    "chassis-wheels",
                    None,
                    expected_generation=gen,
                )
            else:
                self._robot.connection.stop_periodic_duss("chassis-wheels", _ZERO_WHEEL_CMD)
            sequence = self._robot.connection.send_duss(
                protocol.HOST_MOBILE,
                protocol.HOST_CHASSIS_CAN,
                protocol.ATTR_NEED_ACK,
                protocol.CMDSET_RM,
                protocol.CMD_RM_WHEEL_SPEED_SET,
                payload,
            )
            self._active_wheel_seq = sequence if any(values) else None
            if any(values):
                self._robot.connection.set_periodic_duss(
                    "chassis-wheels",
                    (
                        protocol.HOST_MOBILE,
                        protocol.HOST_CHASSIS_CAN,
                        protocol.ATTR_NO_ACK,
                        protocol.CMDSET_RM,
                        protocol.CMD_RM_WHEEL_SPEED_SET,
                        payload,
                    ),
                    lease_seconds=bounded_lease,
                    on_expire=_ZERO_WHEEL_CMD,
                    expected_generation=gen,
                )
        try:
            return self._robot._await_ack(
                sequence,
                sender=protocol.HOST_MOBILE,
                receiver=protocol.HOST_CHASSIS_CAN,
                cmdset=protocol.CMDSET_RM,
                cmdid=protocol.CMD_RM_WHEEL_SPEED_SET,
                timeout=timeout,
            )
        except RuntimeError:
            # Explicit ACK rejection stops repeating the rejected non-zero wheel speed ONLY if still the active request.
            if any(values):
                with self._robot.connection._tx_lock:
                    if (
                        self._robot.connection.control_generation == gen
                        and self._active_wheel_seq == sequence
                    ):
                        self._active_wheel_seq = None
                        self._robot.connection.stop_periodic_duss("chassis-wheels", _ZERO_WHEEL_CMD)
            raise


class Gimbal:
    def __init__(self, robot: Robot) -> None:
        self._robot = robot

    def drive_speed(
        self,
        *,
        pitch_speed: float = 0.0,
        yaw_speed: float = 0.0,
        lease_seconds: float = 0.25,
    ) -> None:
        try:
            bounded_lease = _validate_motion_lease(lease_seconds)
            payload = build_gimbal_speed_payload(pitch_speed, yaw_speed)
        except ValueError:
            self.stop()
            raise
        with self._robot.connection._tx_lock:
            self._robot._require_armed()
            gen = self._robot.connection.control_generation
            self._robot.connection.set_periodic_duss(
                "gimbal-speed",
                (
                    protocol.HOST_MOBILE,
                    protocol.HOST_GIMBAL,
                    protocol.ATTR_NO_ACK,
                    protocol.CMDSET_GIMBAL,
                    protocol.CMD_GIMBAL_ROTATE_SPEED,
                    payload,
                ),
                lease_seconds=bounded_lease,
                on_expire=_ZERO_GIMBAL_CMD,
                expected_generation=gen,
            )

    def stop(self) -> None:
        with self._robot.connection._tx_lock:
            self._robot.connection.stop_periodic_duss("gimbal-speed", _ZERO_GIMBAL_CMD)


class Robot:
    """High-level robot control over the RoboMaster App UDP protocol session."""

    def __init__(
        self,
        *,
        robot_ip: str,
        appid: str,
        local_ip: str = "0.0.0.0",
        debug: bool = False,
    ) -> None:
        self.robot_ip = robot_ip
        self.appid = appid
        self.local_ip = local_ip
        self.debug = debug
        self.connection = AppConnection(robot_ip, appid, local_ip=local_ip, debug=debug)
        self.base = self.connection
        self.camera = Camera(self.connection)
        self.audio = Audio(self.connection)
        self.chassis = Chassis(self)
        self.gimbal = Gimbal(self)
        self._control_mode = False
        self._armed = False
        self._mode_generation = 0
        self._session_started_at = 0.0
        self._telemetry_condition = threading.Condition()
        self._odometry: Odometry | None = None
        self._gimbal: GimbalTelemetry | None = None
        self.connection.on("duss", self._handle_duss)
        self.connection._add_sync_disconnect_hook(self._handle_sync_disconnected)
        self.connection.on("disconnected", self._handle_disconnected)

    @property
    def connected(self) -> bool:
        return self.connection.connected

    @property
    def control_mode(self) -> bool:
        return self._control_mode

    @property
    def armed(self) -> bool:
        return self._armed

    @property
    def info(self) -> AppConnectionInfo:
        return self.connection.info

    @property
    def odometry(self) -> Odometry | None:
        with self._telemetry_condition:
            return self._odometry

    @property
    def gimbal_telemetry(self) -> GimbalTelemetry | None:
        with self._telemetry_condition:
            return self._gimbal

    def initialize(
        self,
        conn_type: str = "sta",
        proto_type: str = "udp",
        sn: str | None = None,
        *,
        timeout: float = 20.0,
    ) -> bool:
        del sn
        if conn_type != "sta" or proto_type != "udp":
            raise ValueError(
                "the RoboMaster direct backend requires conn_type='sta' and proto_type='udp'"
            )
        with self.connection._tx_lock:
            self._armed = False
            self._control_mode = False
            self._mode_generation += 1
        initialized = self.connection.initialize(timeout=timeout)
        with self.connection._tx_lock:
            self._armed = False
            self._control_mode = False
            self._mode_generation += 1
        with self._telemetry_condition:
            self._session_started_at = time.monotonic()
            self._odometry = None
            self._gimbal = None
            self._telemetry_condition.notify_all()
        self.robot_ip = self.connection.robot_ip
        return initialized

    def enter_control_mode(self) -> tuple[int, ...]:
        with self.connection._tx_lock:
            if not self.connected:
                raise RuntimeError("App connection is not initialized")
            if self._control_mode:
                return ()
            self._mode_generation += 1
            start_mode_gen = self._mode_generation
            self.connection.set_control_payload(protocol.NEUTRAL_CONTROL)
            self.connection.configure_mode_keepalive(
                bytes.fromhex(protocol.MODE_REMOTE), send_sdk_ready=False
            )
        try:
            sequences = self._send_setup(
                _DIRECT_MODE_SETUP,
                include_flags=True,
                expected_mode_generation=start_mode_gen,
            )
            sequences.extend(
                self._send_setup(
                    _DIRECT_MODE_EFFECT,
                    include_flags=False,
                    expected_mode_generation=start_mode_gen,
                )
            )
            with self.connection._tx_lock:
                if not self.connected:
                    self._control_mode = False
                    self._armed = False
                    raise RuntimeError("control mode entry was superseded or disconnected")
                if self._mode_generation != start_mode_gen:
                    raise RuntimeError("control mode entry was superseded or disconnected")
                self._control_mode = True
                self._armed = False
            return tuple(sequences)
        except BaseException:
            with self.connection._tx_lock:
                if self._mode_generation == start_mode_gen and not self._control_mode:
                    self.connection.configure_mode_keepalive(
                        bytes.fromhex(protocol.MODE_NORMAL), send_sdk_ready=True
                    )
            raise

    def exit_control_mode(self) -> None:
        # Always advance _mode_generation and restore NORMAL keepalive under _tx_lock BEFORE early
        # return so a concurrent enter_control_mode() paused mid-setup cannot leave REMOTE keepalive (R5-CORE P1-3).
        with self.connection._tx_lock:
            had_control_mode = self._control_mode
            self._armed = False
            self._control_mode = False
            self._mode_generation += 1
            self.connection.configure_mode_keepalive(
                bytes.fromhex(protocol.MODE_NORMAL), send_sdk_ready=True
            )
            self.connection.revoke_control_and_stop(extra_stops=(_ZERO_WHEEL_CMD, _ZERO_GIMBAL_CMD))
        if not had_control_mode:
            return
        self._send_setup(_DIRECT_MODE_EXIT, include_flags=False)

    def arm(self) -> None:
        with self.connection._tx_lock:
            if not self.connected:
                self._armed = False
                self._control_mode = False
                raise RuntimeError("App connection is not initialized")
            if not self._control_mode:
                raise RuntimeError("enter_control_mode() must complete before arm()")
            self.connection.revoke_control_and_stop(extra_stops=(_ZERO_WHEEL_CMD, _ZERO_GIMBAL_CMD))
            self._armed = True

    def disarm(self) -> None:
        with self.connection._tx_lock:
            self._armed = False
            self.connection.revoke_control_and_stop(extra_stops=(_ZERO_WHEEL_CMD, _ZERO_GIMBAL_CMD))

    def stop(self) -> None:
        with self.connection._tx_lock:
            self.connection.revoke_control_and_stop(extra_stops=(_ZERO_WHEEL_CMD, _ZERO_GIMBAL_CMD))

    def close(self) -> None:
        try:
            self.audio.close()
            self.camera.close()
            self.disarm()
            if self.connected:
                self.exit_control_mode()
        finally:
            with self.connection._tx_lock:
                self._armed = False
                self._control_mode = False
            self.connection.close()

    def _await_ack(
        self,
        sequence: int,
        *,
        sender: int,
        receiver: int,
        cmdset: int,
        cmdid: int,
        timeout: float,
    ) -> RobotAck:
        frame = self.connection.wait_for_duss(
            sequence,
            cmdset=cmdset,
            cmdid=cmdid,
            ack=True,
            sender=receiver,
            receiver=sender,
            timeout=timeout,
        )
        if frame is None:
            raise TimeoutError(f"DUSS 0x{cmdset:02x}/0x{cmdid:02x} ACK timed out")
        ack = RobotAck(
            frame.sequence,
            frame.sender,
            frame.receiver,
            frame.cmdset,
            frame.cmdid,
            frame.payload,
        )
        if not ack.accepted:
            raise RuntimeError(f"DUSS 0x{cmdset:02x}/0x{cmdid:02x} rejected with {ack.return_code}")
        return ack

    def request(
        self,
        sender: int,
        receiver: int,
        cmdset: int,
        cmdid: int,
        payload: bytes = b"",
        timeout: float = 1.0,
    ) -> RobotAck:
        sequence = self.connection.send_duss(
            sender, receiver, protocol.ATTR_NEED_ACK, cmdset, cmdid, payload
        )
        return self._await_ack(
            sequence,
            sender=sender,
            receiver=receiver,
            cmdset=cmdset,
            cmdid=cmdid,
            timeout=timeout,
        )

    def set_led(
        self,
        *,
        component: str = "all",
        red: int = 255,
        green: int = 255,
        blue: int = 255,
        effect: str = "on",
        timeout: float = 1.0,
    ) -> RobotAck:
        components = {
            "all": LED_SUBCOMPONENT_ALL,
            "top": LED_SUBCOMPONENT_TOP,
            "gimbal": LED_SUBCOMPONENT_TOP,
            "bottom": LED_SUBCOMPONENT_BOTTOM,
        }
        try:
            component_id = components[component.lower()]
        except KeyError as exc:
            raise ValueError("component must be all, top, gimbal, or bottom") from exc
        payload = build_led_payload(
            component_id,
            red=red,
            green=green,
            blue=blue,
            effect=effect,
        )
        return self.request(
            protocol.HOST_MOBILE,
            protocol.HOST_HDVT_UAV,
            protocol.CMDSET_RM,
            protocol.CMD_RM_LED_COLOR_SET,
            payload,
            timeout,
        )

    def set_muzzle_led(
        self,
        *,
        fire: bool,
        enabled: bool,
        timeout: float = 1.0,
    ) -> RobotAck:
        mode = 0 if fire else 7
        payload = struct.pack(
            "<IHBBBBBHH",
            1 << 6,
            LED_ARMOR_ALL_MASK,
            (mode << 4) | int(enabled),
            255,
            255,
            255,
            100,
            1,
            1,
        )
        return self.request(
            protocol.HOST_MOBILE,
            protocol.HOST_HDVT_UAV,
            protocol.CMDSET_RM,
            protocol.CMD_RM_LED_COLOR_SET,
            payload,
            timeout,
        )

    def play_sound(self, sound_id: int, *, timeout: float = 1.0) -> RobotAck:
        control = 2 if 0x107 <= int(sound_id) <= 0x12A else 1
        payload = struct.pack("<IBHB", int(sound_id), control, 5000, 1)
        return self.request(
            protocol.HOST_MOBILE,
            protocol.HOST_HDVT_UAV,
            protocol.CMDSET_RM,
            protocol.CMD_RM_PLAY_SOUND,
            payload,
            timeout,
        )

    def set_speaker_volume(self, volume: int, *, timeout: float = 1.0) -> RobotAck:
        clamped = max(0, min(100, int(volume)))
        return self.request(
            protocol.HOST_MOBILE,
            protocol.HOST_CAMERA,
            protocol.CMDSET_RM,
            protocol.CMD_RM_SET_SPEAKER_VOLUME,
            bytes([clamped]),
            timeout,
        )

    def capture(self, *, timeout: float = 1.0) -> RobotAck:
        return self.request(
            protocol.HOST_MOBILE,
            protocol.HOST_CAMERA,
            protocol.CMDSET_CAMERA,
            protocol.CMD_CAPTURE,
            b"\x01",
            timeout,
        )

    def fire_infrared(self, *, lease_seconds: float = 0.12) -> None:
        bounded_lease = _validate_motion_lease(lease_seconds)
        with self.connection._tx_lock:
            self._require_armed()
            gen = self.connection.control_generation
            self.connection.set_control_payload(
                _TRIGGER_CONTROL,
                lease_seconds=bounded_lease,
                expected_generation=gen,
            )

    def wait_for_odometry(
        self,
        *,
        after: float = 0.0,
        timeout: float = 2.0,
    ) -> Odometry | None:
        deadline = time.monotonic() + max(0.0, timeout)
        with self._telemetry_condition:
            while True:
                if self._odometry is not None and self._odometry.received_at > after:
                    return self._odometry
                remaining = deadline - time.monotonic()
                if remaining <= 0 or not self.connected:
                    return None
                self._telemetry_condition.wait(remaining)

    def wait_for_gimbal(
        self,
        *,
        after: float = 0.0,
        timeout: float = 2.0,
    ) -> GimbalTelemetry | None:
        deadline = time.monotonic() + max(0.0, timeout)
        with self._telemetry_condition:
            while True:
                if self._gimbal is not None and self._gimbal.received_at > after:
                    return self._gimbal
                remaining = deadline - time.monotonic()
                if remaining <= 0 or not self.connected:
                    return None
                self._telemetry_condition.wait(remaining)

    def _send_setup(
        self,
        entries: Sequence[_SetupEntry | _SetupEntryWithFlags],
        *,
        include_flags: bool,
        expected_mode_generation: int | None = None,
    ) -> list[int]:
        sequences: list[int] = []
        for entry in entries:
            kind = entry[0]
            sender = entry[1]
            receiver = entry[2]
            attr = entry[3]
            cmdset = entry[4]
            cmdid = entry[5]
            payload = entry[6]
            with self.connection._tx_lock:
                if expected_mode_generation is not None and (
                    not self.connected or self._mode_generation != expected_mode_generation
                ):
                    raise RuntimeError("control mode entry was superseded or disconnected")
                if kind == "control":
                    sequences.append(self.connection.send_control(payload))
                else:
                    flags = entry[7] if include_flags and len(entry) > 7 else None
                    sequences.append(
                        self.connection.send_duss(
                            sender,
                            receiver,
                            attr,
                            cmdset,
                            cmdid,
                            payload,
                            flags=flags,
                        )
                    )
            time.sleep(0.02 if kind == "control" else 0.006)
        return sequences

    def _require_armed(self) -> None:
        if not self.connected:
            self._armed = False
            self._control_mode = False
            raise RuntimeError("App connection is not initialized")
        if not self._armed:
            raise RuntimeError("direct mechanical control requires arm()")
        if not self.connection.is_rx_fresh():
            self.connection.revoke_control_and_stop(extra_stops=(_ZERO_WHEEL_CMD, _ZERO_GIMBAL_CMD))
            raise RuntimeError("robot link receive freshness expired; motion stopped")

    def _handle_sync_disconnected(self, _reason: str) -> None:
        with self.connection._tx_lock:
            self._armed = False
            self._control_mode = False
            self._mode_generation += 1
            self.connection.configure_mode_keepalive(
                bytes.fromhex(protocol.MODE_NORMAL), send_sdk_ready=True
            )
        with self._telemetry_condition:
            self._telemetry_condition.notify_all()

    def _handle_disconnected(self, _reason: object) -> None:
        with self._telemetry_condition:
            self._telemetry_condition.notify_all()

    def _handle_duss(self, value: object) -> None:
        if not isinstance(value, protocol.DussFrame):
            return
        telemetry = decode_odometry(value) or decode_gimbal(value)
        if telemetry is not None:
            # Verify session state and timestamp atomically under _telemetry_condition with initialize() (R4-CORE P1-4).
            with self._telemetry_condition:
                if not self.connected or telemetry.received_at < self._session_started_at:
                    return
                if isinstance(telemetry, Odometry):
                    self._odometry = telemetry
                else:
                    self._gimbal = telemetry
                self._telemetry_condition.notify_all()
