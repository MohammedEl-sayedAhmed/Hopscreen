"""Tests of the USB side of the fake car with no USB device: the AOA requests against a made-up device,
the endpoints from a made-up descriptor, the device list from a made-up sysfs tree, and the calls of an
open link against a made-up libusb."""
import struct
import sys
import tempfile
import types
import unittest
from pathlib import Path
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parent))
from fake_phone import Clock  # noqa: E402
from fake_car import usb  # noqa: E402


class Device:
    """Records the control requests of the AOA start."""

    def __init__(self, version=2):
        self.version = version
        self.requests = []

    def control(self, request_type, request, value, index, data, timeout=1.0):
        self.requests.append((request_type, request, value, index, data))
        return struct.pack("<H", self.version) if request == 51 else b""


class AoaStart(unittest.TestCase):
    def test_it_asks_the_version_sends_six_strings_and_starts(self):
        device = Device()

        self.assertEqual(2, usb.aoa_start(device))
        self.assertEqual(
            [(0xC0, 51, 0, 0, 2),
             (0x40, 52, 0, 0, b"Neusoft\0"),
             (0x40, 52, 0, 1, b"QDriveLink\0"),
             (0x40, 52, 0, 2, b"QDriveLink\0"),
             (0x40, 52, 0, 3, b"1.0\0"),
             (0x40, 52, 0, 4, b"https://example.com/fake-car\0"),
             (0x40, 52, 0, 5, b"FAKECAR0001\0"),
             (0x40, 53, 0, 0, b"")],
            device.requests,
        )

    def test_the_strings_are_the_pair_that_the_app_filters_on(self):
        filter_xml = (Path(__file__).resolve().parents[3] / "app/src/main/res/xml/accessory_filter.xml").read_text()

        manufacturer, model = usb.QDLINK_STRINGS[:2]
        self.assertRegex(filter_xml, rf'manufacturer="{manufacturer}"\s+model="{model}"')
        self.assertEqual(len(usb.STRING_NAMES), len(usb.QDLINK_STRINGS))

    def test_an_empty_string_is_not_sent(self):
        device = Device()

        usb.aoa_start(device, ("Neusoft", "QDriveLink", "", "", "", ""))

        self.assertEqual([51, 52, 52, 53], [r[1] for r in device.requests])

    def test_a_device_with_no_accessory_protocol_is_refused_before_any_string(self):
        device = Device(version=0)

        with self.assertRaisesRegex(usb.UsbError, "request 51"):
            usb.aoa_start(device)
        self.assertEqual([51], [r[1] for r in device.requests])


def interface(number, endpoints, alternate=0, klass=0xFF, sub=0xFF, protocol=0):
    out = bytes([9, 4, number, alternate, len(endpoints), klass, sub, protocol, 0])
    for address, attributes, packet in endpoints:
        out += bytes([7, 5, address, attributes]) + struct.pack("<H", packet) + b"\0"
    return out


def config(*interfaces):
    body = b"".join(interfaces)
    return bytes([9, 2]) + struct.pack("<H", 9 + len(body)) + bytes([len(interfaces), 1, 0, 0x80, 250]) + body


class BulkEndpoints(unittest.TestCase):
    def test_the_accessory_interface_gives_its_two_bulk_endpoints(self):
        # Accessory with adb: interface 0 is the accessory, interface 1 is adb.
        descriptor = config(interface(0, [(0x81, 2, 512), (0x01, 2, 512)]),
                            interface(1, [(0x82, 2, 512), (0x02, 2, 512)], sub=0x42, protocol=1))

        self.assertEqual((0x81, 0x01, 512), usb.bulk_endpoints(descriptor))
        self.assertEqual((0x82, 0x02, 512), usb.bulk_endpoints(descriptor, interface=1))

    def test_other_endpoint_kinds_and_other_settings_are_skipped(self):
        descriptor = config(interface(0, [(0x83, 3, 64), (0x02, 2, 1024), (0x84, 2, 1024)]),
                            interface(0, [(0x85, 2, 512), (0x05, 2, 512)], alternate=1))

        self.assertEqual((0x84, 0x02, 1024), usb.bulk_endpoints(descriptor))

    def test_an_interface_with_no_bulk_pair_is_an_error(self):
        with self.assertRaisesRegex(usb.UsbError, "no pair of bulk endpoints"):
            usb.bulk_endpoints(config(interface(0, [(0x81, 2, 512)])))
        with self.assertRaises(usb.UsbError):
            usb.bulk_endpoints(b"")


