"""Tests of the car side of QDLink, against a made-up phone on a made-up pipe (fake_phone.py).
No USB and no real time: the pipe moves the clock."""
import io
import json
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from fake_phone import Clock, FakePhone  # noqa: E402
from fake_car import frames  # noqa: E402
from fake_car.car import Drag, FakeCar, Scenario, Tap, car_info  # noqa: E402
from fake_car.report import render  # noqa: E402


def drive(scenario, video_out=None, accessory_started=True, **phone_options):
    """Runs one scenario against a made-up phone. The accessory start is the start of the clock."""
    clock = Clock()
    phone = FakePhone(clock, **phone_options)
    car = FakeCar(phone, scenario, clock=clock, sleep=clock.sleep,
                  accessory_started=clock() if accessory_started else None, video_out=video_out)
    return phone, car.run()


def names(phone):
    return [name for _, name in phone.commands()]


def times(phone, wanted):
    return [t for t, name in phone.commands() if name == wanted]


def events(stats):
    return [text for _, text in stats.events]


class NormalSession(unittest.TestCase):
    def test_the_car_sends_its_commands_in_the_recorded_order(self):
        phone, _ = drive(Scenario(duration=5))

        self.assertEqual(
            ["CAR_INFO", "VIDEO_SUP_REQ", "VIDEO_ARGS", "VIDEO_CTRL", "KEY_FRAME_REQ", "BT_ADDR", "HEARTBEAT"],
            names(phone),
        )

    def test_each_command_waits_for_the_phone_message_before_it(self):
        phone, stats = drive(Scenario(duration=5), first_message=0.5)
        at = dict((name, t) for t, name in phone.commands())

        # AppStatus at 0.5 s, then the phone answers each car command 1 ms after it.
        self.assertEqual(0.5, round(stats.rel(stats.first_message), 3))
        self.assertEqual(0.505, at["CAR_INFO"])
        self.assertEqual(0.511, at["VIDEO_SUP_REQ"])
        self.assertEqual(0.515, at["VIDEO_ARGS"])
        self.assertEqual(0.616, at["VIDEO_CTRL"])

    def test_car_info_has_the_recorded_keys_and_a_made_up_car(self):
        phone, _ = drive(Scenario(duration=1, width=1280, height=480))
        para = json.loads(phone.car_frames[0][1].payload)["PARA"]

        self.assertEqual(
            ["Version", "ProjectID", "CarUUID", "CarName", "CarType", "CarFactory", "HUFactory", "Platform",
             "PlatformVersion", "CarSystemTime", "CarWidth", "CarHeight", "MirrorTypeReq", "CarFeature"],
            list(para),
        )
        self.assertEqual((1280, 480, 2, {"legal_app_watch": 1}),
                         (para["CarWidth"], para["CarHeight"], para["MirrorTypeReq"], para["CarFeature"]))
        self.assertEqual(("XYZ", "999", "998", "0" * 32), (para["CarType"], para["CarFactory"], para["HUFactory"], para["ProjectID"]))

    def test_video_args_carry_the_scenario(self):
        phone, stats = drive(Scenario(duration=2, width=1280, height=480, frame_rate=30, bit_rate=2_000_000))
        para = next(json.loads(f.payload)["PARA"] for _, f in phone.car_frames if b"VIDEO_ARGS" in f.payload)

        self.assertEqual({"Width": 1280, "Height": 480, "EncodingType": 3, "FrameRate": 30, "BitRate": 2000000, "FrameInterval": 2}, para)
        # The phone echoes them in the header of each video frame.
        self.assertEqual((1280, 480, 30, 2000000), tuple(stats.video_header[k] for k in ("width", "height", "frame_rate", "bit_rate")))

    def test_every_car_frame_is_one_512_byte_chunk_with_the_car_mark(self):
        phone, _ = drive(Scenario(duration=5))

        self.assertTrue(all(f.mark == frames.CAR_MARK for _, f in phone.car_frames))
        self.assertTrue(all(16 + len(f.payload) <= 512 for _, f in phone.car_frames))

    def test_the_heartbeat_counts_3_s_from_video_args_and_again_from_the_key_frame_request(self):
        phone, _ = drive(Scenario(duration=11, page_opens=4.0))

        (args,), (key,) = times(phone, "VIDEO_ARGS"), times(phone, "KEY_FRAME_REQ")
        beats = times(phone, "HEARTBEAT")
        self.assertEqual([round(args + 3, 3), round(key + 3, 3), round(key + 6, 3)], beats)
        self.assertGreater(key, args + 3)

    def test_with_the_page_open_the_key_frame_request_follows_the_first_picture(self):
        phone, stats = drive(Scenario(duration=3))

        first = round(stats.rel(stats.first_picture), 3)
        self.assertEqual([round(first + 0.11, 3)], times(phone, "KEY_FRAME_REQ"))
        self.assertEqual([round(first + 0.116, 3)], times(phone, "BT_ADDR"))

    def test_bt_addr_carries_the_two_numbers_of_the_scenario_and_a_made_up_address(self):
        def para(**numbers):
            phone, _ = drive(Scenario(duration=2, **numbers))
            return next(json.loads(f.payload)["PARA"] for _, f in phone.car_frames if b"BT_ADDR" in f.payload)

        self.assertEqual({"BluetoothStatus": 0, "BluetoothAddr": "02:00:00:00:00:01", "NeedAutoConnect": 1}, para())
        self.assertEqual({"BluetoothStatus": 1, "BluetoothAddr": "02:00:00:00:00:01", "NeedAutoConnect": 0},
                         para(bluetooth_status=1, need_auto_connect=0))
        self.assertEqual(["BluetoothStatus", "BluetoothAddr", "NeedAutoConnect"], list(para()))

    def test_a_page_that_never_opens_sends_no_key_frame_request(self):
        phone, _ = drive(Scenario(duration=8, page_opens=None))

        self.assertEqual(["CAR_INFO", "VIDEO_SUP_REQ", "VIDEO_ARGS", "VIDEO_CTRL", "HEARTBEAT", "HEARTBEAT"], names(phone))

    def test_the_run_ends_when_the_time_is_over(self):
        _, stats = drive(Scenario(duration=4))

        self.assertEqual("duration reached (4 s)", stats.end_reason)
        self.assertEqual(4.0, round(stats.rel(stats.ended), 2))


