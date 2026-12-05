#!/usr/bin/env python3
"""Records every screenshot class the test sources declare.

CI's screenshot job runs this over every `*ScreenshotTest` class in any
module (`app`, `wear`, ...), so a new or renamed class records without a
workflow change. The job takes
this script from the workflow's own revision (main, under
pull_request_target) and the classes from the tree it records, so a pull
request's own classes are recorded by a script it cannot edit.

Classes are recorded in batches of up to five per Gradle run, in name
order within each module. Each run pays its own configuration phase, test
JVM start and Robolectric sandbox init, about 10 of the 12-19 seconds a
one-class run takes, so batching cuts the job's billed minutes. Batches
rather than one run on purpose: a batch bounds what a cross-class order
dependence could reach and leaves a failure cheap to bisect (`--batch-size
1` records one class per run). The first failing batch stops the run and
its classes are named in an `::error::` line.

Standard library only. Run it directly:
    python3 scripts/record_screenshots.py [--repo DIR] [--list] [--batch-size N]

The same file in every Android app that records screenshots: change them all.
"""

import argparse
import re
import subprocess
import sys
from pathlib import Path

PACKAGE = re.compile(r"^\s*package\s+([\w.]+)", re.MULTILINE)
# `abstract class FooScreenshotTest` is a base, not a suite: Gradle would find
# no tests in it and fail the run.
CLASS = re.compile(
    r"(\babstract\s+(?:(?:public|internal|protected|private)\s+)?)?\bclass\s+([A-Za-z_]\w*)"
)

# The source sets, under each module, that feed `testDebugUnitTest`, and
# only those: a suite in another variant's set cannot be recorded by that
# task (Codex, snoozemo PR #322). Java roots too: Gradle runs a suite from
# either.
TEST_ROOTS = [
    Path("src") / name / language
    for name in ("test", "testDebug")
    for language in ("kotlin", "java")
]

SUFFIX = "ScreenshotTest"
TASK = "testDebugUnitTest"
RECORD = "-Proborazzi.test.record=true"
BATCH_SIZE = 5


def code_only(text):
    """The text with comments and string literals blanked out.

    So a commented-out `class GoneScreenshotTest` after a rename, or a KDoc
    or string mentioning one, is not read as a declaration (Codex, PR #322).
    Handles `//` and nested `/* */` comments, `"…"` and `\"\"\"…\"\"\"`
    strings, and char literals, which is all the declaration scan needs: it
    only has to know which `class` keywords are code.
    """
    out = []
    i, n = 0, len(text)
    while i < n:
        if text.startswith("//", i):
            end = text.find("\n", i)
            i = n if end < 0 else end
        elif text.startswith("/*", i):
            depth, i = 1, i + 2
            while i < n and depth:
                if text.startswith("/*", i):
                    depth, i = depth + 1, i + 2
                elif text.startswith("*/", i):
                    depth, i = depth - 1, i + 2
                else:
                    i += 1
            out.append(" ")
        elif text.startswith('"""', i):
            end = text.find('"""', i + 3)
            i = n if end < 0 else end + 3
            out.append(" ")
        elif text[i] in "\"'":
            # A string or a char literal, so `'"'` cannot open a fake string.
            quote, i = text[i], i + 1
            while i < n and text[i] not in quote + "\n":
                i += 2 if text[i] == "\\" else 1
            i += 1
            out.append(" ")
        else:
            out.append(text[i])
            i += 1
    return "".join(out)


def declared_classes(test_roots):
    """Every class the Kotlin and Java test sources declare, fully qualified.

    Read from each file's `package` and `class` declarations rather than
    derived from file names: Kotlin does not tie a class to a file of the
    same name, and Gradle's `--tests` matches the class (Codex, PR #322).
    """
    declared = set()
    sources = (p for root in test_roots for p in root.rglob("*") if p.suffix in (".kt", ".java"))
    for path in sorted(sources):
        text = code_only(path.read_text(encoding="utf-8"))
        package = PACKAGE.search(text)
        prefix = package.group(1) + "." if package else ""
        declared.update(prefix + name for abstract, name in CLASS.findall(text) if not abstract)
    return declared


def screenshot_classes(repo):
    """Every concrete `*ScreenshotTest` class under `repo`, as sorted
    `(module, class)` pairs; a module is a top-level directory."""
    found = []
    for module in sorted(p for p in repo.iterdir() if p.is_dir() and not p.name.startswith(".")):
        roots = [module / root for root in TEST_ROOTS if (module / root).is_dir()]
        found += [(module.name, name) for name in sorted(declared_classes(roots)) if name.endswith(SUFFIX)]
    return found


def batches(classes, size):
    """`classes` split into `(module, names)` runs of at most `size` names,
    one module per run, in the order given."""
    runs = []
    for module, name in classes:
        if runs and runs[-1][0] == module and len(runs[-1][1]) < size:
            runs[-1][1].append(name)
        else:
            runs.append((module, [name]))
    return runs


def record(repo, classes, size):
    """Runs Gradle once per batch of classes in `repo`; returns the exit status."""
    for module, names in batches(classes, size):
        short = ", ".join(name.rsplit(".", 1)[-1] for name in names)
        print(f"::group::Record {short}", flush=True)
        tests = [arg for name in names for arg in ("--tests", name)]
        result = subprocess.run(["./gradlew", f":{module}:{TASK}", *tests, RECORD], cwd=repo, check=False)
        print("::endgroup::", flush=True)
        if result.returncode != 0:
            print(
                f"::error::Recording {', '.join(names)} failed (Gradle exit status {result.returncode}); "
                "the failing class is in the group above."
            )
            return result.returncode
    print(f"Recorded {len(classes)} screenshot classes.")
    return 0


def positive(value):
    number = int(value)
    if number < 1:
        raise argparse.ArgumentTypeError("must be 1 or more")
    return number


def main(argv):
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--repo", default=Path.cwd(), type=Path)
    parser.add_argument("--list", action="store_true", help="print the classes instead of recording them")
    parser.add_argument("--batch-size", default=BATCH_SIZE, type=positive, help="classes per Gradle run")
    args = parser.parse_args(argv)
    try:
        classes = screenshot_classes(args.repo)
    except OSError as error:
        print(f"::error::Cannot read the test sources: {error}")
        return 1
    if not classes:
        # A scan that finds nothing would record nothing and pass.
        print(f"::error::No *{SUFFIX} classes found in any module's {TEST_ROOTS[0]} under {args.repo}; has the layout changed?")
        return 1
    if args.list:
        print("\n".join(f"{module} {name}" for module, name in classes))
        return 0
    return record(args.repo, classes, args.batch_size)


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
