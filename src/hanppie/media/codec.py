"""Compatibility layer for DJI's optional ``libmedia_codec`` extension.

DJI's Python SDK imports a native module that it does not publish for macOS.
This compatibility module implements the H.264 decoder interface with PyAV so
the official camera API can still be exercised on Apple Silicon.
"""

from __future__ import annotations

import importlib.util
import sys
import types
from typing import TYPE_CHECKING, cast

from .audio import MICROPHONE_SAMPLE_RATE, _resample_frames_to_mono_s16

__all__ = ["H264Decoder", "OpusDecoder", "install_media_codec_compat"]

if TYPE_CHECKING:
    import av


class H264Decoder:
    def __init__(self) -> None:
        self._codec: av.VideoCodecContext | None = None

    def decode(self, data: bytes) -> list[tuple[bytes, int, int, int]]:
        if self._codec is None:
            import av

            self._codec = av.CodecContext.create("h264", "r")
        decoded: list[tuple[bytes, int, int, int]] = []
        for packet in self._codec.parse(data):
            for frame in self._codec.decode(packet):
                image = frame.to_ndarray(format="bgr24")
                height, width, channels = image.shape
                decoded.append((image.tobytes(), width, height, width * channels))
        return decoded


class OpusDecoder:
    def __init__(self) -> None:
        self._codec: av.AudioCodecContext | None = None
        self._resampler: av.AudioResampler | None = None

    def decode(self, data: bytes) -> bytes:
        if self._codec is None or self._resampler is None:
            import av

            codec = cast("av.AudioCodecContext", av.CodecContext.create("opus", "r"))
            codec.sample_rate = MICROPHONE_SAMPLE_RATE
            codec.layout = "mono"
            self._codec = codec
            self._resampler = av.AudioResampler(
                format="s16",
                layout="mono",
                rate=MICROPHONE_SAMPLE_RATE,
            )
        pcm = bytearray()
        for packet in self._codec.parse(data):
            pcm.extend(_resample_frames_to_mono_s16(self._codec.decode(packet), self._resampler))
        return bytes(pcm)


def install_media_codec_compat() -> bool:
    """Install this module under DJI's expected name when no native build exists.

    Returns ``True`` when the compatibility module was installed and ``False``
    when a native ``libmedia_codec`` implementation is already importable.
    """

    if "libmedia_codec" in sys.modules:
        return False
    if importlib.util.find_spec("libmedia_codec") is not None:
        return False
    module = types.ModuleType("libmedia_codec")
    module.__dict__["H264Decoder"] = H264Decoder
    module.__dict__["OpusDecoder"] = OpusDecoder
    sys.modules["libmedia_codec"] = module
    return True
