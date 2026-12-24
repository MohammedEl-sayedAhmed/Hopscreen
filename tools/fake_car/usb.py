"""The USB side: finds the phone, starts Android Open Accessory (AOA) mode and opens the accessory's
two bulk endpoints. It uses libusb-1.0 through ctypes and reads the device list from Linux sysfs,
so it needs no Python package. The laptop is the USB host here, as the car is."""
import ctypes as C
import ctypes.util
import struct
import time
from collections import namedtuple
from pathlib import Path

from . import frames
from .car import PipeGone, WriteTimeout

SYSFS = "/sys/bus/usb/devices"
ACCESSORY_VID = 0x18D1
ACCESSORY_PIDS = (0x2D00, 0x2D01)  # accessory, accessory with adb
AOA_GET_PROTOCOL = 51
AOA_SEND_STRING = 52
AOA_START = 53
# The order of the AOA string IDs 0 to 5.
STRING_NAMES = ("manufacturer", "model", "description", "version", "uri", "serial")
# What the app matches is the manufacturer and the model (accessory_filter.xml). The rest is made up.
QDLINK_STRINGS = ("Neusoft", "QDriveLink", "QDriveLink", "1.0", "https://example.com/fake-car", "FAKECAR0001")

VENDOR_IN = 0xC0
VENDOR_OUT = 0x40
MAX_READ = 64 * 1024

ERROR_IO = -1
ERROR_ACCESS = -3
ERROR_NO_DEVICE = -4
ERROR_NOT_FOUND = -5
ERROR_BUSY = -6
ERROR_TIMEOUT = -7
ERROR_PIPE = -9
ERROR_INTERRUPTED = -10

SysDevice = namedtuple("SysDevice", "port bus address vid pid serial adb")


class UsbError(Exception):
    pass


def _read(path):
    return Path(path).read_text().strip()


def sysfs_devices(root=SYSFS):
    """Every USB device that the kernel lists, with its port, bus address, IDs, serial, and whether it has an adb interface."""
    devices = []
    for d in sorted(Path(root).iterdir()):
        if ":" in d.name or not (d / "idVendor").is_file():
            continue
        try:
            adb = any(
                (_read(i / "bInterfaceClass"), _read(i / "bInterfaceSubClass"), _read(i / "bInterfaceProtocol")) == ("ff", "42", "01")
                for i in Path(root).glob(d.name + ":*")
            )
            serial = _read(d / "serial") if (d / "serial").is_file() else ""
            devices.append(SysDevice(d.name, int(_read(d / "busnum")), int(_read(d / "devnum")),
                                     int(_read(d / "idVendor"), 16), int(_read(d / "idProduct"), 16), serial, adb))
        except (OSError, ValueError):
            continue  # the device went away while we read it
    return devices


def is_accessory(device):
    return device.vid == ACCESSORY_VID and device.pid in ACCESSORY_PIDS


def pick_accessory(devices, serial=None):
    """A phone that is already in accessory mode, or None."""
    found = [d for d in devices if is_accessory(d) and (not serial or d.serial == serial)]
    if len(found) > 1:
        raise UsbError("more than one phone is in accessory mode: give --serial")
    return found[0] if found else None


def pick_phone(devices, serial=None, usb_id=None):
    """The phone in its normal USB mode: by serial, by USB ID, or the one device with an adb interface."""
    if serial:
        found = [d for d in devices if d.serial == serial]
        what = f"with the serial {serial}"
    elif usb_id:
        found = [d for d in devices if (d.vid, d.pid) == usb_id]
        what = f"with the USB ID {usb_id[0]:04x}:{usb_id[1]:04x}"
    else:
        found = [d for d in devices if d.adb]
        what = "with USB debugging on"
    if not found:
        raise UsbError(f"no phone {what} is connected")
    if len(found) > 1:
        raise UsbError(f"more than one device {what}: give --serial")
    return found[0]


