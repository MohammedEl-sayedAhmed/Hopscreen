"""Tests of the QDLink wire format of the fake car. The values are made up; the shapes are the recorded ones."""
import struct
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import fake_phone  # noqa: E402
from fake_car import frames  # noqa: E402


def header(data):
    return data[:16].hex(" ")


class CarFrames(unittest.TestCase):
    def test_a_heartbeat_has_the_header_and_the_text_of_the_recorded_car(self):
        beat = frames.command("HEARTBEAT")

        self.assertEqual(512, len(beat))
        self.assertEqual("35 41 35 41 00 00 00 2f 00 00 00 01 00 01 00 00", header(beat))
        self.assertEqual(b'{"CMD":"HEARTBEAT","PARA":null}', beat[16:47])
        self.assertEqual(bytes(512 - 47), beat[47:])

    def test_the_other_commands_have_the_recorded_total_sizes(self):
        # The total size is at offset 4: 16 bytes of header and the JSON text, without the padding.
        sizes = {
            0x40: frames.command("VIDEO_SUP_REQ", {"VideoFormat": 3}),
            0x3C: frames.command("VIDEO_CTRL", {"PlayStatus": 1}),
            0x33: frames.command("KEY_FRAME_REQ"),
            0x8B: frames.command("VIDEO_ARGS", {"Width": 1760, "Height": 720, "EncodingType": 3, "FrameRate": 60,
                                                "BitRate": 3801600, "FrameInterval": 2}),
            0x76: frames.command("BT_ADDR", {"BluetoothStatus": 0, "BluetoothAddr": "02:00:00:00:00:01", "NeedAutoConnect": 1}),
        }
        for total, data in sizes.items():
            self.assertEqual(total, struct.unpack_from(">I", data, 4)[0])
            self.assertEqual(512, len(data))

    def test_a_long_frame_is_padded_to_the_next_512(self):
        data = frames.frame(frames.TYPE_CMD, frames.FORMAT_JSON, b"x" * 600)

        self.assertEqual(1024, len(data))
        self.assertEqual(616, struct.unpack_from(">I", data, 4)[0])

    def test_a_one_finger_touch_has_the_recorded_header_and_layout(self):
        down = frames.touch(frames.ACTION_DOWN, [(0, frames.FINGER_DOWN, 880.5, 360.25)])

        self.assertEqual("35 41 35 41 00 00 00 1f 00 00 02 01 00 00 00 00", header(down))
        self.assertEqual((0, 1, 0, 1, 880.5, 360.25), struct.unpack_from(">iBBBff", down, 16))

    def test_a_two_finger_touch_puts_each_finger_in_10_bytes(self):
        # The second finger goes down: action 5 with finger index 1, as the recorded car sends it.
        data = frames.touch(5 | 1 << 8, [(0, frames.FINGER_MOVE, 100.0, 200.0), (1, frames.FINGER_DOWN, 300.0, 400.0)])

        self.assertEqual(16 + 25, struct.unpack_from(">I", data, 4)[0])
        self.assertEqual(bytes.fromhex("00 00 01 05 02"), data[16:21])
        self.assertEqual((0, 3, 100.0, 200.0), struct.unpack_from(">BBff", data, 21))
        self.assertEqual((1, 1, 300.0, 400.0), struct.unpack_from(">BBff", data, 31))


class PhoneFrames(unittest.TestCase):
    def test_the_sdk_number_comes_from_the_app_status_block(self):
        self.assertEqual(31, frames.app_status_sdk(fake_phone.app_status(31)))

    def test_another_bin_block_is_not_an_app_status(self):
        block = bytearray(fake_phone.app_status(31))
        struct.pack_into(">I", block, 4, 3)

        self.assertIsNone(frames.app_status_sdk(bytes(block)))
        self.assertIsNone(frames.app_status_sdk(b"!BIN"))

    def test_the_video_header_gives_the_size_and_the_rates(self):
        ext = fake_phone.video_ext(1760, 720, 60, 3801600, 2)

        self.assertEqual(
            {"width": 1760, "height": 720, "angle": 90, "encoding_type": 3, "frame_rate": 60, "bit_rate": 3801600,
             "frame_interval": 2},
            frames.video_header(ext),
        )

    def test_a_header_of_another_size_is_not_read(self):
        self.assertIsNone(frames.video_header(b""))
        self.assertIsNone(frames.video_header(bytes(32)))

    def test_nal_types_reads_both_start_codes(self):
        self.assertEqual([7, 8], frames.nal_types(fake_phone.CONFIG))
        self.assertEqual([9, 5], frames.nal_types(b"\0\0\1\x09\xf0" + b"\0\0\0\1\x65\x88\x84"))
        self.assertEqual([1], frames.nal_types(fake_phone.picture(1, key=False)))
        self.assertEqual([], frames.nal_types(b"\0\0\1"))
        self.assertEqual([], frames.nal_types(b""))


