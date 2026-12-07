#!/usr/bin/env python3
"""Build isolated source snapshots and enforce the refactoring compatibility gate."""

import argparse
import difflib
import os
from pathlib import Path
import shutil
import struct
import subprocess
import sys
import tempfile
import xml.etree.ElementTree as ET

MODULES = ("common", "excel", "jpa", "word", "pdf", "all", "mybatis-plus", "map-to-sql", "services")
TEST_MODULES = "common,jpa,mybatis-plus,pdf,word,excel"
SUITES = {
    "zh.tools.common.okhttp.OkHttpExecutorTest",
    "zh.tools.common.filterparse.FilterDispatchTest",
    "zh.tools.common.map.FilterMapKotlinTest",
    "zh.tools.common.map.FilterMapMixedSourceTest",
    "zh.tools.jpa.FilterQueryTest",
    "zh.tools.mybatisplus.FilterParserTest",
    "zh.tools.mybatisplus.CommonServiceTest",
    "zh.tools.pdf.PdfUtilTest",
    "zh.tools.word.WordFillExportTest",
    "zh.tools.excel.ExcelExportTest",
}


def run(command, cwd, log):
    with log.open("w") as output:
        result = subprocess.run(command, cwd=cwd, stdout=output, stderr=subprocess.STDOUT)
    if result.returncode:
        tail = "\n".join(log.read_text(errors="replace").splitlines()[-60:])
        raise RuntimeError(f"Command failed ({result.returncode}): {command}\n{tail}\nLog: {log}")


def signatures(classes, javap):
    names = sorted(".".join(path.relative_to(classes).with_suffix("").parts)
                   for path in classes.rglob("*.class"))
    if not names:
        raise RuntimeError(f"No compiled classes: {classes}")
    result = subprocess.run([javap, "-classpath", str(classes), "-protected", "-s", *names],
                            check=True, capture_output=True, text=True)
    return result.stdout


def compare_api(baseline, current, modules, report, javap="javap"):
    differences = []
    for module in modules:
        before = signatures(baseline / module / "target/classes", javap)
        after = signatures(current / module / "target/classes", javap)
        (report / f"{module}-before.txt").write_text(before)
        (report / f"{module}-after.txt").write_text(after)
        if before != after:
            differences.extend(difflib.unified_diff(
                before.splitlines(True), after.splitlines(True),
                fromfile=f"baseline/{module}", tofile=f"current/{module}"))
    (report / "api.diff").write_text("".join(differences))
    if differences:
        raise RuntimeError(f"Public/protected JVM signatures differ; inspect {report / 'api.diff'}")


def check_bytecode(root, modules):
    total = 0
    for module in modules:
        classes = list((root / module / "target/classes").rglob("*.class"))
        if not classes:
            raise RuntimeError(f"No compiled classes for {module}")
        for path in classes:
            header = path.read_bytes()[:8]
            if len(header) != 8 or header[:4] != b"\xca\xfe\xba\xbe":
                raise RuntimeError(f"Invalid class file: {path}")
            major = struct.unpack(">H", header[6:8])[0]
            if major != 52:
                raise RuntimeError(f"Expected Java 8 major 52, got {major}: {path}")
        total += len(classes)
    return total


def check_tests(root, report):
    seen = set()
    total = 0
    for path in root.glob("*/target/surefire-reports/TEST-*.xml"):
        suite = ET.parse(path).getroot()
        cases = suite.findall("testcase")
        if any(case.find(tag) is not None for case in cases for tag in ("failure", "error", "skipped")):
            raise RuntimeError(f"Failed or skipped test cases: {path}")
        if not cases:
            raise RuntimeError(f"Empty test suite: {path}")
        seen.add(suite.attrib["name"])
        total += len(cases)
        destination = report / "tests" / path.parent.parent.parent.name
        destination.mkdir(parents=True, exist_ok=True)
        shutil.copy2(path, destination / path.name)
    missing = SUITES - seen
    if missing:
        raise RuntimeError(f"Expected test suites were not executed: {sorted(missing)}")
    return total


def snapshot_current(root, destination):
    # Only build inputs are copied: no Maven repository, targets or unrelated files.
    paths = subprocess.check_output(
        ["git", "ls-files", "-z", "--cached", "--others", "--exclude-standard"], cwd=root)
    for raw in set(paths.split(b"\0")) - {b""}:
        path = Path(os.fsdecode(raw))
        if not (str(path) == "pom.xml" or
                (path.parts[0] in (*MODULES, "jpa-test", "mybatis-plus-test") and
                 (len(path.parts) == 2 and path.name == "pom.xml" or
                  len(path.parts) > 2 and path.parts[1] == "src"))):
            continue
        source = root / path
        if source.is_file():
            target = destination / path
            target.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(source, target)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--baseline", required=True, help="Explicit trusted Git commit/tag to compare")
    parser.add_argument("--maven", default=os.environ.get("MAVEN", "mvn"), help="Maven executable path")
    parser.add_argument("--offline", action="store_true", help="Use only the existing Maven cache")
    args = parser.parse_args()
    root = Path(__file__).resolve().parent.parent
    baseline = subprocess.check_output(
        ["git", "rev-parse", "--verify", args.baseline + "^{commit}"], cwd=root, text=True).strip()
    report = root / "target/verification"
    report.mkdir(parents=True, exist_ok=True)
    for stale in ("tests", "api.diff", "tests.log", "baseline-compile.log", "current-compile.log"):
        path = report / stale
        if path.is_dir():
            shutil.rmtree(path)
        elif path.exists():
            path.unlink()
    (report / "baseline.txt").write_text(baseline + "\n")
    javap = shutil.which("javap")
    maven = shutil.which(args.maven)
    if not javap or not maven:
        raise RuntimeError("A JDK with javap and Maven are required; set --maven or MAVEN")
    command = [maven, "-B", "-ntp"] + (["-o"] if args.offline else [])
    with tempfile.TemporaryDirectory(prefix="zh-tools-verification-") as temporary:
        before, after = Path(temporary) / "baseline", Path(temporary) / "current"
        before.mkdir()
        after.mkdir()
        archive = Path(temporary) / "baseline.tar"
        # Baseline sources and POMs are executable build inputs: choose trusted refs only.
        subprocess.run(["git", "archive", "--format=tar", f"--output={archive}", baseline,
                        "pom.xml", *MODULES, "jpa-test", "mybatis-plus-test"], cwd=root, check=True)
        subprocess.run(["tar", "-xf", str(archive), "-C", str(before)], check=True)
        snapshot_current(root, after)
        print(f"Baseline: {baseline}\nReports: {report}", flush=True)
        for name, directory in (("baseline", before), ("current", after)):
            goal = "compile" if name == "baseline" else "test-compile"
            print(f"Compiling all modules ({goal}): {name}", flush=True)
            run(command + ["-DskipTests", "clean", goal], directory, report / f"{name}-compile.log")
        compare_api(before, after, MODULES, report, javap)
        count = check_bytecode(after, MODULES)
        print(f"PASS: strict API equality and Java 8 bytecode ({count} classes)", flush=True)
        run(command + ["-pl", TEST_MODULES, "-am", "test"], after, report / "tests.log")
        tests = check_tests(after, report)
        print(f"PASS: {tests} tests, including Java and Kotlin discovery", flush=True)
        print("No install/deploy goals executed; source worktree build outputs were not cleaned.")


if __name__ == "__main__":
    try:
        main()
    except (RuntimeError, subprocess.CalledProcessError, OSError, ET.ParseError) as error:
        print(f"FAIL: {error}", file=sys.stderr)
        sys.exit(1)