class Report(unittest.TestCase):
    def test_the_times_count_from_the_accessory_start(self):
        _, stats = drive(Scenario(duration=3), first_message=0.4)

        self.assertEqual(0.4, round(stats.rel(stats.first_message), 3))
        self.assertEqual("AppStatus", stats.first_message_name)
        # VIDEO_CTRL goes out 0.116 s after AppStatus, and the made-up encoder needs 0.14 s.
        self.assertEqual(0.656, round(stats.rel(stats.first_video), 3))
        self.assertEqual(stats.first_video, stats.first_picture)

    def test_frames_per_second_and_the_longest_gap(self):
        _, stats = drive(Scenario(duration=6), fps=25, pause_before={40: 0.5})

        self.assertAlmostEqual(0.54, stats.longest_gap, places=3)
        # Picture 39 is the one before the gap: 38 gaps of 40 ms after the first picture.
        self.assertAlmostEqual(stats.rel(stats.first_picture) + 38 * 0.04, stats.rel(stats.longest_gap_at), places=3)
        self.assertEqual(stats.pictures - 1, stats.intervals)
        self.assertAlmostEqual(stats.intervals / (stats.last_picture - stats.first_picture), stats.frames_per_second(), places=6)
        self.assertTrue(22 < stats.frames_per_second() < 25)

    def test_the_counts_of_both_directions(self):
        phone, stats = drive(Scenario(duration=5))

        self.assertEqual(1, stats.phone_starts)
        self.assertEqual({"CAR_INFO": 1, "VIDEO_SUP_REQ": 1, "VIDEO_ARGS": 1, "VIDEO_CTRL": 1, "KEY_FRAME_REQ": 1, "BT_ADDR": 1,
                          "HEARTBEAT": 1}, dict(stats.to_phone))
        for name in ("AppStatus", "PHONE_INFO", "UPDATE_NOTIFY", "VIDEO_SUP_RSP", "SPEECH_ARGS"):
            self.assertEqual(1, stats.from_phone[name], name)
        # The phone's heartbeats at 1.1 and 4.1 s, and its whitelist message every second.
        self.assertEqual(2, stats.from_phone["HEARTBEAT"])
        self.assertEqual(4, stats.from_phone["WhitelistAppOn"])
        self.assertEqual(stats.pictures, stats.from_phone["video"])
        self.assertEqual(stats.pictures, stats.from_phone["video config"])
        # The first picture and the one after the key frame request.
        self.assertEqual(2, stats.key_pictures)
        self.assertEqual(7 * 512, stats.bytes_written)
        self.assertEqual(sum(len(p) for p in phone.video_sent[:2 * stats.pictures]), stats.video_bytes)
        self.assertEqual(0, stats.junk_bytes)
        self.assertEqual(0, stats.writes_not_taken)

    def test_the_text_names_every_number_the_ticket_asks_for(self):
        _, stats = drive(Scenario(duration=5), fps=25, pause_before={40: 0.5})
        text = render(stats, "normal")

        for line in (
            "Fake car report: normal",
            "accessory start        AOA request 53 sent at 0.000 s",
            "first phone message    0.100 s (AppStatus)",
            "first video frame      0.356 s",
            "video header           1760x720, frame rate 60, bit rate 3801600, interval 2",
            "longest gap            0.540 s, after 1.876 s",
            "phone starts           1",
            "car to phone           CAR_INFO 1, VIDEO_SUP_REQ 1, VIDEO_ARGS 1, VIDEO_CTRL 1, KEY_FRAME_REQ 1, BT_ADDR 1, HEARTBEAT 1",
            "phone start 1: AppStatus, Android SDK 31",
            "end                    duration reached (5 s), at 5.000 s",
        ):
            self.assertIn(line, text)
        self.assertRegex(text, r"frames per second      2\d\.\d \(over \d\.\d s of video\)")
        self.assertRegex(text, r"pictures               \d+ \(2 key frames\)")
        self.assertRegex(text, r"video bytes            \d+ \(\d\.\d\d Mbit/s\)")
        self.assertRegex(text, r"phone to car           AppStatus 1, PHONE_INFO 1, UPDATE_NOTIFY 1, VIDEO_SUP_RSP 1, SPEECH_ARGS 1, HEARTBEAT 2,")

    def test_a_phone_that_was_already_an_accessory_has_no_start_time(self):
        _, stats = drive(Scenario(duration=2), accessory_started=False)

        self.assertIn("the phone was already an accessory", render(stats, "normal"))
        self.assertEqual(0.1, round(stats.rel(stats.first_message), 3))

    def test_a_run_with_no_phone_message_still_gives_a_report(self):
        _, stats = drive(Scenario(duration=2), first_message=60)
        text = render(stats, "normal")

        self.assertIn("first phone message    none", text)
        self.assertIn("first video frame      none", text)
        self.assertIn("phone to car           nothing", text)
        self.assertIn("frames per second      0.0", text)
        self.assertIn("last picture           none", text)

    def test_the_last_picture_shows_a_video_that_stopped_for_good(self):
        # The frame rate and the longest gap come from the pictures that came. They cannot show that no more came.
        _, stats = drive(Scenario(duration=30), fps=30, pause_before={300: 100.0})
        text = render(stats, "normal")

        self.assertEqual(299, stats.pictures)
        self.assertLess(stats.longest_gap, 0.04)
        self.assertGreater(stats.from_phone["HEARTBEAT"], 9)
        self.assertAlmostEqual(19.71, stats.no_picture_at_end(), places=2)
        self.assertRegex(text, r"last picture           10\.2\d\d s, 19\.7\d\d s before the end")

    def test_the_last_picture_counts_to_the_stop_of_a_car_that_stops_reading(self):
        _, stats = drive(Scenario(name="stops-reading", duration=20, stop_reading_after=5.0))

        self.assertLess(stats.no_picture_at_end(), 0.04)
        self.assertRegex(render(stats, "stops-reading"), r"last picture           5\.3\d\d s, 0\.0\d\d s before the car stopped reading")