class Sysfs(unittest.TestCase):
    """A made-up /sys/bus/usb/devices: a root hub, a mouse, and phones in the two modes."""

    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.root = Path(self.tmp.name)
        self.device("usb3", 3, 1, "1d6b", "0002", serial="0000:00:14.0", interfaces=[("09", "00", "00")])
        self.device("3-1", 3, 5, "046d", "c077", interfaces=[("03", "01", "02")])

    def device(self, port, bus, address, vid, pid, serial=None, interfaces=()):
        d = self.root / port
        d.mkdir()
        for name, value in (("busnum", bus), ("devnum", address), ("idVendor", vid), ("idProduct", pid)):
            (d / name).write_text(f"{value}\n")
        if serial is not None:
            (d / "serial").write_text(serial + "\n")
        for n, (klass, sub, protocol) in enumerate(interfaces):
            i = self.root / f"{port}:1.{n}"
            i.mkdir()
            for name, value in (("bInterfaceClass", klass), ("bInterfaceSubClass", sub), ("bInterfaceProtocol", protocol)):
                (i / name).write_text(value + "\n")

    def phone(self, port="3-2", address=14, serial="TESTPHONE01"):
        self.device(port, 3, address, "0fff", "4ee7", serial, [("ff", "ff", "00"), ("ff", "42", "01")])

    def accessory(self, port="3-2", address=15, serial="TESTPHONE01", pid="2d01"):
        self.device(port, 3, address, "18d1", pid, serial, [("ff", "ff", "00"), ("ff", "42", "01")])

    def devices(self):
        return usb.sysfs_devices(self.root)

    def test_the_list_has_each_device_once_with_its_numbers(self):
        self.phone()

        self.assertEqual(
            [usb.SysDevice("3-1", 3, 5, 0x046D, 0xC077, "", False),
             usb.SysDevice("3-2", 3, 14, 0x0FFF, 0x4EE7, "TESTPHONE01", True),
             usb.SysDevice("usb3", 3, 1, 0x1D6B, 0x0002, "0000:00:14.0", False)],
            self.devices(),
        )

    def test_a_device_that_is_half_gone_is_skipped(self):
        (self.root / "3-9").mkdir()
        (self.root / "3-9" / "idVendor").write_text("0fff\n")

        self.assertEqual(2, len(self.devices()))

    def test_the_phone_is_the_one_device_with_an_adb_interface(self):
        self.phone()

        self.assertEqual("3-2", usb.pick_phone(self.devices()).port)

    def test_the_phone_by_serial_and_by_usb_id(self):
        self.phone()
        self.phone("3-4", 16, "TESTPHONE02")

        self.assertEqual("3-4", usb.pick_phone(self.devices(), serial="TESTPHONE02").port)
        with self.assertRaisesRegex(usb.UsbError, "more than one device with USB debugging on: give --serial"):
            usb.pick_phone(self.devices())
        with self.assertRaisesRegex(usb.UsbError, "more than one device with the USB ID 0fff:4ee7"):
            usb.pick_phone(self.devices(), usb_id=(0x0FFF, 0x4EE7))
        self.assertEqual("3-1", usb.pick_phone(self.devices(), usb_id=(0x046D, 0xC077)).port)

    def test_no_phone_is_an_error_that_says_what_was_looked_for(self):
        with self.assertRaisesRegex(usb.UsbError, "no phone with USB debugging on is connected"):
            usb.pick_phone(self.devices())
        with self.assertRaisesRegex(usb.UsbError, "no phone with the serial NOPE is connected"):
            usb.pick_phone(self.devices(), serial="NOPE")

    def test_a_phone_in_accessory_mode_is_found_in_both_forms(self):
        self.assertIsNone(usb.pick_accessory(self.devices()))

        self.accessory(pid="2d00")

        self.assertEqual(15, usb.pick_accessory(self.devices()).address)
        self.assertIsNone(usb.pick_accessory(self.devices(), serial="TESTPHONE02"))

        self.accessory("3-4", 17, "TESTPHONE02")

        self.assertEqual("3-4", usb.pick_accessory(self.devices(), serial="TESTPHONE02").port)
        with self.assertRaisesRegex(usb.UsbError, "more than one phone is in accessory mode"):
            usb.pick_accessory(self.devices())

    def test_another_device_of_the_same_vendor_is_no_accessory(self):
        self.device("3-2", 3, 14, "18d1", "4ee7", "TESTPHONE01")

        self.assertIsNone(usb.pick_accessory(self.devices()))

    def test_the_wait_ends_when_the_accessory_is_on_the_same_port(self):
        self.accessory("3-4", 17, "TESTPHONE02")
        clock = Clock()

        found = usb.wait_for_accessory("3-4", "", 10, clock, clock.sleep, self.root)

        self.assertEqual((17, 0x2D01), (found.address, found.pid))
        self.assertEqual(1000.0, clock())

    def test_the_wait_also_takes_the_same_serial_on_another_port(self):
        self.accessory("3-4", 17, "TESTPHONE02")
        clock = Clock()

        self.assertEqual("3-4", usb.wait_for_accessory("3-2", "TESTPHONE02", 10, clock, clock.sleep, self.root).port)

    def test_the_wait_gives_up_after_its_time(self):
        self.accessory("3-4", 17, "TESTPHONE02")
        clock = Clock()

        with self.assertRaisesRegex(usb.UsbError, "did not come back as an accessory in 10 s"):
            usb.wait_for_accessory("3-2", "TESTPHONE01", 10, clock, clock.sleep, self.root)
        self.assertAlmostEqual(1010.0, clock(), places=1)