class ReaderTest(unittest.TestCase):
    def setUp(self):
        self.reader = frames.Reader()
        self.beat = frames.frame(frames.TYPE_CMD, frames.FORMAT_JSON, b'{"CMD":"HEARTBEAT"}', mark=0)
        self.video = frames.frame(frames.TYPE_VIDEO, frames.FORMAT_H264, fake_phone.picture(1, key=True),
                                  fake_phone.video_ext(1760, 720, 60, 3801600, 2), 0)

    def test_a_whole_frame_comes_out_with_its_fields(self):
        (item,) = self.reader.feed(self.video)

        self.assertEqual((frames.TYPE_VIDEO, 0, frames.FORMAT_H264), item[:3])
        self.assertEqual(fake_phone.video_ext(1760, 720, 60, 3801600, 2), item.ext)
        self.assertEqual(fake_phone.picture(1, key=True), item.payload)
        self.assertEqual(0, self.reader.junk)

    def test_frames_cut_at_any_byte_come_out_whole(self):
        stream = fake_phone.app_status(31) + self.beat + self.video + self.beat
        for cut in (1, 3, 5, 15, 16, 17, 511, 512, 513, 700):
            reader = frames.Reader()
            items = []
            for at in range(0, len(stream), cut):
                items += reader.feed(stream[at:at + cut])

            self.assertEqual(4, len(items), f"cut every {cut} bytes")
            self.assertIsInstance(items[0], frames.BinBlock)
            self.assertEqual(fake_phone.app_status(31), items[0].data)
            self.assertEqual(self.reader.feed(self.video), [items[2]])
            self.assertEqual(0, reader.junk)

    def test_missing_says_how_much_of_a_frame_is_still_to_come(self):
        self.reader.feed(self.video[:512])

        self.assertEqual(len(self.video) - 512, self.reader.missing)

        self.reader.feed(self.video[512:1024])

        self.assertEqual(len(self.video) - 1024, self.reader.missing)
        self.assertEqual(1, len(self.reader.feed(self.video[1024:])))
        self.assertEqual(0, self.reader.missing)

    def test_missing_is_zero_between_frames_and_inside_a_header(self):
        self.assertEqual(0, self.reader.missing)

        self.reader.feed(self.beat + self.beat[:10])

        self.assertEqual(0, self.reader.missing)

    def test_frames_with_no_padding_are_read_too(self):
        tight = self.beat[:16 + 19] + self.beat[:16 + 19]

        self.assertEqual(2, len(self.reader.feed(tight)))
        self.assertEqual(0, self.reader.junk)

    def test_junk_before_a_frame_is_counted_and_skipped(self):
        items = self.reader.feed(b"junk!" + self.beat + b"\0\0\7" + self.beat)

        self.assertEqual(2, len(items))
        self.assertEqual(6, self.reader.junk)

    def test_junk_with_no_magic_keeps_the_start_of_a_cut_magic(self):
        self.assertEqual([], self.reader.feed(b"some junk and then 5A5"))
        self.assertEqual(1, len(self.reader.feed(b"A" + self.beat[4:])))
        self.assertEqual(len("some junk and then "), self.reader.junk)

    def test_a_header_with_an_impossible_size_is_junk(self):
        too_small = b"5A5A" + struct.pack(">IH", 8, 0) + bytes(6)
        too_large = b"5A5A" + struct.pack(">IH", 5 * 1024 * 1024, 0) + bytes(6)

        items = self.reader.feed(too_small + too_large + self.beat)

        self.assertEqual(1, len(items))
        self.assertEqual(b'{"CMD":"HEARTBEAT"}', items[0].payload)
        self.assertGreater(self.reader.junk, 0)


if __name__ == "__main__":
    unittest.main()