class SavedVideo(unittest.TestCase):
    def test_the_file_gets_every_video_payload_in_order(self):
        out = io.BytesIO()
        phone, stats = drive(Scenario(duration=3), video_out=out)

        taken = 2 * stats.pictures
        self.assertGreater(stats.pictures, 50)
        self.assertEqual(b"".join(phone.video_sent[:taken]), out.getvalue())
        self.assertTrue(out.getvalue().startswith(b"\0\0\0\1\x67"))


class StopsReading(unittest.TestCase):
    def test_the_car_makes_no_read_after_the_stop_and_keeps_its_heartbeats(self):
        phone, stats = drive(Scenario(name="stops-reading", duration=20, stop_reading_after=5.0))

        stop = stats.rel(stats.first_picture) + 5.0
        self.assertLessEqual(max(t for t, _ in phone.reads) - phone.zero, stop)
        self.assertIn("the car stopped reading. It still sends heartbeats", events(stats))
        beats = times(phone, "HEARTBEAT")
        self.assertEqual(6, len(beats))
        self.assertGreater(beats[-1], stop + 9)
        self.assertEqual("duration reached (20 s)", stats.end_reason)

    def test_with_no_heartbeats_the_car_also_sends_nothing(self):
        phone, stats = drive(Scenario(name="stops-reading", duration=20, stop_reading_after=5.0, heartbeats_after_stop=False))

        stop = stats.rel(stats.first_picture) + 5.0
        self.assertLessEqual(max(t for t, _ in phone.car_frames) - phone.zero, stop)
        self.assertIn("the car stopped reading. It sends nothing", events(stats))