def bulk_endpoints(config, interface=0):
    """(IN address, OUT address, packet size) of an interface's bulk endpoints, from a raw configuration descriptor."""
    at, current, alternate = 0, None, None
    ep_in = ep_out = packet = None
    while at + 2 <= len(config):
        length, kind = config[at], config[at + 1]
        if length < 2:
            break
        if kind == 4 and length >= 9:
            current, alternate = config[at + 2], config[at + 3]
        elif kind == 5 and length >= 7 and current == interface and alternate == 0 and config[at + 3] & 3 == 2:
            address = config[at + 2]
            if address & 0x80 and ep_in is None:
                ep_in, packet = address, struct.unpack_from("<H", config, at + 4)[0] & 0x7FF
            elif not address & 0x80 and ep_out is None:
                ep_out = address
        at += length
    if ep_in is None or ep_out is None or not packet:
        raise UsbError(f"interface {interface} has no pair of bulk endpoints")
    return ep_in, ep_out, packet


def aoa_start(handle, strings=QDLINK_STRINGS):
    """Requests 51, 52 and 53: asks for the AOA version, sends the strings and starts accessory mode."""
    answer = handle.control(VENDOR_IN, AOA_GET_PROTOCOL, 0, 0, 2)
    version = struct.unpack("<H", answer)[0] if len(answer) == 2 else 0
    if version < 1:
        raise UsbError("the device does not answer the Android accessory request 51")
    for index, text in enumerate(strings):
        if text:
            handle.control(VENDOR_OUT, AOA_SEND_STRING, 0, index, text.encode() + b"\0")
    handle.control(VENDOR_OUT, AOA_START, 0, 0, b"")
    return version


class Handle:
    """An open USB device."""

    def __init__(self, lib, handle):
        self._lib = lib
        self._handle = handle
        self._buf = C.create_string_buffer(MAX_READ)
        self._claimed = []

    def control(self, request_type, request, value, index, data, timeout=1.0):
        """A control transfer. `data` is the bytes to send, or the number of bytes to read. Returns the bytes read."""
        if request_type & 0x80:
            buf = C.create_string_buffer(data)
            rc = self._lib.libusb_control_transfer(self._handle, request_type, request, value, index, buf, data, int(timeout * 1000))
            if rc < 0:
                raise UsbError(f"control request {request} failed: {self._name(rc)}")
            return buf.raw[:rc]
        buf = C.create_string_buffer(bytes(data), len(data)) if data else None
        rc = self._lib.libusb_control_transfer(self._handle, request_type, request, value, index, buf, len(data), int(timeout * 1000))
        if rc < 0:
            raise UsbError(f"control request {request} failed: {self._name(rc)}")
        return b""

    def config_descriptor(self):
        head = self.control(0x80, 6, 0x0200, 0, 9)
        if len(head) < 4:
            raise UsbError("the device sent no configuration descriptor")
        return self.control(0x80, 6, 0x0200, 0, struct.unpack_from("<H", head, 2)[0])

    def claim(self, interface):
        rc = self._lib.libusb_claim_interface(self._handle, interface)
        if rc < 0:
            raise UsbError(f"cannot claim interface {interface}: {self._name(rc)}")
        self._claimed.append(interface)

    def bulk_read(self, endpoint, size, timeout):
        """Up to `size` bytes, or None when the time is over with no byte. A timeout can still return bytes."""
        done = C.c_int(0)
        rc = self._lib.libusb_bulk_transfer(self._handle, endpoint, self._buf, size, C.byref(done), max(1, int(timeout * 1000)))
        if rc == 0 or (rc in (ERROR_TIMEOUT, ERROR_INTERRUPTED) and done.value):
            return C.string_at(self._buf, done.value)
        if rc in (ERROR_TIMEOUT, ERROR_INTERRUPTED):
            return None
        raise PipeGone(self._name(rc))

    def bulk_write(self, endpoint, data, timeout):
        done = C.c_int(0)
        buf = C.create_string_buffer(bytes(data), len(data))
        rc = self._lib.libusb_bulk_transfer(self._handle, endpoint, buf, len(data), C.byref(done), max(1, int(timeout * 1000)))
        if rc in (ERROR_TIMEOUT, ERROR_INTERRUPTED):
            raise WriteTimeout(self._name(rc))
        if rc < 0:
            raise PipeGone(self._name(rc))

    def reset(self):
        """A USB port reset. Returns False when the device did not come back as the same device.
        A closed handle makes no call: libusb ends the process when it gets no handle."""
        if self._handle is None:
            return False
        return self._lib.libusb_reset_device(self._handle) == 0

    def close(self):
        if self._handle is None:
            return
        for interface in self._claimed:
            self._lib.libusb_release_interface(self._handle, interface)
        self._lib.libusb_close(self._handle)
        self._handle = None

    def _name(self, rc):
        return self._lib.libusb_error_name(rc).decode()


