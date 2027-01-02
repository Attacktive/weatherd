import json
import os
import select
import shlex
import shutil
import signal
import subprocess
import sys
import tempfile
import time
import unittest
from contextlib import suppress
from pathlib import Path


class StaticGateTest(unittest.TestCase):
	def setUp(self):
		directory = tempfile.TemporaryDirectory()
		self.addCleanup(directory.cleanup)
		self.root = Path(directory.name)
		self.diagnostics = self.root / "weatherd-ci"
		scripts = self.root / "scripts/ci"
		scripts.mkdir(parents=True)
		for name in ("overlap-test-gate.sh", "ci_metrics.py"):
			shutil.copy2(Path(__file__).parent / name, scripts / name)

		self.environment = dict(os.environ, RUNNER_TEMP=str(self.root), GITHUB_STEP_SUMMARY=str(self.root / "step-summary.md"), PATH=str(Path(sys.executable).parent) + os.pathsep + os.environ["PATH"])
		self.command = ["bash", "scripts/ci/overlap-test-gate.sh", "static"]

	def worker(self, body):
		gradle = self.root / "gradlew"
		gradle.write_text("#!/bin/bash\necho '> Task :app:lint FROM-CACHE' >&2\n" + body + "\n")
		gradle.chmod(0o755)

	def report(self):
		subprocess.run(["python3", "scripts/ci/ci_metrics.py", "report", "--no-instrumentation"], cwd=self.root, env=self.environment, capture_output=True, timeout=3, check=True)

		return json.loads((self.diagnostics / "summary.json").read_text())

	def test_gradle_exit_status_and_task_metrics_survive_logging(self):
		for status in (0, 17):
			with self.subTest(status=status):
				self.worker(f"exit {status}")
				result = subprocess.run(self.command, cwd=self.root, env=self.environment, capture_output=True, timeout=5)
				self.assertEqual(result.returncode, status, result.stderr)
				self.assertIn(b"> Task :app:lint FROM-CACHE", result.stdout)
				self.assertEqual((self.diagnostics / "static.log").read_bytes(), result.stdout)

				summary = self.report()
				self.assertEqual(summary["gradle"]["static"]["cache_hits"], 1)
				self.assertIsNotNone(summary["phases_seconds"]["Gradle static/build gate"])

	def test_stalled_worker_times_out_with_partial_log(self):
		self.worker("exec sleep 30")
		self.environment["WEATHERD_STATIC_TIMEOUT_SECONDS"] = "1"
		result = subprocess.run(self.command, cwd=self.root, env=self.environment, capture_output=True, timeout=5)
		self.assertEqual(result.returncode, 124, result.stderr)
		self.assertEqual(self.report()["gradle"]["static"]["cache_hits"], 1)

	def test_watchdog_kills_worker_ignoring_sigterm_and_keeps_partial_log(self):
		self.worker("trap '' TERM\necho $$ > worker.pid\nexec sleep 30")
		self.environment["WEATHERD_STATIC_TIMEOUT_SECONDS"] = "1"
		with subprocess.Popen(self.command, cwd=self.root, env=self.environment, stdout=subprocess.PIPE, stderr=subprocess.PIPE, start_new_session=True) as gate:
			try:
				_, stderr = gate.communicate(timeout=12)
				self.assertNotEqual(gate.returncode, 0, stderr)

				# SIGKILL can take out the worker's parent before it reaps the worker.
				pid = int((self.root / "worker.pid").read_text())
				deadline = time.monotonic() + 2
				with suppress(ProcessLookupError):
					while time.monotonic() < deadline:
						os.kill(pid, 0)
						time.sleep(0.05)

					self.fail(f"Worker {pid} survived watchdog escalation")
			finally:
				with suppress(ProcessLookupError):
					os.killpg(gate.pid, signal.SIGKILL)

		self.assertEqual(self.report()["gradle"]["static"]["cache_hits"], 1)

	def test_worker_killed_before_completion_fails_gate(self):
		self.worker("kill -KILL $$")
		result = subprocess.run(self.command, cwd=self.root, env=self.environment, capture_output=True, timeout=5)
		self.assertEqual(result.returncode, 137, result.stderr)
		self.assertEqual(self.report()["gradle"]["static"]["cache_hits"], 1)

	def test_cancel_during_live_output_stops_worker_and_preserves_evidence(self):
		self.worker("echo $$ > worker.pid\necho ready\nexec sleep 30")
		with subprocess.Popen(self.command, cwd=self.root, env=self.environment, stdout=subprocess.PIPE, stderr=subprocess.PIPE, start_new_session=True, bufsize=0) as gate:
			try:
				self.assertTrue(select.select([gate.stdout], [], [], 3)[0])
				self.assertIn(b"> Task :app:lint", gate.stdout.readline())
				self.assertTrue(select.select([gate.stdout], [], [], 3)[0])
				self.assertEqual(gate.stdout.readline(), b"ready\n")

				pid = int((self.root / "worker.pid").read_text())
				gate.terminate()
				gate.communicate(timeout=5)
				self.assertNotEqual(gate.returncode, 0)

				with self.assertRaises(ProcessLookupError):
					os.kill(pid, 0)
			finally:
				if gate.poll() is None:
					os.killpg(gate.pid, signal.SIGKILL)

		summary = self.report()
		self.assertEqual(summary["gradle"]["static"]["cache_hits"], 1)
		self.assertIsNone(summary["phases_seconds"]["Gradle static/build gate"])

	def test_incomplete_static_gate_blocks_instrumentation(self):
		self.worker("exit 0")
		result = subprocess.run(["bash", "scripts/ci/overlap-test-gate.sh", "instrumentation"], cwd=self.root, env=self.environment, capture_output=True, timeout=3)
		self.assertNotEqual(result.returncode, 0)
		self.assertFalse((self.diagnostics / "instrumentation-start.json").exists())

	def test_watchdog_startup_failure_does_not_reuse_previous_results(self):
		self.worker("exit 0")
		subprocess.run(self.command, cwd=self.root, env=self.environment, capture_output=True, timeout=5, check=True)
		self.environment["WEATHERD_STATIC_TIMEOUT_SECONDS"] = "invalid"
		result = subprocess.run(self.command, cwd=self.root, env=self.environment, capture_output=True, timeout=5)
		self.assertNotEqual(result.returncode, 0)

		summary = self.report()
		self.assertEqual(summary["gradle"]["static"]["outcomes"], {})
		self.assertIsNone(summary["phases_seconds"]["Gradle static/build gate"])

	def test_missing_log_and_markers_report_unknown(self):
		summary = self.report()
		self.assertIsNone(summary["phases_seconds"]["Gradle static/build gate"])
		self.assertIsNone(summary["gradle"]["static"]["cache_hit_rate"])

	def test_static_gate_forwards_optional_jvm_args_without_splitting(self):
		self.environment.pop("WEATHERD_GRADLE_JVMARGS", None)
		self.environment.pop("WEATHERD_KOTLIN_DAEMON_JVMARGS", None)
		self.worker('printf "%s\\n" "$@" > gradlew.args\nexit 0')
		result = subprocess.run(self.command, cwd=self.root, env=self.environment, capture_output=True, timeout=5)
		self.assertEqual(result.returncode, 0, result.stderr)

		default_args = (self.root / "gradlew.args").read_text().splitlines()
		self.assertFalse(any(arg.startswith("-Dorg.gradle.jvmargs=") for arg in default_args))
		self.assertFalse(any(arg.startswith("-Pkotlin.daemon.jvmargs=") for arg in default_args))

		self.environment["WEATHERD_GRADLE_JVMARGS"] = "-Xmx6g -Dfile.encoding=UTF-8"
		self.environment["WEATHERD_KOTLIN_DAEMON_JVMARGS"] = "-Xmx2048m"
		result = subprocess.run(self.command, cwd=self.root, env=self.environment, capture_output=True, timeout=5)
		self.assertEqual(result.returncode, 0, result.stderr)

		forwarded_args = (self.root / "gradlew.args").read_text().splitlines()
		self.assertIn("-Dorg.gradle.jvmargs=-Xmx6g -Dfile.encoding=UTF-8", forwarded_args)
		self.assertIn("-Pkotlin.daemon.jvmargs=-Xmx2048m", forwarded_args)
		self.assertLess(forwarded_args.index("-Dorg.gradle.jvmargs=-Xmx6g -Dfile.encoding=UTF-8"), forwarded_args.index("test"))
		self.assertLess(forwarded_args.index("-Pkotlin.daemon.jvmargs=-Xmx2048m"), forwarded_args.index("test"))