class Silent(unittest.TestCase):
    def test_a_silent_car_reads_and_never_writes(self):
        phone, stats = drive(Scenario(name="silent", duration=20, answers=False), restarts=(18.0,))

        self.assertEqual([], phone.car_frames)
        self.assertEqual(0, stats.bytes_written)
        self.assertEqual({"AppStatus": 2, "HEARTBEAT": 7}, dict(stats.from_phone))
        self.assertGreater(max(t for t, _ in phone.reads) - phone.zero, 19.9)

    def test_it_sees_the_phone_stop_and_start_again(self):
        # The phone gives up 12 s after its start and opens the link again 6 s later, as the app does.
        clock = Clock()
        phone = FakePhone(clock, restarts=(18.1,))
        phone._at(12.1, lambda now: setattr(phone, "_epoch", phone._epoch + 1))
        stats = FakeCar(phone, Scenario(name="silent", duration=25, answers=False), clock=clock, sleep=clock.sleep,
                        accessory_started=clock()).run()

        self.assertEqual(2, stats.phone_starts)
        self.assertEqual(
            ["phone start 1: AppStatus, Android SDK 31",
             "no bytes from the phone for 5 s (the last came at 10.100 s): the phone closed its session, or it cannot write",
             "the phone sends again, after 8.0 s of silence",
             "phone start 2: AppStatus, Android SDK 31"],
            events(stats),
        )

    def test_silent_after_a_time_stops_the_sending_and_not_the_reading(self):
        phone, stats = drive(Scenario(name="silent", duration=12, silent_after=4.0))

        stop = stats.rel(stats.first_picture) + 4.0
        self.assertLessEqual(max(t for t, _ in phone.car_frames) - phone.zero, stop)
        self.assertEqual(["HEARTBEAT"], names(phone)[6:])
        self.assertIn("the car stopped sending. It still reads", events(stats))
        self.assertGreater(stats.rel(stats.last_picture), 11.9)