class Pipe(unittest.TestCase):
    class Handle:
        def __init__(self):
            self.calls = []

        def bulk_read(self, endpoint, size, timeout):
            self.calls.append(("read", endpoint, size, timeout))
            return b"data"

        def bulk_write(self, endpoint, data, timeout):
            self.calls.append(("write", endpoint, data, timeout))

    def test_a_read_asks_for_whole_packets_on_the_in_endpoint(self):
        handle = self.Handle()
        pipe = usb.AccessoryPipe(handle, 0x81, 0x01, 1024)

        self.assertEqual(b"data", pipe.read(0.05))
        pipe.read(0.05, 512)
        pipe.read(0.05, 1536)
        pipe.read(0.05, 10_000_000)

        self.assertEqual([1024, 1024, 2048, usb.MAX_READ], [c[2] for c in handle.calls])
        self.assertEqual({0x81}, {c[1] for c in handle.calls})

    def test_a_write_goes_to_the_out_endpoint(self):
        handle = self.Handle()

        usb.AccessoryPipe(handle, 0x81, 0x01, 512).write(b"car", 0.25)

        self.assertEqual([("write", 0x01, b"car", 0.25)], handle.calls)


class FakeLibusb:
    """Stands in for libusb-1.0: it keeps the name of each call and answers 0, which means no error."""

    def __init__(self):
        self.calls = []

    def __getattr__(self, name):
        return lambda *args: self.calls.append(name.removeprefix("libusb_")) or 0


class DescriptorHandle(usb.Handle):
    """A real Handle on the made-up libusb. Its control transfers answer with a made-up configuration descriptor."""

    def control(self, request_type, request, value, index, data, timeout=1.0):
        return config(interface(0, [(0x81, 2, 512), (0x01, 2, 512)]))[:data]


ACCESSORY = usb.SysDevice("3-2", 3, 15, 0x18D1, 0x2D01, "TESTPHONE01", True)
PHONE = usb.SysDevice("3-2", 3, 16, 0x0FFF, 0x4EE7, "TESTPHONE01", True)


class OpenLink(unittest.TestCase):
    def setUp(self):
        self.lib = FakeLibusb()
        self.clock = Clock()

    def link(self):
        handle = usb.Handle(self.lib, 1)
        handle.claim(0)
        return usb.Link(None, ACCESSORY, handle, None, None, None)

    def cut(self, link, devices, sleep=None):
        with mock.patch.object(usb, "sysfs_devices", lambda: devices):
            return link.cut(clock=self.clock, sleep=sleep or self.clock.sleep)

    def test_connect_claims_the_interface_of_a_phone_that_is_an_accessory_already(self):
        opener = types.SimpleNamespace(open_or_fail=lambda device, clock, sleep: DescriptorHandle(self.lib, 1))
        with mock.patch.object(usb, "sysfs_devices", lambda: [ACCESSORY]):
            link = usb.connect(opener, log=lambda text: None)

        self.assertEqual(["claim_interface"], self.lib.calls)
        self.assertEqual((ACCESSORY, None), (link.device, link.accessory_started))

    def test_a_cut_resets_the_port_one_time_then_releases_and_closes(self):
        self.assertEqual("normal", self.cut(self.link(), [PHONE]))
        self.assertEqual(["claim_interface", "reset_device", "release_interface", "close"], self.lib.calls)

    def test_a_cut_that_the_user_stops_leaves_a_closed_handle_that_makes_no_call(self):
        link = self.link()
        with self.assertRaises(KeyboardInterrupt):
            self.cut(link, [], sleep=mock.Mock(side_effect=KeyboardInterrupt))
        calls = list(self.lib.calls)

        # libusb ends the process when it gets no handle, so a closed handle must not reach it.
        self.assertFalse(link.handle.reset())
        link.close()
        self.assertEqual(["claim_interface", "reset_device", "release_interface", "close"], calls)
        self.assertEqual(calls, self.lib.calls)


if __name__ == "__main__":
    unittest.main()
