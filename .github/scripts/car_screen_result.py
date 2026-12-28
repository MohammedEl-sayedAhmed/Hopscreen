"""Decides if a run of the car screen checks passed (AgDR-0030).

`am instrument` ends with status 0 also after a crash, so its output decides. A run passes only when the program wrote
its last line, `END sections=pages,touch passed=12 failed=0`, when the PASS and FAIL lines before it agree with these
numbers, and when nothing failed. Everything else is a failure: a FAIL line, a crash, a hang, or no output at all.
A WARN line fails nothing. It becomes a warning on the page of the run, so that a person sees it.

  python3 .github/scripts/car_screen_result.py CHECKS_LOG

Exit status: 0 when the run passed, 1 when it did not.
"""
import re
import sys
from pathlib import Path

END = re.compile(r"END sections=(\S*) passed=(\d+) failed=(\d+)")


def problems(text):
    """The reasons why this output is not a pass. An empty list is a pass."""
    lines = text.splitlines()
    passed = sum(line.startswith("PASS ") for line in lines)
    failures = [line for line in lines if line.startswith("FAIL ")]
    found = list(failures)
    if "INSTRUMENTATION_FAILED" in text or "shortMsg=" in text or "INSTRUMENTATION_ABORTED" in text:
        found.append("The app crashed, or Android could not start the program.")
    ends = [match for match in map(END.fullmatch, lines) if match]
    if len(ends) != 1:
        found.append("The program did not reach its end." if not ends else "The output has more than one end.")
        return found
    if not ends[0][1]:
        found.append("No section ran.")
    if passed == 0:
        found.append("No check passed.")
    if (passed, len(failures)) != (int(ends[0][2]), int(ends[0][3])):
        found.append(f"The output has {passed} PASS and {len(failures)} FAIL lines, but the program counted {ends[0][2]} and {ends[0][3]}.")
    return found


def main(path):
    file = Path(path)
    text = file.read_text(encoding="utf-8", errors="replace") if file.exists() else ""
    for line in text.splitlines():
        if line.startswith("WARN "):
            print("::warning title=Car screen::" + line.removeprefix("WARN ").replace("%", "%25"))
    found = problems(text)
    if found:
        print("\nThe car screen checks FAILED:")
        for line in found:
            print(f"  {line}")
        return 1
    print("\nThe car screen checks passed.")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1]))
