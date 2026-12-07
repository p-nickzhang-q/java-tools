import shutil
import struct
import subprocess
import tempfile
import unittest
from pathlib import Path

import verify


class VerificationTest(unittest.TestCase):
    def setUp(self):
        self.temporary = tempfile.TemporaryDirectory()
        self.addCleanup(self.temporary.cleanup)
        self.root = Path(self.temporary.name)

    def test_bytecode_rejects_newer_java_target(self):
        folder = self.root / "common/target/classes"
        folder.mkdir(parents=True)
        (folder / "Example.class").write_bytes(b"\xca\xfe\xba\xbe" + struct.pack(">HH", 0, 61))
        with self.assertRaisesRegex(RuntimeError, "major 52, got 61"):
            verify.check_bytecode(self.root, ["common"])

    def test_bytecode_accepts_java8(self):
        folder = self.root / "common/target/classes"
        folder.mkdir(parents=True)
        (folder / "Example.class").write_bytes(b"\xca\xfe\xba\xbe" + struct.pack(">HH", 0, 52))
        self.assertEqual(1, verify.check_bytecode(self.root, ["common"]))

    def test_bytecode_rejects_empty_build(self):
        with self.assertRaisesRegex(RuntimeError, "No compiled classes"):
            verify.check_bytecode(self.root, ["common"])

    def write_report(self, name, result=""):
        path = self.root / "common/target/surefire-reports" / f"TEST-{name}.xml"
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(f'<testsuite name="{name}"><testcase name="example">{result}</testcase></testsuite>')

    def test_test_gate_rejects_missing_kotlin_suite(self):
        for name in verify.SUITES - {"zh.tools.common.map.FilterMapKotlinTest"}:
            self.write_report(name)
        with self.assertRaisesRegex(RuntimeError, "FilterMapKotlinTest"):
            verify.check_tests(self.root, self.root / "reports")

    def test_test_gate_rejects_skipped_cases(self):
        self.write_report("ExampleTest", "<skipped/>")
        with self.assertRaisesRegex(RuntimeError, "Failed or skipped"):
            verify.check_tests(self.root, self.root / "reports")

    def test_test_gate_rejects_failed_cases(self):
        self.write_report("ExampleTest", "<failure message=\"assertion failed\"/>")
        with self.assertRaisesRegex(RuntimeError, "Failed or skipped"):
            verify.check_tests(self.root, self.root / "reports")

    def test_test_gate_rejects_empty_suite(self):
        folder = self.root / "common/target/surefire-reports"
        folder.mkdir(parents=True)
        (folder / "TEST-empty.xml").write_text('<testsuite name="Empty"/>')
        with self.assertRaisesRegex(RuntimeError, "Empty test suite"):
            verify.check_tests(self.root, self.root / "reports")

    def test_failed_build_reports_log_and_nonzero_status(self):
        import sys
        log = self.root / "build.log"
        with self.assertRaisesRegex(RuntimeError, "Command failed \\(7\\)"):
            verify.run([sys.executable, "-c", "print('build failed'); exit(7)"], self.root, log)
        self.assertIn("build failed", log.read_text())

    def test_test_gate_requires_and_copies_all_suites(self):
        for name in verify.SUITES:
            self.write_report(name)
        self.assertEqual(len(verify.SUITES), verify.check_tests(self.root, self.root / "reports"))
        self.assertEqual(len(verify.SUITES), len(list((self.root / "reports/tests").rglob("*.xml"))))

    @unittest.skipUnless(shutil.which("javac") and shutil.which("javap"), "JDK required")
    def test_api_gate_detects_changed_method_and_preserves_diff(self):
        for name, return_type in (("before", "int"), ("after", "long")):
            source = self.root / name / "Example.java"
            source.parent.mkdir()
            source.write_text(f"public class Example {{ public {return_type} value() {{ return 1; }} }}")
            classes = source.parent / "common/target/classes"
            classes.mkdir(parents=True)
            subprocess.run(["javac", "--release", "8", "-d", str(classes), str(source)], check=True)
        report = self.root / "reports"
        report.mkdir()
        with self.assertRaisesRegex(RuntimeError, "JVM signatures differ"):
            verify.compare_api(self.root / "before", self.root / "after", ["common"], report)
        self.assertIn("public long value()", (report / "api.diff").read_text())
        verify.compare_api(self.root / "before", self.root / "before", ["common"], report)
        self.assertEqual("", (report / "api.diff").read_text())

    def test_snapshot_uses_working_sources_and_excludes_build_outputs(self):
        subprocess.run(["git", "init", "-q", str(self.root)], check=True)
        (self.root / ".gitignore").write_text("target/\n")
        (self.root / "pom.xml").write_text("old")
        subprocess.run(["git", "add", "."], cwd=self.root, check=True)
        (self.root / "pom.xml").write_text("current")
        source = self.root / "common/src/test/kotlin/NewTest.kt"
        source.parent.mkdir(parents=True)
        source.write_text("new untracked test")
        generated = self.root / "common/target/classes/Old.class"
        generated.parent.mkdir(parents=True)
        generated.write_text("stale")
        destination = self.root / "snapshot"
        verify.snapshot_current(self.root, destination)
        self.assertEqual("current", (destination / "pom.xml").read_text())
        self.assertEqual("new untracked test", (destination / source.relative_to(self.root)).read_text())
        self.assertFalse((destination / "common/target").exists())


if __name__ == "__main__":
    unittest.main()
