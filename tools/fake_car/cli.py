"""The command line of the fake car: one scenario per run (docs/fake-car.md)."""
import argparse
import sys
import time
from dataclasses import replace

from . import usb
from .car import LINK_GONE, STOPPED, Drag, FakeCar, Scenario, Tap
from .report import render

SCENARIOS = {
    "normal": "the start sequence, heartbeats and video until the time is over",
    "stops-reading": "a normal start, then the car stops reading the phone's bytes",
    "silent": "the car sends nothing: from the start, or with --after from that moment on",
    "replug": "a normal session, then the USB link is cut and opened again",
    "touch": "a normal session with a tap and a drag on the car screen",
    "late-answer": "ticket 158: after a late first message, the car takes 3 pictures and then stops",
}
DURATIONS = {"normal": 30, "stops-reading": 45, "silent": 45, "replug": 20, "touch": 20, "late-answer": 45}


def _numbers(count, what):
    def parse(text):
        try:
            values = [float(v) for v in text.split(",")]
        except ValueError:
            values = []
        if len(values) != count:
            raise argparse.ArgumentTypeError(f"give {what}")
        return values
    return parse


def _size(text):
    try:
        width, height = (int(v) for v in text.lower().split("x"))
    except ValueError:
        raise argparse.ArgumentTypeError("give the size as WIDTHxHEIGHT, for example 1760x720") from None
    if width <= 0 or height <= 0:
        raise argparse.ArgumentTypeError("the size must be above 0")
    return width, height


def _usb_id(text):
    try:
        vid, pid = (int(v, 16) for v in text.split(":"))
    except ValueError:
        raise argparse.ArgumentTypeError("give the USB ID as VID:PID in hex, for example 18d1:4ee7") from None
    return vid, pid


def _page(text):
    if text == "open":
        return 0.0
    if text == "never":
        return None
    try:
        return float(text)
    except ValueError:
        raise argparse.ArgumentTypeError("give open, never, or a number of seconds") from None


def parser():
    common = argparse.ArgumentParser(add_help=False)
    common.add_argument("--serial", help="the adb serial of the phone. Not needed when one phone is connected")
    common.add_argument("--usb", type=_usb_id, metavar="VID:PID", help="the USB ID of the phone in its normal mode, in place of --serial")
    common.add_argument("--duration", type=float, metavar="S", help="how long the car runs, in seconds")
    common.add_argument("--size", type=_size, default=(1760, 720), metavar="WxH", help="the car screen (default 1760x720)")
    common.add_argument("--fps", type=int, default=60, help="the frame rate that the car asks for (default 60)")
    common.add_argument("--bitrate", type=int, default=3_801_600, help="the bit rate that the car asks for (default 3801600)")
    common.add_argument("--page", type=_page, default=0.0, metavar="open|never|S",
                        help="the QDLink page on the car: open at link-up (default), never, or opened S seconds after the first picture")
    common.add_argument("--bt-status", type=int, default=0, metavar="N", help="BluetoothStatus in the car's BT_ADDR message (default 0)")
    common.add_argument("--need-auto-connect", type=int, choices=(0, 1), default=1, help="NeedAutoConnect in the car's BT_ADDR message (default 1)")
    common.add_argument("--save-video", metavar="FILE", help="write the H.264 stream to this file")
    common.add_argument("--stay", action="store_true", help="leave the phone in accessory mode at the end")
    common.add_argument("--wait", type=float, default=10.0, metavar="S", help="how long to wait for the accessory device (default 10)")
    common.add_argument("--verbose", action="store_true", help="print every message, with its JSON text")

    top = argparse.ArgumentParser(prog="fake_car", description="Plays a QDLink car on the USB cable, so the phone side can be tested with no car.")
    sub = top.add_subparsers(dest="scenario", required=True, metavar="scenario")
    for name, text in SCENARIOS.items():
        p = sub.add_parser(name, parents=[common], help=text, description=text)
        if name in ("stops-reading", "silent"):
            p.add_argument("--after", type=float, default=5.0 if name == "stops-reading" else None, metavar="S",
                           help="seconds after the first picture" + (" (default 5)" if name == "stops-reading" else " (default: silent from the start)"))
        if name == "stops-reading":
            p.add_argument("--no-heartbeats", action="store_true", help="the car also stops sending")
        if name == "replug":
            p.add_argument("--after", type=float, default=15.0, metavar="S", help="seconds of each session before the cut (default 15)")
            p.add_argument("--gap", type=float, default=3.0, metavar="S", help="seconds between the cut and the next start (default 3)")
            p.add_argument("--times", type=int, default=1, help="how many cuts (default 1)")
        if name == "touch":
            p.add_argument("--tap", type=_numbers(2, "a tap as X,Y"), action="append", metavar="X,Y", help="a tap at this point of the car screen")
            p.add_argument("--drag", type=_numbers(4, "a drag as X1,Y1,X2,Y2"), action="append", metavar="X1,Y1,X2,Y2", help="a drag between two points")
            p.add_argument("--touch-after", type=float, default=2.0, metavar="S", help="seconds after the first picture (default 2)")
        if name == "late-answer":
            p.add_argument("--limit", type=float, default=10.0, metavar="S",
                           help="the car's limit in seconds between the accessory start and the phone's first message (default 10; 0 makes every start late)")
    return top