class LateAnswer(unittest.TestCase):
    def test_after_a_late_first_message_the_car_takes_3_pictures_and_stops(self):
        phone, stats = drive(Scenario(name="late-answer", duration=40, late_limit=10.0), first_message=19.5)

        self.assertEqual(["CAR_INFO", "VIDEO_SUP_REQ", "VIDEO_ARGS", "VIDEO_CTRL"], names(phone))
        self.assertEqual(3, stats.pictures)
        third = stats.rel(stats.last_picture)
        self.assertLessEqual(max(t for t, _ in phone.reads) - phone.zero, third)
        self.assertEqual(
            ["phone start 1: AppStatus, Android SDK 31",
             "the first message came 19.500 s after the accessory start, limit 10 s: late, so the car stops after 3 pictures",
             "first picture",
             "the car took 3 pictures, then it stopped reading and sending"],
            events(stats),
        )
        self.assertEqual("duration reached (40 s)", stats.end_reason)

    def test_a_first_message_in_time_gets_a_normal_session(self):
        phone, stats = drive(Scenario(name="late-answer", duration=8, late_limit=10.0), first_message=9.0)

        # The run ends 8 s after it began, and the phone's first message came at 9 s: nothing at all.
        self.assertEqual(0, stats.phone_starts)

        phone, stats = drive(Scenario(name="late-answer", duration=20, late_limit=10.0), first_message=9.0)

        self.assertIn("the first message came 9.000 s after the accessory start, limit 10 s: in time, so this is a normal session",
                      events(stats))
        self.assertGreater(stats.pictures, 100)
        self.assertIn("HEARTBEAT", names(phone))

    def test_a_limit_of_0_makes_every_start_late(self):
        _, stats = drive(Scenario(name="late-answer", duration=10, late_limit=0.0))

        self.assertEqual(3, stats.pictures)

    def test_a_late_car_never_asks_for_a_key_frame_when_the_pictures_come_slowly(self):
        # A cold encoder sends its first pictures slowly. The recorded car sent 4 messages and showed no picture.
        phone, stats = drive(Scenario(name="late-answer", duration=10, late_limit=0.0), fps=5)

        self.assertEqual(3, stats.pictures)
        self.assertGreater(stats.rel(stats.last_picture) - stats.rel(stats.first_picture), 0.3)
        self.assertEqual(["CAR_INFO", "VIDEO_SUP_REQ", "VIDEO_ARGS", "VIDEO_CTRL"], names(phone))


class LateBluetooth(unittest.TestCase):
    """Ticket 233: the car's Bluetooth music link comes up in an open session."""

    def test_the_car_sends_a_0_at_its_time_and_a_1_when_the_page_opens(self):
        phone, stats = drive(Scenario(duration=20, bluetooth_after=10.0))
        sent = [(round(t - phone.zero, 3), json.loads(f.payload)["PARA"]["NeedAutoConnect"])
                for t, f in phone.car_frames if b"BT_ADDR" in f.payload]

        self.assertEqual([1, 0], [value for _, value in sent])
        self.assertEqual(round(stats.rel(stats.first_picture) + 10, 3), sent[1][0])
        self.assertEqual(1, stats.phone_starts)

    def test_another_app_status_gets_the_start_sequence_and_the_video_goes_on(self):
        phone, stats = drive(Scenario(duration=20, bluetooth_after=10.0), repairs=True)

        self.assertEqual(2, stats.phone_starts)
        for name in ("CAR_INFO", "VIDEO_SUP_REQ", "VIDEO_ARGS", "VIDEO_CTRL"):
            self.assertEqual(2, names(phone).count(name), name)
        self.assertEqual(2, stats.from_phone["PHONE_INFO"])
        # At 30 pictures a second, some came between AppStatus and the key frame that VIDEO_CTRL asks for.
        text = next(e for e in events(stats) if e.startswith("key frame"))
        self.assertRegex(text, r"^key frame 0\.1\d\d s after AppStatus 2, 0\.0\d\d s after VIDEO_CTRL; [34] pictures came before it$")

    def test_a_phone_that_starts_from_nothing_has_no_picture_before_the_key_frame(self):
        _, stats = drive(Scenario(duration=20), restarts=(10.0,))

        text = next(e for e in events(stats) if e.startswith("key frame"))
        self.assertTrue(text.endswith("no picture came before it"), text)


class WaitBluetooth(unittest.TestCase):
    """Ticket 282: the phone holds its first message back until its Bluetooth is up."""

    def test_a_message_before_app_status_is_counted(self):
        phone = FakePhone(clock := Clock(), first_message=5.0)
        phone._at(2.0, lambda now: phone._json(frames.TYPE_CMD, '{"CMD":"HEARTBEAT"}'))
        stats = FakeCar(phone, Scenario(duration=8, waited_from=3.0), clock=clock, sleep=clock.sleep, accessory_started=clock()).run()

        text = next(e for e in events(stats) if e.startswith("the first message came"))
        self.assertEqual("the first message came 5.000 s after the accessory start: the phone waited. Messages before AppStatus: 1", text)

    def test_only_the_first_start_gets_the_verdict(self):
        _, stats = drive(Scenario(duration=20, waited_from=3.0), restarts=(10.0,))

        self.assertEqual(1, sum(e.startswith("the first message came") for e in events(stats)))