class Libusb:
    """libusb-1.0, loaded with ctypes. Use it in a `with` block."""

    def __init__(self):
        try:
            lib = C.CDLL(ctypes.util.find_library("usb-1.0") or "libusb-1.0.so.0")
        except OSError as e:
            raise UsbError(f"libusb-1.0 is not installed: {e}") from e
        p, i = C.c_void_p, C.c_int
        for name, result, arguments in (
            ("libusb_init", i, [C.POINTER(p)]),
            ("libusb_exit", None, [p]),
            ("libusb_get_device_list", C.c_ssize_t, [p, C.POINTER(C.POINTER(p))]),
            ("libusb_free_device_list", None, [C.POINTER(p), i]),
            ("libusb_get_bus_number", C.c_uint8, [p]),
            ("libusb_get_device_address", C.c_uint8, [p]),
            ("libusb_open", i, [p, C.POINTER(p)]),
            ("libusb_close", None, [p]),
            ("libusb_claim_interface", i, [p, i]),
            ("libusb_release_interface", i, [p, i]),
            ("libusb_reset_device", i, [p]),
            ("libusb_control_transfer", i, [p, C.c_uint8, C.c_uint8, C.c_uint16, C.c_uint16, p, C.c_uint16, C.c_uint]),
            ("libusb_bulk_transfer", i, [p, C.c_ubyte, p, i, C.POINTER(i), C.c_uint]),
            ("libusb_error_name", C.c_char_p, [i]),
        ):
            function = getattr(lib, name)
            function.restype, function.argtypes = result, arguments
        self._lib = lib
        self._ctx = p()
        rc = lib.libusb_init(C.byref(self._ctx))
        if rc < 0:
            raise UsbError(f"libusb did not start: {lib.libusb_error_name(rc).decode()}")

    def __enter__(self):
        return self

    def __exit__(self, *_):
        self.close()

    def close(self):
        if self._ctx:
            self._lib.libusb_exit(self._ctx)
            self._ctx = None

    def open(self, device):
        """Opens the device at a bus address. Returns a Handle, or the libusb error number."""
        devices = C.POINTER(C.c_void_p)()
        count = self._lib.libusb_get_device_list(self._ctx, C.byref(devices))
        if count < 0:
            raise UsbError(f"libusb cannot list the devices: {self._lib.libusb_error_name(count).decode()}")
        try:
            for n in range(count):
                dev = devices[n]
                if (self._lib.libusb_get_bus_number(dev), self._lib.libusb_get_device_address(dev)) == (device.bus, device.address):
                    handle = C.c_void_p()
                    rc = self._lib.libusb_open(dev, C.byref(handle))
                    return Handle(self._lib, handle) if rc == 0 else rc
            return ERROR_NOT_FOUND
        finally:
            self._lib.libusb_free_device_list(devices, 1)

    def open_or_fail(self, device, tries_for=3.0, clock=time.monotonic, sleep=time.sleep):
        """Opens a device. Tries again for a short time: after a new device appears, udev needs a moment to set its access rights."""
        deadline = clock() + tries_for
        while True:
            result = self.open(device)
            if isinstance(result, Handle):
                return result
            if clock() >= deadline or result not in (ERROR_ACCESS, ERROR_NOT_FOUND, ERROR_BUSY, ERROR_IO):
                name = self._lib.libusb_error_name(result).decode()
                hint = ". The user needs write access to the USB device node (a udev rule)" if result == ERROR_ACCESS else ""
                raise UsbError(f"cannot open the USB device {device.vid:04x}:{device.pid:04x} on port {device.port}: {name}{hint}")
            sleep(0.1)