def scenario(args):
    """The car's plan for the parsed command line."""
    width, height = args.size
    sc = Scenario(name=args.scenario, duration=args.duration if args.duration is not None else DURATIONS[args.scenario],
                  width=width, height=height, frame_rate=args.fps, bit_rate=args.bitrate, page_opens=args.page,
                  bluetooth_status=args.bt_status, need_auto_connect=args.need_auto_connect)
    if args.scenario == "stops-reading":
        sc.stop_reading_after = args.after
        sc.heartbeats_after_stop = not args.no_heartbeats
    elif args.scenario == "silent":
        sc.answers = args.after is not None
        sc.silent_after = args.after
    elif args.scenario == "touch":
        taps = [Tap(*t) for t in args.tap or []]
        drags = [Drag(*d) for d in args.drag or []]
        if not taps and not drags:
            taps = [Tap(width / 2, height / 2)]
            drags = [Drag(width * 0.25, height / 2, width * 0.75, height / 2)]
        sc.touches = tuple(taps + drags)
        sc.touch_after = args.touch_after
    elif args.scenario == "late-answer":
        sc.late_limit = args.limit
    return sc


CUT_TEXT = {
    "normal": "the phone left accessory mode, as after a pulled cable",
    "accessory": "the phone stayed in accessory mode",
    "gone": "the phone did not come back on its USB port",
}


def run(args, connect, out=print, clock=time.monotonic, sleep=time.sleep, open_file=open):
    """Runs the scenario and prints a report for each link. `connect()` opens a link to the phone.
    Returns the process exit code."""
    plan = scenario(args)
    rounds = args.times + 1 if args.scenario == "replug" else 1
    video = open_file(args.save_video, "wb") if args.save_video else None
    link = None
    stopped = False
    try:
        for n in range(1, rounds + 1):
            last = n == rounds
            link = connect()
            car = FakeCar(link.pipe, plan if last else replace(plan, duration=args.after), clock=clock, sleep=sleep,
                          accessory_started=link.accessory_started, video_out=video, log=out, verbose=args.verbose)
            stats = car.run()
            stopped = stats.end_reason == STOPPED
            if stats.end_reason.startswith(LINK_GONE):
                link.close()
                link = None
            cut = not last and link is not None and not stopped
            if cut:
                stats.end_reason = "replug: the tool cut the USB link with a port reset"
                state, link = link.cut(clock=clock, sleep=sleep), None
                stats.event(clock(), f"after the reset, {CUT_TEXT[state]}")
            out("")
            out(render(stats, plan.name if rounds == 1 else f"{plan.name}, link {n} of {rounds}"))
            if not cut:
                break
            out("")
            sleep(args.gap)
        return 130 if stopped else 0
    finally:
        if video:
            video.close()
        if link is not None and args.stay:
            link.close()
            out("the phone stays in accessory mode (--stay)")
        elif link is not None:
            out(f"end: USB port reset, {CUT_TEXT[link.cut(clock=clock, sleep=sleep)]}")


def main(argv=None):
    args = parser().parse_args(argv)
    try:
        with usb.Libusb() as lib:
            def connect():
                return usb.connect(lib, serial=args.serial, usb_id=args.usb, wait=args.wait, log=print)
            return run(args, connect)
    except usb.UsbError as e:
        print(f"fake_car: {e}", file=sys.stderr)
        return 1
    except KeyboardInterrupt:
        print("fake_car: stopped by the user", file=sys.stderr)
        return 130
