"""The QDLink wire format, as the car side needs it: 5A5A frames, the phone's `!BIN` block, the video
header, touch messages and a look into H.264 access units. The layouts are in docs/protocol.md
("QDLink over USB"). All numbers are big-endian."""
import json
import struct
from collections import namedtuple

CHUNK = 512
HEADER = 16
MAGIC = b"5A5A"
BIN_MAGIC = b"!BIN"
MAX_FRAME = 4 * 1024 * 1024

TYPE_CMD = 0
TYPE_VIDEO = 1
TYPE_TOUCH = 2
TYPE_APP = 13
FORMAT_NONE = 0
FORMAT_JSON = 1
FORMAT_H264 = 2

# Byte 11 of the header: car frames carry 1, phone frames carry 0. Its meaning is not known.
CAR_MARK = 1

# Touch: the action is an Android MotionEvent action, each finger has its own action.
ACTION_DOWN = 0
ACTION_UP = 1
ACTION_MOVE = 2
FINGER_DOWN = 1
FINGER_UP = 2
FINGER_MOVE = 3

VIDEO_EXT = 32
NAL_SLICE = 1
NAL_KEY = 5
NAL_SPS = 7

Frame = namedtuple("Frame", "msg_type mark payload_format ext payload")
BinBlock = namedtuple("BinBlock", "data")


def frame(msg_type, payload_format, payload, ext=b"", mark=CAR_MARK):
    """Header, extension and payload, padded with zeros to a multiple of 512. The total size leaves the padding out."""
    total = HEADER + len(ext) + len(payload)
    head = MAGIC + struct.pack(">IHBBBBH", total, len(ext), msg_type, mark, 0, payload_format, 0)
    return (head + ext + payload).ljust((total + CHUNK - 1) // CHUNK * CHUNK, b"\0")


def command_text(name, para=None):
    """`{"CMD":"<name>","PARA":...}` with no spaces. The car writes `"PARA":null` when it has none."""
    return json.dumps({"CMD": name, "PARA": para}, separators=(",", ":"))


def command(name, para=None):
    return frame(TYPE_CMD, FORMAT_JSON, command_text(name, para).encode())


def touch(action, fingers):
    """A touch frame. `fingers` is a list of (id, finger action, x, y), in car screen pixels."""
    payload = struct.pack(">iB", action, len(fingers))
    for finger_id, finger_action, x, y in fingers:
        payload += struct.pack(">BBff", finger_id, finger_action, x, y)
    return frame(TYPE_TOUCH, FORMAT_NONE, payload)


def app_status_sdk(block):
    """The Android SDK number in the phone's AppStatus block, or None when the block is something else."""
    if len(block) < 84 or block[:4] != BIN_MAGIC:
        return None
    block_type, action = struct.unpack_from(">I", block, 4)[0], struct.unpack_from(">I", block, 28)[0]
    if block_type != 0 or action != 2:
        return None
    return struct.unpack_from(">I", block, 76)[0]


def video_header(ext):
    """The fields of the 32-byte extension of a video frame, or None when it has another size."""
    if len(ext) != VIDEO_EXT:
        return None
    size, _, _, width, height, angle, _, encoding, rate, bits, interval = struct.unpack_from(">HBBIIHBBIII", ext)
    if size != VIDEO_EXT:
        return None
    return {"width": width, "height": height, "angle": angle, "encoding_type": encoding,
            "frame_rate": rate, "bit_rate": bits, "frame_interval": interval}


def nal_types(access_unit):
    """The type of every NAL unit in an Annex-B access unit, in order."""
    types = []
    at = access_unit.find(b"\0\0\1")
    while 0 <= at < len(access_unit) - 3:
        types.append(access_unit[at + 3] & 0x1F)
        at = access_unit.find(b"\0\0\1", at + 3)
    return types


class Reader:
    """Puts the phone's bytes back into frames. Zeros between frames are padding. Other bytes before a
    magic are junk: the reader counts them in `junk` and goes on at the next magic."""

    def __init__(self):
        self._buf = bytearray()
        self.junk = 0
        # Bytes still to come for the frame that is under way, with its padding; 0 between frames.
        self.missing = 0

    def feed(self, data):
        """Adds bytes from the phone. Returns the whole frames and blocks that they complete."""
        self._buf += data
        out = []
        while True:
            item = self._next()
            if item is None:
                return out
            out.append(item)

    def _next(self):
        buf = self._buf
        self.missing = 0
        while True:
            zeros = len(buf) - len(buf.lstrip(b"\0"))
            if zeros:
                del buf[:zeros]
            if len(buf) < 4:
                return None
            starts = [i for i in (buf.find(MAGIC), buf.find(BIN_MAGIC)) if i >= 0]
            if not starts:
                # A magic can be cut in two by a read: keep the last 3 bytes.
                self.junk += len(buf) - 3
                del buf[:-3]
                return None
            if min(starts):
                self.junk += min(starts)
                del buf[:min(starts)]
            if len(buf) < HEADER:
                return None
            if buf.startswith(BIN_MAGIC):
                size = struct.unpack_from(">I", buf, 8)[0]
                if not CHUNK <= size <= MAX_FRAME:
                    size = CHUNK
                if len(buf) < size:
                    self.missing = size - len(buf)
                    return None
                block = BinBlock(bytes(buf[:size]))
                del buf[:size]
                return block
            total, ext, msg_type, mark, _, payload_format = struct.unpack_from(">IHBBBB", buf, 4)
            if total < HEADER + ext or total > MAX_FRAME:
                self.junk += 4
                del buf[:4]
                continue
            if len(buf) < total:
                self.missing = (total + CHUNK - 1) // CHUNK * CHUNK - len(buf)
                return None
            item = Frame(msg_type, mark, payload_format, bytes(buf[HEADER:HEADER + ext]), bytes(buf[HEADER + ext:total]))
            del buf[:total]
            return item
