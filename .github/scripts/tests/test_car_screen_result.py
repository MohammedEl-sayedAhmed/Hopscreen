"""Offline tests for car_screen_result.py, for car_screen_checks.sh and for the groups in car-screen.yml."""
import contextlib
import io
import json
import os
import re
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

SCRIPTS = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(SCRIPTS))
import car_screen_result  # noqa: E402

GOOD = """== pages
PASS waiting on 1760 x 720: 0 pixels differ
INFO slow start of the video: 3100 ms
PASS closed on 1760 x 720: 0 pixels differ
END sections=pages passed=2 failed=0

INSTRUMENTATION_CODE: 0
"""
CRASH = """== pages
PASS waiting on 1760 x 720: 0 pixels differ
INSTRUMENTATION_RESULT: shortMsg=Process crashed.
INSTRUMENTATION_CODE: 0
"""


class ProblemsTest(unittest.TestCase):
    def test_a_full_run_without_a_failure_passes(self):
        self.assertEqual(car_screen_result.problems(GOOD), [])

    def test_a_fail_line_fails(self):
        text = GOOD.replace("PASS closed", "FAIL closed").replace("passed=2 failed=0", "passed=1 failed=1")
        self.assertEqual(car_screen_result.problems(text), ["FAIL closed on 1760 x 720: 0 pixels differ"])

    def test_a_crash_fails(self):
        found = car_screen_result.problems(CRASH)
        self.assertIn("The app crashed, or Android could not start the program.", found)
        self.assertIn("The program did not reach its end.", found)

    def test_a_crash_after_the_last_line_fails(self):
        self.assertTrue(car_screen_result.problems(GOOD + "INSTRUMENTATION_RESULT: shortMsg=Process crashed.\n"))

    def test_a_program_that_android_cannot_start_fails(self):
        self.assertTrue(car_screen_result.problems("INSTRUMENTATION_FAILED: io.github.example.test/.CarScreenChecks\n"))

    def test_output_that_stops_early_fails(self):
        cut = GOOD.split("END")[0]
        self.assertEqual(car_screen_result.problems(cut), ["The program did not reach its end."])

    def test_no_output_fails(self):
        self.assertTrue(car_screen_result.problems(""))

    def test_an_end_that_counts_other_lines_fails(self):
        self.assertTrue(car_screen_result.problems(GOOD.replace("passed=2", "passed=3")))
        self.assertTrue(car_screen_result.problems(GOOD.replace("failed=0", "failed=1")))

    def test_a_run_that_checked_nothing_fails(self):
        self.assertTrue(car_screen_result.problems("END sections= passed=0 failed=0\n"))
        self.assertTrue(car_screen_result.problems("END sections=pages passed=0 failed=0\n"))

    def test_checks_that_passed_in_no_section_fail(self):
        self.assertEqual(car_screen_result.problems(GOOD.replace("sections=pages", "sections=")), ["No section ran."])

    def test_two_last_lines_fail(self):
        end = "END sections=pages passed=2 failed=0\n"
        self.assertEqual(car_screen_result.problems(GOOD + end), ["The output has more than one end."])

    def test_a_last_line_with_more_text_is_no_end(self):
        text = GOOD.replace("failed=0", "failed=0 and more")
        self.assertEqual(car_screen_result.problems(text), ["The program did not reach its end."])

    def test_a_program_that_android_stops_fails(self):
        found = car_screen_result.problems(GOOD + "INSTRUMENTATION_ABORTED: System has crashed.\n")
        self.assertEqual(found, ["The app crashed, or Android could not start the program."])

    def test_the_exit_status(self):
        with tempfile.TemporaryDirectory() as folder, contextlib.redirect_stdout(io.StringIO()):
            log = Path(folder) / "checks.log"
            self.assertEqual(car_screen_result.main(log), 1)
            log.write_text(CRASH, encoding="utf-8")
            self.assertEqual(car_screen_result.main(log), 1)
            log.write_text(GOOD, encoding="utf-8")
            self.assertEqual(car_screen_result.main(log), 0)

    def test_a_warning_shows_on_the_page_of_the_run_and_fails_nothing(self):
        with tempfile.TemporaryDirectory() as folder, contextlib.redirect_stdout(io.StringIO()) as output:
            log = Path(folder) / "checks.log"
            log.write_text("WARN 5 % late\n" + GOOD, encoding="utf-8")
            self.assertEqual(car_screen_result.main(log), 0)
        self.assertEqual([line for line in output.getvalue().splitlines() if "::" in line], ["::warning title=Car screen::5 %25 late"])


class GroupsTest(unittest.TestCase):
    def test_each_group_with_one_section_has_a_machine(self):
        workflow = (SCRIPTS.parent / "workflows/car-screen.yml").read_text(encoding="utf-8")
        own = re.search(r"^ +OWN_GROUP: (\S+)$", workflow, re.M)[1].split(",")
        groups = json.loads(re.search(r"^ +group: .*\|\| '(\[.*\])'", workflow, re.M)[1])
        # "rest" leaves out the sections of OWN_GROUP, so a name that is missing in the matrix would run nowhere.
        self.assertEqual(sorted(groups), sorted(["pages", "rest", *own]))


class ScriptTest(unittest.TestCase):
    """The script with a made-up adb. Without another one, the adb never answers."""

    def run_script(self, *arguments, adb_script="exit 1", **env):
        with tempfile.TemporaryDirectory() as folder:
            adb = Path(folder) / "adb"
            adb.write_text(f"#!/bin/sh\n{adb_script}\n", encoding="utf-8")
            adb.chmod(0o755)
            env = {**os.environ, "PATH": f"{folder}:{os.environ['PATH']}", **env}
            command = ["bash", str(SCRIPTS / "car_screen_checks.sh"), f"{folder}/out", *arguments]
            return subprocess.run(command, env=env, capture_output=True, text=True, timeout=30)

    def test_it_never_runs_on_a_phone(self):
        for serial in ("R5CT0000000", "192.0.2.1:5555", "emulator-5554x"):
            result = self.run_script(SERIAL=serial)
            self.assertEqual(result.returncode, 2, result.stdout)
            self.assertIn("is not an emulator", result.stdout)

    def test_it_takes_only_section_names(self):
        for sections in ("pages; id", "only:pages", "except:pages except:touch"):
            self.assertEqual(self.run_script(sections).returncode, 2, sections)
        for sections in ("pages,touch", "except:pages,touch", ""):
            self.assertEqual(self.run_script(sections, BOOT_SECONDS="0").returncode, 1, sections)

    def test_an_emulator_that_does_not_start_fails(self):
        result = self.run_script(BOOT_SECONDS="0")
        self.assertEqual(result.returncode, 1, result.stdout)
        self.assertIn("the emulator did not start", result.stdout)

    def test_a_program_that_hangs_is_stopped(self):
        adb = 'case "$*" in *boot_completed) echo 1;; *loadavg) echo 0.5;; *instrument*) exec sleep 20;; esac'
        result = self.run_script(adb_script=adb, RUN_SECONDS="1")
        self.assertEqual(result.returncode, 1, result.stdout)
        self.assertIn("FAIL the program was stopped after 1 s", result.stdout)


if __name__ == "__main__":
    unittest.main()
