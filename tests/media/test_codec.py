from __future__ import annotations

import importlib.util
import sys
import types
from typing import cast

import av
import numpy
import pytest

from hanppie.media import codec as media_codec
from robomaster.camera import _resample_mono_s16
from robomaster.media import LiveView

__all__: list[str] = []


class FakeArray:
    shape = (2, 3, 3)

    def __init__(self, content: bytes) -> None:
        self.content = content

    def tobytes(self) -> bytes:
        return self.content


class FakeFrame:
    def __init__(self, content: bytes) -> None:
        self.content = content

    def to_ndarray(self, format: str | None = None) -> FakeArray:
        assert format in {None, "bgr24"}
        return FakeArray(self.content)


class FakeCodec:
    sample_rate = 48_000
    layout = "mono"

    def parse(self, data: bytes) -> list[bytes]:
        return [data] if data else []

    def decode(self, packet: bytes) -> list[FakeFrame]:
        return [FakeFrame(packet + b"-decoded")]


class FakeResampler:
    def __init__(self, **values: object) -> None:
        assert values == {"format": "s16", "layout": "mono", "rate": 48_000}

    def resample(self, frame: FakeFrame) -> list[object]:
        return [types.SimpleNamespace(samples=len(frame.content) // 2, planes=[frame.content])]


@pytest.fixture
def fake_av(monkeypatch: pytest.MonkeyPatch) -> None:
    context = types.SimpleNamespace(create=lambda _name, _mode: FakeCodec())
    monkeypatch.setitem(
        sys.modules,
        "av",
        types.SimpleNamespace(CodecContext=context, AudioResampler=FakeResampler),
    )


def test_installs_compat_module_idempotently(monkeypatch: pytest.MonkeyPatch) -> None:
    monkeypatch.delitem(sys.modules, "libmedia_codec", raising=False)
    monkeypatch.setattr(importlib.util, "find_spec", lambda _name: None)

    assert media_codec.install_media_codec_compat() is True
    assert sys.modules["libmedia_codec"].H264Decoder is media_codec.H264Decoder
    assert media_codec.install_media_codec_compat() is False


def test_preserves_native_module(monkeypatch: pytest.MonkeyPatch) -> None:
    monkeypatch.delitem(sys.modules, "libmedia_codec", raising=False)
    monkeypatch.setattr(importlib.util, "find_spec", lambda _name: object())
    assert media_codec.install_media_codec_compat() is False


def test_h264_decoder(fake_av: None) -> None:
    assert media_codec.H264Decoder().decode(b"frame") == [(b"frame-decoded", 3, 2, 9)]


def test_opus_decoder(fake_av: None) -> None:
    assert media_codec.OpusDecoder().decode(b"ab") == b"ab-decoded"


def test_opus_decoder_outputs_48khz_mono_s16_pcm_with_real_pyav() -> None:
    encoder = cast("av.AudioCodecContext", av.CodecContext.create("opus", "w"))
    encoder.sample_rate = 48_000
    encoder.layout = "mono"
    encoder.format = "s16"
    frame = av.AudioFrame(format="s16", layout="mono", samples=960)
    frame.sample_rate = 48_000
    frame.planes[0].update(b"\x00\x01" * 960)
    packets = list(encoder.encode(frame)) + list(encoder.encode(None))
    assert packets

    decoder = media_codec.OpusDecoder()
    decoded = b"".join(decoder.decode(bytes(packet)) for packet in packets)
    assert len(decoded) >= 1_920
    assert len(decoded) % 1_920 == 0


def test_robomaster_sdk_compat_resampling_and_writable_video_array() -> None:
    resampled = _resample_mono_s16(b"\x01\x00" * 480, 48_000, 16_000)
    assert resampled
    assert len(resampled) % 2 == 0

    liveview = object.__new__(LiveView)
    liveview._video_streaming = False
    liveview._audio_streaming = False
    liveview._video_decoder = types.SimpleNamespace(
        decode=lambda _data: [(bytes(range(12)), 2, 2, 6)]
    )
    frames = liveview._h264_decode(b"nal")
    assert len(frames) == 1
    assert frames[0].shape == (2, 2, 3)
    assert frames[0].dtype == numpy.ubyte
    assert frames[0].flags.writeable