class CiGateTest(unittest.TestCase):
	def test_monitor_and_logcat_are_reaped_on_success_and_failure(self):
		for connected_status in (0, 17):
			with self.subTest(connected_status=connected_status), tempfile.TemporaryDirectory() as directory:
				root = Path(directory)
				scripts = root / "scripts/ci"
				scripts.mkdir(parents=True)
				for name in ("overlap-test-gate.sh", "ci_metrics.py"):
					shutil.copy2(Path(__file__).parent / name, scripts / name)

				bin_directory = root / "bin"
				bin_directory.mkdir()
				python = bin_directory / "python3"
				python.write_text(f'#!/bin/sh\nexec {shlex.quote(sys.executable)} "$@"\n')
				python.chmod(0o755)
				adb = bin_directory / "adb"
				adb.write_text(
					'#!/usr/bin/env python3\n'
					'import os, pathlib, sys, time\n'
					'if "logcat" in sys.argv:\n'
					'    (pathlib.Path(os.environ["RUNNER_TEMP"]) / "logcat.pid").write_text(str(os.getpid()))\n'
					'    time.sleep(60)\n'
					'else:\n'
					'    print("boot=1")\n'
				)

				adb.chmod(0o755)
				gradle = root / "gradlew"
				gradle.write_text(
					'#!/usr/bin/env python3\n'
					'import os, pathlib, sys, time\n'
					'if ":app:connectedDebugAndroidTest" in sys.argv:\n'
					'    for attempt in range(250):\n'
					'        if (pathlib.Path(os.environ["RUNNER_TEMP"]) / "logcat.pid").exists():\n'
					'            sys.exit(int(os.environ["CONNECTED_STATUS"]))\n'
					'        time.sleep(0.02)\n'
					'    sys.exit(99)\n'
				)

				gradle.chmod(0o755)
				environment = dict(os.environ, RUNNER_TEMP=str(root), PATH=str(bin_directory) + os.pathsep + os.environ["PATH"], CONNECTED_STATUS=str(connected_status))
				subprocess.run(["bash", "scripts/ci/overlap-test-gate.sh", "static"], cwd=root, env=environment, check=True, capture_output=True, timeout=10)
				invocation = subprocess.Popen(["bash", "scripts/ci/overlap-test-gate.sh", "instrumentation"], cwd=root, env=environment, stdout=subprocess.PIPE, stderr=subprocess.PIPE, start_new_session=True)
				try:
					stdout, stderr = invocation.communicate(timeout=15)
					self.assertEqual(invocation.returncode, connected_status, (stdout, stderr))
					logcat_pid = int((root / "logcat.pid").read_text())
					with self.assertRaises(ProcessLookupError):
						os.kill(logcat_pid, 0)
				finally:
					try:
						os.killpg(invocation.pid, signal.SIGTERM)
					except ProcessLookupError:
						pass

					invocation.wait(timeout=10)


if __name__ == "__main__":
	unittest.main()
