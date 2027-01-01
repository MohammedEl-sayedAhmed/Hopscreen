"""Tests of the fake car's command line: each scenario from its arguments, and whole runs against a
made-up phone, with a made-up link in place of USB."""
import contextlib
import io
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from fake_phone import Clock, FakePhone  # noqa: E402
from fake_car import cli  # noqa: E402
from fake_car.car import Drag, Tap  # noqa: E402


def parse(*argv):
    return cli.parser().parse_args(argv)


def plan(*argv):
    return cli.scenario(parse(*argv))


class Scenarios(unittest.TestCase):
    def test_every_scenario_of_the_ticket_has_a_command(self):
        self.assertEqual({"normal", "stops-reading", "silent", "replug", "touch", "late-answer", "late-bluetooth", "wait-bluetooth"}, set(cli.SCENARIOS))
        for name in cli.SCENARIOS:
            self.assertEqual(name, plan(name).name)
            self.assertEqual(cli.DURATIONS[name], plan(name).duration)

    def test_normal_is_a_car_that_does_nothing_special(self):
        sc = plan("normal")

        self.assertEqual((1760, 720, 60, 3_801_600, 0.0), (sc.width, sc.height, sc.frame_rate, sc.bit_rate, sc.page_opens))
        self.assertEqual((True, None, None, None, ()), (sc.answers, sc.silent_after, sc.stop_reading_after, sc.late_limit, sc.touches))

    def test_the_common_options_change_the_car(self):
        sc = plan("normal", "--size", "1280x480", "--fps", "30", "--bitrate", "2000000", "--duration", "7.5", "--page", "never")

        self.assertEqual((1280, 480, 30, 2_000_000, 7.5, None), (sc.width, sc.height, sc.frame_rate, sc.bit_rate, sc.duration, sc.page_opens))
        self.assertEqual(12.0, plan("normal", "--page", "12").page_opens)
        self.assertEqual(0.0, plan("normal", "--page", "open").page_opens)

    def test_the_bluetooth_numbers_of_bt_addr(self):
        self.assertEqual((0, 1), (plan("normal").bluetooth_status, plan("normal").need_auto_connect))

        sc = plan("normal", "--bt-status", "1", "--need-auto-connect", "0")

        self.assertEqual((1, 0), (sc.bluetooth_status, sc.need_auto_connect))

    def test_stops_reading(self):
        sc = plan("stops-reading")

        self.assertEqual((5.0, True), (sc.stop_reading_after, sc.heartbeats_after_stop))

        sc = plan("stops-reading", "--after", "9", "--no-heartbeats")

        self.assertEqual((9.0, False), (sc.stop_reading_after, sc.heartbeats_after_stop))

    def test_silent_from_the_start_or_after_a_time(self):
        self.assertEqual((False, None), (plan("silent").answers, plan("silent").silent_after))

        sc = plan("silent", "--after", "8")

        self.assertEqual((True, 8.0), (sc.answers, sc.silent_after))

    def test_touch_has_a_tap_and_a_drag_by_default(self):
        self.assertEqual((Tap(880.0, 360.0), Drag(440.0, 360.0, 1320.0, 360.0)), plan("touch").touches)
        self.assertEqual((Tap(640.0, 240.0), Drag(320.0, 240.0, 960.0, 240.0)), plan("touch", "--size", "1280x480").touches)

    def test_touch_takes_its_points_from_the_command_line(self):
        sc = plan("touch", "--tap", "10,20", "--tap", "30,40.5", "--drag", "1,2,3,4", "--touch-after", "0.5")

        self.assertEqual((Tap(10.0, 20.0), Tap(30.0, 40.5), Drag(1.0, 2.0, 3.0, 4.0)), sc.touches)
        self.assertEqual(0.5, sc.touch_after)

    def test_late_answer(self):
        self.assertEqual(10.0, plan("late-answer").late_limit)
        self.assertEqual(0.0, plan("late-answer", "--limit", "0").late_limit)

    def test_replug_has_its_three_numbers(self):
        args = parse("replug", "--after", "12", "--gap", "2", "--times", "3")

        self.assertEqual((12.0, 2.0, 3), (args.after, args.gap, args.times))
        self.assertEqual((15.0, 3.0, 1), (parse("replug").after, parse("replug").gap, parse("replug").times))

    def test_wait_bluetooth_has_two_links_by_default(self):
        args = parse("wait-bluetooth")

        self.assertEqual((20.0, 3.0, 1), (args.after, args.gap, args.times))
        self.assertEqual(3.0, plan("wait-bluetooth").waited_from)
        self.assertIsNone(plan("normal").waited_from)

    def test_the_phone_is_named_by_serial_or_by_usb_id(self):
        self.assertEqual("TESTPHONE01", parse("normal", "--serial", "TESTPHONE01").serial)
        self.assertEqual((0x0FFF, 0x4EE7), parse("normal", "--usb", "0fff:4ee7").usb)

    def test_wrong_arguments_are_refused(self):
        for argv in (
            [], ["drive"], ["normal", "--size", "1760"], ["normal", "--size", "0x720"], ["normal", "--usb", "zz:1"],
            ["normal", "--page", "soon"], ["touch", "--tap", "1"], ["touch", "--drag", "1,2,3"], ["normal", "--after", "3"],
            ["silent", "--limit", "3"], ["normal", "--need-auto-connect", "2"],
        ):
            with self.assertRaises(SystemExit, msg=str(argv)), contextlib.redirect_stderr(io.StringIO()):
                parse(*argv)

    def test_a_time_or_a_count_that_is_no_finite_number_from_0_up_is_refused(self):
        # float() takes "nan" and "inf". A run with such a duration never ends, and a wait with one has no limit.
        for argv in (
            ["normal", "--duration", "nan"], ["normal", "--duration", "inf"], ["normal", "--duration", "-1"],
            ["normal", "--wait", "nan"], ["normal", "--wait", "-1"], ["normal", "--page", "nan"], ["normal", "--page", "-1"],
            ["replug", "--times", "-1"], ["replug", "--times", "1.5"], ["replug", "--after", "nan"], ["replug", "--gap", "-1"],
            ["silent", "--after", "inf"], ["stops-reading", "--after", "-2"], ["touch", "--touch-after", "nan"],
            ["touch", "--tap", "nan,1"], ["touch", "--drag", "1,2,3,-4"], ["late-answer", "--limit", "-1"],
        ):
            with self.assertRaises(SystemExit, msg=str(argv)), contextlib.redirect_stderr(io.StringIO()):
                parse(*argv)

    def test_0_is_a_time_and_a_count(self):
        args = parse("replug", "--duration", "0", "--wait", "0", "--after", "0", "--gap", "0", "--times", "0")

        self.assertEqual((0.0, 0.0, 0.0, 0.0, 0), (args.duration, args.wait, args.after, args.gap, args.times))
        self.assertEqual(0.0, parse("late-answer", "--limit", "0").limit)