class Touch(unittest.TestCase):
    def test_a_tap_is_a_down_and_an_up_at_the_same_point(self):
        phone, stats = drive(Scenario(name="touch", duration=6, touches=(Tap(880, 360),), touch_after=2.0))

        first = round(stats.rel(stats.first_picture), 3)
        self.assertEqual(
            [(round(first + 2.0, 3), frames.ACTION_DOWN, [(0, frames.FINGER_DOWN, 880.0, 360.0)]),
             (round(first + 2.09, 3), frames.ACTION_UP, [(0, frames.FINGER_UP, 880.0, 360.0)])],
            phone.touches(),
        )
        self.assertEqual((1, 1), (stats.to_phone["touch down"], stats.to_phone["touch up"]))
        self.assertIn("touch: Tap(x=880, y=360)", events(stats))

    def test_a_drag_moves_in_a_straight_line_about_every_70_ms(self):
        phone, _ = drive(Scenario(name="touch", duration=6, touches=(Drag(440, 360, 1320, 180),), touch_after=1.0))
        touches = phone.touches()

        self.assertEqual([frames.ACTION_DOWN] + [frames.ACTION_MOVE] * 9 + [frames.ACTION_UP], [a for _, a, _ in touches])
        self.assertEqual([frames.FINGER_DOWN] + [frames.FINGER_MOVE] * 9 + [frames.FINGER_UP], [f[0][1] for _, _, f in touches])
        self.assertEqual((440.0, 360.0), touches[0][2][0][2:])
        self.assertEqual((1320.0, 180.0), touches[-2][2][0][2:])
        self.assertEqual((1320.0, 180.0), touches[-1][2][0][2:])
        xs = [f[0][2] for _, _, f in touches[:-1]]
        self.assertEqual(sorted(xs), xs)
        gaps = [round(b[0] - a[0], 3) for a, b in zip(touches, touches[1:])]
        self.assertEqual([0.07] * 10, gaps)

    def test_gestures_follow_each_other_with_a_pause(self):
        phone, _ = drive(Scenario(name="touch", duration=8, touches=(Tap(10, 20), Tap(30, 40)), touch_after=1.0))
        downs = [t for t, action, _ in phone.touches() if action == frames.ACTION_DOWN]

        self.assertEqual(1.09, round(downs[1] - downs[0], 3))


class LinkTrouble(unittest.TestCase):
    def test_a_link_that_goes_away_ends_the_run_with_the_usb_error(self):
        _, stats = drive(Scenario(duration=30), gone_at=6.0)

        self.assertEqual("the USB link went away: LIBUSB_ERROR_NO_DEVICE", stats.end_reason)
        self.assertLess(stats.rel(stats.ended), 6.1)

    def test_a_phone_that_takes_no_write_is_counted_and_the_run_goes_on(self):
        _, stats = drive(Scenario(duration=14), deaf_from=5.0)

        self.assertEqual(3, stats.writes_not_taken)
        self.assertEqual(1, stats.to_phone["HEARTBEAT"])
        self.assertIn("the phone did not take HEARTBEAT: nothing reads on its side", events(stats))
        self.assertEqual("duration reached (14 s)", stats.end_reason)

    def test_a_phone_that_starts_again_gets_the_start_sequence_again(self):
        phone, stats = drive(Scenario(duration=12), restarts=(6.0,))

        self.assertEqual(2, stats.phone_starts)
        self.assertEqual(2, names(phone).count("CAR_INFO"))
        self.assertEqual(2, names(phone).count("VIDEO_CTRL"))
        self.assertEqual(2, names(phone).count("KEY_FRAME_REQ"))
        # The pause before the restart is not a gap in the video.
        self.assertLess(stats.longest_gap, 0.1)

    def test_bytes_that_are_no_frame_are_counted_as_junk(self):
        clock = Clock()
        phone = FakePhone(clock)
        phone._at(2.0, lambda now: phone._put(b"not a frame"))
        stats = FakeCar(phone, Scenario(duration=4), clock=clock, sleep=clock.sleep).run()

        self.assertEqual(len("not a frame"), stats.junk_bytes)
        self.assertGreater(stats.pictures, 50)

    def test_the_made_up_car_names_no_real_car(self):
        info = car_info(Scenario())

        self.assertEqual(("XYZ", "999", "998", "000000X00000001", ""), tuple(info[k] for k in ("CarType", "CarFactory", "HUFactory", "CarUUID", "CarName")))


if __name__ == "__main__":
    unittest.main()