class AccessoryPipe:
    """The accessory's data channel: bulk IN brings the phone's bytes, bulk OUT takes the car's."""

    def __init__(self, handle, ep_in, ep_out, packet):
        self._handle = handle
        self._in = ep_in
        self._out = ep_out
        self._packet = packet

    def read(self, timeout, size=frames.CHUNK):
        # A read length must be a multiple of the packet size, or a longer packet is an overflow error.
        size = min(-(-size // self._packet) * self._packet, MAX_READ)
        return self._handle.bulk_read(self._in, size, timeout)

    def write(self, data, timeout):
        self._handle.bulk_write(self._out, data, timeout)


class Link:
    """An open accessory link to one phone."""

    def __init__(self, usb, device, handle, pipe, accessory_started, aoa_version):
        self._usb = usb
        self.device = device
        self.handle = handle
        self.pipe = pipe
        self.accessory_started = accessory_started
        self.aoa_version = aoa_version

    def close(self):
        self.handle.close()

    def cut(self, settle=4.0, clock=time.monotonic, sleep=time.sleep):
        """Resets the USB port and closes the link. Returns what the phone did: "normal" when it left
        accessory mode, "accessory" when it stayed in it, "gone" when it did not come back in time.
        The link is closed from the reset on, also when the user stops the wait: do not cut it again."""
        try:
            self.handle.reset()
        finally:
            self.handle.close()
        deadline = clock() + settle
        state = "gone"
        while clock() < deadline:
            here = [d for d in sysfs_devices() if d.port == self.device.port]
            if here and not is_accessory(here[0]):
                return "normal"
            state = "accessory" if here else "gone"
            sleep(0.1)
        return state


def wait_for_accessory(port, serial, timeout, clock=time.monotonic, sleep=time.sleep, root=SYSFS):
    """The accessory device that appears after request 53: on the same port, or with the same serial."""
    deadline = clock() + timeout
    while True:
        for d in sysfs_devices(root):
            if is_accessory(d) and (d.port == port or (serial and d.serial == serial)):
                return d
        if clock() >= deadline:
            raise UsbError(f"the phone did not come back as an accessory in {timeout:g} s")
        sleep(0.05)


def connect(usb, serial=None, usb_id=None, strings=QDLINK_STRINGS, wait=10.0, clock=time.monotonic, sleep=time.sleep, log=print):
    """Puts the phone into accessory mode, unless it is in it already, and opens the data channel."""
    devices = sysfs_devices()
    accessory = pick_accessory(devices, serial)
    started = version = None
    if accessory is None:
        phone = pick_phone(devices, serial, usb_id)
        log(f"phone found: {phone.vid:04x}:{phone.pid:04x} on port {phone.port}")
        handle = usb.open_or_fail(phone, clock=clock, sleep=sleep)
        try:
            version = aoa_start(handle, strings)
            started = clock()
        finally:
            handle.close()
        log(f"AOA version {version}: sent the strings {strings[0]} / {strings[1]} and the start request")
        accessory = wait_for_accessory(phone.port, phone.serial, wait, clock, sleep)
    else:
        log("the phone is already in accessory mode: no AOA start")
    handle = usb.open_or_fail(accessory, clock=clock, sleep=sleep)
    try:
        ep_in, ep_out, packet = bulk_endpoints(handle.config_descriptor())
        handle.claim(0)
    except Exception:
        handle.close()
        raise
    log(f"accessory open: {accessory.vid:04x}:{accessory.pid:04x}, bulk IN 0x{ep_in:02x}, bulk OUT 0x{ep_out:02x}, packet {packet}")
    return Link(usb, accessory, handle, AccessoryPipe(handle, ep_in, ep_out, packet), started, version)
