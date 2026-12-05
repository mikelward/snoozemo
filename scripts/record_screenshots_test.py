#!/usr/bin/env python3
"""Tests scripts/record_screenshots.py against throwaway trees and this one.

The same file in every Android app that records screenshots: change them all.

Its failure mode is a class silently left unrecorded, so each case asserts
exactly which classes it finds, and the recording cases run a stand-in
`gradlew` that logs what it was asked to run.

Standard library only. Run it directly:
    python3 scripts/record_screenshots_test.py
"""

import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

REPO = Path(__file__).resolve().parent.parent
SCRIPT = REPO / "scripts" / "record_screenshots.py"


def run(repo, *args):
    return subprocess.run(
        [sys.executable, str(SCRIPT), "--repo", str(repo), *args],
        capture_output=True,
        text=True,
        check=False,
    )


class RecordScreenshotsTest(unittest.TestCase):

    def tree(self, classes=()):
        root = Path(self.enterContext(tempfile.TemporaryDirectory()))
        tests = root / "app/src/test/kotlin/app/example"
        tests.mkdir(parents=True)
        for name in classes:
            self.write(root, f"app/src/test/kotlin/app/example/{name}.kt", f"package app.example\n\nclass {name} {{\n}}\n")
        return root

    def write(self, root, path, text):
        file = root / path
        file.parent.mkdir(parents=True, exist_ok=True)
        file.write_text(text)

    def listed(self, root):
        result = run(root, "--list")
        self.assertEqual(0, result.returncode, result.stdout + result.stderr)
        return [line.split()[1] for line in result.stdout.splitlines()]

    def test_every_screenshot_class_is_listed_and_nothing_else(self):
        root = self.tree(["MainScreenScreenshotTest", "WelcomeScreenshotTest", "ViewModelTest"])

        self.assertEqual(
            ["app.example.MainScreenScreenshotTest", "app.example.WelcomeScreenshotTest"],
            self.listed(root),
        )

    def test_a_class_is_found_whatever_its_file_is_called(self):
        root = self.tree(["MainScreenScreenshotTest"])
        self.write(root, "app/src/test/kotlin/app/example/More.kt", "package app.example\n\nclass NewScreenshotTest\n\nclass Helper\n")

        self.assertIn("app.example.NewScreenshotTest", self.listed(root))

    def test_a_commented_out_or_quoted_class_is_not_listed(self):
        root = self.tree(["MainScreenScreenshotTest"])
        self.write(
            root,
            "app/src/test/kotlin/app/example/Docs.kt",
            "package app.example\n\n"
            "// class GoneScreenshotTest\n"
            "/* class OldScreenshotTest { /* nested */ } */\n"
            "/** Like class ExampleScreenshotTest. */\n"
            'class Docs {\n    val a = "class OtherScreenshotTest"\n    val q = \'"\'\n'
            '    val b = """\n        class ThirdScreenshotTest\n    """\n}\n',
        )

        self.assertEqual(["app.example.MainScreenScreenshotTest"], self.listed(root))

    def test_an_abstract_base_is_not_listed(self):
        # Gradle finds no tests in it and fails the run.
        root = self.tree(["MainScreenScreenshotTest"])
        self.write(root, "app/src/test/kotlin/app/example/Base.kt", "package app.example\n\nabstract class BaseScreenshotTest\n")
        self.write(root, "app/src/test/kotlin/app/example/Internal.kt", "package app.example\n\nabstract internal class InternalScreenshotTest\n")

        self.assertEqual(["app.example.MainScreenScreenshotTest"], self.listed(root))

    def test_an_abstract_member_does_not_hide_the_next_class(self):
        root = self.tree()
        self.write(
            root,
            "app/src/test/kotlin/app/example/Pair.kt",
            "package app.example\n\nabstract class Base { abstract val x: Int }\nclass PairScreenshotTest\n",
        )

        self.assertEqual(["app.example.PairScreenshotTest"], self.listed(root))

    def test_debug_and_java_suites_are_listed_and_another_variant_is_not(self):
        root = self.tree(["MainScreenScreenshotTest"])
        self.write(root, "app/src/testDebug/kotlin/app/example/D.kt", "package app.example\n\nclass DebugOnlyScreenshotTest\n")
        self.write(root, "app/src/test/java/app/example/J.java", "package app.example;\n\npublic class JavaScreenshotTest {}\n")
        # The debug task cannot record a release-only suite (Codex, PR #322).
        self.write(root, "app/src/testRelease/kotlin/app/example/R.kt", "package app.example\n\nclass ReleaseOnlyScreenshotTest\n")

        self.assertEqual(
            [
                "app.example.DebugOnlyScreenshotTest",
                "app.example.JavaScreenshotTest",
                "app.example.MainScreenScreenshotTest",
            ],
            self.listed(root),
        )

    def test_each_module_lists_its_own_classes(self):
        root = self.tree(["PhoneScreenshotTest"])
        self.write(root, "wear/src/test/kotlin/app/example/W.kt", "package app.example\n\nclass WatchScreenshotTest\n")
        self.write(root, ".hidden/src/test/kotlin/app/example/H.kt", "package app.example\n\nclass HiddenScreenshotTest\n")

        result = run(root, "--list")

        self.assertEqual(
            ["app app.example.PhoneScreenshotTest", "wear app.example.WatchScreenshotTest"],
            result.stdout.splitlines(),
        )

    def test_finding_no_classes_fails_rather_than_recording_nothing(self):
        result = run(self.tree(["ViewModelTest"]), "--list")

        self.assertEqual(1, result.returncode)
        self.assertIn("::error::No *ScreenshotTest classes found", result.stdout)

    def fake_gradle(self, root, fail_on=""):
        gradlew = root / "gradlew"
        gradlew.write_text(
            "#!/bin/sh\n"
            'echo "$*" >> gradle-calls.txt\n'
            f'case "$*" in *"{fail_on or "@@never@@"}"*) exit 3;; esac\n'
        )
        gradlew.chmod(0o755)

    def test_classes_are_recorded_in_batches_of_five_per_module(self):
        root = self.tree([f"{letter}ScreenshotTest" for letter in "ABCDEFG"])
        self.write(root, "wear/src/test/kotlin/app/example/W.kt", "package app.example\n\nclass WatchScreenshotTest\n")
        self.fake_gradle(root)

        result = run(root)

        self.assertEqual(0, result.returncode, result.stdout + result.stderr)
        tests = lambda letters: " ".join(f"--tests app.example.{l}ScreenshotTest" for l in letters)
        self.assertEqual(
            [
                f":app:testDebugUnitTest {tests('ABCDE')} -Proborazzi.test.record=true",
                f":app:testDebugUnitTest {tests('FG')} -Proborazzi.test.record=true",
                ":wear:testDebugUnitTest --tests app.example.WatchScreenshotTest -Proborazzi.test.record=true",
            ],
            (root / "gradle-calls.txt").read_text().splitlines(),
        )
        self.assertIn("Recorded 8 screenshot classes.", result.stdout)

    def test_a_batch_size_of_one_records_each_class_in_its_own_run(self):
        root = self.tree(["AScreenshotTest", "BScreenshotTest"])
        self.fake_gradle(root)

        result = run(root, "--batch-size", "1")

        self.assertEqual(0, result.returncode, result.stdout + result.stderr)
        self.assertEqual(
            [
                ":app:testDebugUnitTest --tests app.example.AScreenshotTest -Proborazzi.test.record=true",
                ":app:testDebugUnitTest --tests app.example.BScreenshotTest -Proborazzi.test.record=true",
            ],
            (root / "gradle-calls.txt").read_text().splitlines(),
        )

    def test_a_batch_size_below_one_is_refused(self):
        result = run(self.tree(["AScreenshotTest"]), "--batch-size", "0")

        self.assertEqual(2, result.returncode)
        self.assertIn("must be 1 or more", result.stderr)

    def test_a_failing_batch_stops_the_run_and_names_its_classes(self):
        root = self.tree([f"{letter}ScreenshotTest" for letter in "ABCDEFG"])
        self.fake_gradle(root, fail_on="AScreenshotTest")

        result = run(root)

        self.assertEqual(3, result.returncode)
        self.assertIn("::error::Recording app.example.AScreenshotTest, app.example.BScreenshotTest", result.stdout)
        self.assertNotIn("FScreenshotTest", (root / "gradle-calls.txt").read_text())

    def test_this_repository_has_screenshot_classes_to_record(self):
        result = run(REPO, "--list")

        self.assertEqual(0, result.returncode, result.stdout + result.stderr)
        for line in result.stdout.splitlines():
            module, name = line.split()
            self.assertTrue((REPO / module / "build.gradle.kts").is_file(), line)
            self.assertTrue(name.endswith("ScreenshotTest"), line)


if __name__ == "__main__":
    unittest.main()