class Link:
    """A made-up link: the pipe is a made-up phone."""

    def __init__(self, phone, clock, after_cut="normal"):
        self.pipe = phone
        self.accessory_started = clock()
        self.after_cut = after_cut
        self.calls = []

    def cut(self, clock=None, sleep=None):
        self.calls.append("cut")
        if isinstance(self.after_cut, BaseException):
            raise self.after_cut  # Ctrl+C in the wait for the phone: by then the real link is reset and closed
        return self.after_cut

    def close(self):
        self.calls.append("close")


class Runs(unittest.TestCase):
    def setUp(self):
        self.clock = Clock()
        self.links = []
        self.lines = []

    def connect(self, after_cut="normal", **phone_options):
        def connect():
            self.links.append(Link(FakePhone(self.clock, **phone_options), self.clock, after_cut))
            return self.links[-1]
        return connect

    def run_cli(self, *argv, connect=None, **options):
        code = cli.run(parse(*argv), connect or self.connect(), out=self.lines.append, clock=self.clock, sleep=self.clock.sleep, **options)
        return code, "\n".join(self.lines)

    def test_a_normal_run_prints_the_live_lines_and_the_report_and_cuts_the_link(self):
        code, text = self.run_cli("normal", "--duration", "5")

        self.assertEqual(0, code)
        for line in (
            "    0.100 s  phone to car: AppStatus",
            "    0.105 s  car to phone: CAR_INFO",
            "    0.106 s  phone to car: PHONE_INFO",
            "Fake car report: normal",
            "  first phone message    0.100 s (AppStatus)",
            "  end                    duration reached (5 s), at 5.000 s",
            "end: USB port reset, the phone left accessory mode, as after a pulled cable",
        ):
            self.assertIn(line, text)
        self.assertNotIn("HEARTBEAT\n", text)
        self.assertNotIn("PhoneBrand", text)
        self.assertEqual(["cut"], self.links[0].calls)

    def test_verbose_prints_the_json_text_and_the_quiet_messages(self):
        _, text = self.run_cli("normal", "--duration", "5", "--verbose")

        self.assertIn('car to phone: {"CMD":"VIDEO_CTRL","PARA":{"PlayStatus":1}}', text)
        self.assertIn('phone to car: {"CMD":"HEARTBEAT"}', text)
        self.assertIn("phone to car: video config", text)

    def test_stay_closes_the_link_and_resets_nothing(self):
        _, text = self.run_cli("normal", "--duration", "2", "--stay")

        self.assertEqual(["close"], self.links[0].calls)
        self.assertIn("the phone stays in accessory mode (--stay)", text)

    def test_save_video_writes_the_stream_to_the_file(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "out.h264"
            self.run_cli("normal", "--duration", "3", "--save-video", str(path))
            data = path.read_bytes()

        phone = self.links[0].pipe
        self.assertTrue(data.startswith(phone.video_sent[0] + phone.video_sent[1]))
        self.assertGreater(len(data), 20_000)

    def test_replug_runs_a_link_cuts_it_and_runs_the_next(self):
        code, text = self.run_cli("replug", "--after", "6", "--gap", "2", "--duration", "4")

        self.assertEqual(0, code)
        self.assertEqual(2, len(self.links))
        self.assertEqual([["cut"], ["cut"]], [link.calls for link in self.links])
        for line in (
            "Fake car report: replug, link 1 of 2",
            "  end                    replug: the tool cut the USB link with a port reset, at 6.000 s",
            "after the reset, the phone left accessory mode, as after a pulled cable",
            "Fake car report: replug, link 2 of 2",
            "  end                    duration reached (4 s), at 4.000 s",
        ):
            self.assertIn(line, text)
        # 6 s of link 1, 2 s of gap, 4 s of link 2.
        self.assertEqual(8.0, round(self.links[1].accessory_started - self.links[0].accessory_started, 3))
        self.assertEqual(12.0, round(self.clock() - self.links[0].accessory_started, 3))

    def test_wait_bluetooth_shows_a_link_with_a_wait_and_one_without(self):
        first_messages = [6.2, 1.2]

        def connect():
            self.links.append(Link(FakePhone(self.clock, first_message=first_messages[len(self.links)]), self.clock))
            return self.links[-1]
        code, text = self.run_cli("wait-bluetooth", connect=connect)

        self.assertEqual(0, code)
        one, two = text.split("Fake car report: wait-bluetooth, link 2 of 2")
        self.assertIn("the first message came 6.200 s after the accessory start: the phone waited. Messages before AppStatus: 0", one)
        self.assertIn("the first message came 1.200 s after the accessory start: the phone did not wait. Messages before AppStatus: 0", two)
        for link in self.links:
            names = [name for _, name in link.pipe.commands()][:6]
            self.assertEqual(["CAR_INFO", "VIDEO_SUP_REQ", "VIDEO_ARGS", "VIDEO_CTRL", "KEY_FRAME_REQ", "BT_ADDR"], names)

    def test_replug_says_when_the_phone_stays_an_accessory(self):
        _, text = self.run_cli("replug", "--after", "3", "--duration", "2", "--times", "2", connect=self.connect(after_cut="accessory"))

        self.assertEqual(3, len(self.links))
        self.assertEqual(2, text.count("after the reset, the phone stayed in accessory mode"))
        self.assertIn("Fake car report: replug, link 3 of 3", text)

    def test_one_file_takes_the_video_of_every_link(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "out.h264"
            self.run_cli("replug", "--after", "3", "--gap", "1", "--duration", "3", "--save-video", str(path))
            data = path.read_bytes()

        first, second = (link.pipe.video_sent[0] + link.pipe.video_sent[1] for link in self.links)
        self.assertTrue(data.startswith(first))
        self.assertGreater(data.find(second, 1), 0)

    def test_a_link_that_goes_away_ends_the_run_with_no_reset(self):
        code, text = self.run_cli("replug", "--after", "9", connect=self.connect(gone_at=4.0))

        self.assertEqual(0, code)
        self.assertEqual([["close"]], [link.calls for link in self.links])
        self.assertIn("  end                    the USB link went away: LIBUSB_ERROR_NO_DEVICE", text)
        self.assertNotIn("USB port reset", text)

    def test_ctrl_c_gives_the_report_cuts_the_link_and_exits_with_130(self):
        phone = FakePhone(self.clock)
        phone._at(3.0, lambda now: (_ for _ in ()).throw(KeyboardInterrupt()))
        link = Link(phone, self.clock)

        code, text = self.run_cli("normal", connect=lambda: link)

        self.assertEqual(130, code)
        self.assertIn("  end                    stopped by the user, at 3.000 s", text)
        self.assertEqual(["cut"], link.calls)

    def test_ctrl_c_in_the_cut_of_a_replug_gives_the_report_and_no_second_cut(self):
        # A second cut would reset a closed USB handle, and libusb ends the process when it gets no handle.
        for extra in ([], ["--stay"]):
            self.links, self.lines = [], []
            code, text = self.run_cli("replug", "--after", "3", "--times", "2", *extra, connect=self.connect(after_cut=KeyboardInterrupt()))

            self.assertEqual(130, code, extra)
            self.assertEqual([["cut"]], [link.calls for link in self.links], extra)
            self.assertIn("Fake car report: replug, link 1 of 3\n", text)
            self.assertIn("  after the reset, the user stopped the tool before the phone came back\n", text)
            self.assertIn("  end                    replug: the tool cut the USB link with a port reset, at 3.000 s", text)
            self.assertNotIn("end: USB port reset", text)

    def test_ctrl_c_in_the_cut_at_the_end_of_a_run_exits_with_130_after_the_report(self):
        code, text = self.run_cli("normal", "--duration", "3", connect=self.connect(after_cut=KeyboardInterrupt()))

        self.assertEqual(130, code)
        self.assertEqual([["cut"]], [link.calls for link in self.links])
        self.assertIn("  end                    duration reached (3 s), at 3.000 s", text)
        self.assertTrue(text.endswith("end: USB port reset, the user stopped the tool before the phone came back"))

    def test_the_other_scenarios_run_from_the_command_line(self):
        for argv, wanted in (
            (["stops-reading", "--after", "2", "--duration", "6"], "the car stopped reading. It still sends heartbeats"),
            (["stops-reading", "--after", "2", "--duration", "6", "--no-heartbeats"], "the car stopped reading. It sends nothing"),
            (["silent", "--duration", "6"], "car to phone           nothing"),
            (["silent", "--after", "2", "--duration", "6"], "the car stopped sending. It still reads"),
            (["touch", "--duration", "6"], "touch: Drag(x1=440.0, y1=360.0, x2=1320.0, y2=360.0)"),
            (["late-answer", "--limit", "0", "--duration", "6"], "the car took 3 pictures, then it stopped reading and sending"),
        ):
            self.lines = []
            code, text = self.run_cli(*argv)

            self.assertEqual(0, code, argv)
            self.assertIn(wanted, text, argv)
            self.assertIn(f"Fake car report: {argv[0]}\n", text)


if __name__ == "__main__":
    unittest.main()
