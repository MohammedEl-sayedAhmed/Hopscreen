"""What the fake car measured in one run, and the text of the report."""
from collections import Counter


class Stats:
    """Counters and times of one run. Times are seconds on the car's clock; the report prints them
    from `zero`: the accessory start, or the start of the run when the phone was already an accessory."""

    def __init__(self, zero):
        self.zero = zero
        self.accessory_started = None  # when the tool sent AOA request 53
        self.first_message = None
        self.first_message_name = ""
        self.first_video = None
        self.first_picture = None
        self.video_header = None
        self.pictures = 0
        self.key_pictures = 0
        self.intervals = 0  # gaps between two pictures of the same phone start
        self.interval_sum = 0.0
        self.longest_gap = 0.0
        self.longest_gap_at = None
        self.last_picture = None
        self._gap_from = None  # the picture before, in the same phone start
        self.reading_stopped = None  # when the car stopped reading, if the scenario made it stop
        self.video_bytes = 0
        self.bytes_read = 0
        self.bytes_written = 0
        self.junk_bytes = 0
        self.writes_not_taken = 0
        self.phone_starts = 0
        self.from_phone = Counter()
        self.to_phone = Counter()
        self.events = []
        self.end_reason = ""
        self.ended = None

    def event(self, now, text):
        self.events.append((now, text))

    def picture(self, now, key):
        self.pictures += 1
        self.key_pictures += key
        if self.first_picture is None:
            self.first_picture = now
        if self._gap_from is not None:
            gap = now - self._gap_from
            self.intervals += 1
            self.interval_sum += gap
            if gap > self.longest_gap:
                self.longest_gap, self.longest_gap_at = gap, self._gap_from
        self.last_picture = self._gap_from = now

    def new_phone_start(self):
        """A gap is counted inside one phone start only: the pause before a restart is not a gap in the video."""
        self.phone_starts += 1
        self._gap_from = None

    def frames_per_second(self):
        return self.intervals / self.interval_sum if self.interval_sum > 0 else 0.0

    def no_picture_at_end(self):
        """Seconds from the last picture to the moment the car read last: the end of the run, or the stop of
        its reading. The frame rate and the longest gap cannot show a video that stopped for good. This can."""
        if self.last_picture is None or self.ended is None:
            return None
        return (self.ended if self.reading_stopped is None else self.reading_stopped) - self.last_picture

    def rel(self, t):
        return t - self.zero


def _at(stats, t):
    return "none" if t is None else f"{stats.rel(t):.3f} s"


def _last_picture(stats):
    tail = stats.no_picture_at_end()
    if tail is None:
        return _at(stats, stats.last_picture)
    until = "the end" if stats.reading_stopped is None else "the car stopped reading"
    return f"{_at(stats, stats.last_picture)}, {tail:.3f} s before {until}"


def _counts(counter, order):
    names = [n for n in order if n in counter] + sorted(n for n in counter if n not in order)
    return ", ".join(f"{n} {counter[n]}" for n in names) or "nothing"


FROM_PHONE = ("AppStatus", "PHONE_INFO", "UPDATE_NOTIFY", "VIDEO_SUP_RSP", "SPEECH_ARGS", "LAND_MODE_RSP",
              "HEARTBEAT", "WhitelistAppOn", "video config", "video")
TO_PHONE = ("CAR_INFO", "VIDEO_SUP_REQ", "VIDEO_ARGS", "VIDEO_CTRL", "KEY_FRAME_REQ", "BT_ADDR", "HEARTBEAT",
            "touch down", "touch move", "touch up")


def render(stats, scenario_name):
    """The report as text, one fact per line."""
    s = stats
    if s.accessory_started is None:
        start = "the phone was already an accessory, so times count from the start of this run"
    else:
        start = "AOA request 53 sent at 0.000 s"
    header = s.video_header
    if header:
        video = (f"{header['width']}x{header['height']}, frame rate {header['frame_rate']}, "
                 f"bit rate {header['bit_rate']}, interval {header['frame_interval']}")
    else:
        video = "none"
    seconds = s.interval_sum
    lines = [
        f"Fake car report: {scenario_name}",
        f"  accessory start        {start}",
        f"  first phone message    {_at(s, s.first_message)}" + (f" ({s.first_message_name})" if s.first_message_name else ""),
        f"  first video frame      {_at(s, s.first_video)}",
        f"  first picture          {_at(s, s.first_picture)}",
        f"  video header           {video}",
        f"  pictures               {s.pictures} ({s.key_pictures} key frames)",
        f"  frames per second      {s.frames_per_second():.1f} (over {seconds:.1f} s of video)",
        f"  longest gap            {s.longest_gap:.3f} s" + (f", after {_at(s, s.longest_gap_at)}" if s.longest_gap_at is not None else ""),
        f"  last picture           {_last_picture(s)}",
        f"  video bytes            {s.video_bytes}" + (f" ({s.video_bytes * 8 / seconds / 1e6:.2f} Mbit/s)" if seconds > 0 else ""),
        f"  USB bytes              {s.bytes_read} read, {s.bytes_written} written, {s.junk_bytes} junk",
        f"  phone starts           {s.phone_starts}",
        f"  phone to car           {_counts(s.from_phone, FROM_PHONE)}",
        f"  car to phone           {_counts(s.to_phone, TO_PHONE)}",
        f"  writes not taken       {s.writes_not_taken}",
        "  events",
    ]
    lines += [f"    {s.rel(t):9.3f} s  {text}" for t, text in s.events] or ["    none"]
    lines.append(f"  end                    {s.end_reason}" + (f", at {_at(s, s.ended)}" if s.ended is not None else ""))
    return "\n".join(lines)
