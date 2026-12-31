"""验证发行任务的阶段边界、失败传播与资源采样；不使用签名或联网构建。"""

from pathlib import Path
import os
import selectors
import shutil
import subprocess
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]
DIST = ROOT / "ci/distribution"
sys.path.insert(0, str(DIST))
from release_resources import cgroup_dir, sample  # noqa: E402


class ReleaseResourcesTest(unittest.TestCase):
    def test_metrics_are_numeric_and_do_not_include_arguments(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            proc = Path(tmp) / "proc"
            root = Path(tmp) / "cgroup"
            files = {
                proc / "self/cgroup": "0::/runner/build\n",
                proc / "meminfo": "MemTotal: 16384 kB\nMemAvailable: 2048 kB\nSwapFree: 0 kB\n",
                proc / "vmstat": "nr_free_pages 85000\noom_kill 3\n",
                proc / "pressure/memory": "some avg10=2.10 avg60=0.00 total=9\n",
                proc / "12/comm": "java\n",
                proc / "12/status": "VmRSS: 4096 kB\n",
                proc / "12/cmdline": "private-value",
                proc / "13/comm": "java\n",
                proc / "14/comm": "other\n",
                proc / "14/status": "VmRSS: 8192 kB\n",
                root / "runner/build/memory.current": "3145728\n",
                root / "runner/build/memory.peak": "5242880\n",
                root / "runner/build/memory.swap.peak": "1048576\n",
                root / "runner/build/memory.max": "max\n",
                root / "runner/build/memory.events": "oom 2\noom_kill 1\n",
            }
            for path, value in files.items():
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_text(value, encoding="utf-8")
            line = sample(proc, cgroup_dir(proc, root))
            for field in ("MemAvailableMiB=2", "SwapFreeMiB=0", "psi_some_avg10=2.10",
                          "system_oom_kill=3", "cgroup_peakMiB=5", "cgroup_swap.peakMiB=1",
                          "cgroup_currentMiB=3", "cgroup_max=max", "events_oom_kill=1",
                          "javaCount=1", "javaRssMiB=4", "javaTopMiB=[12:4]", "diskFreeMiB="):
                self.assertIn(field, line)
            self.assertNotIn("private-value", line)

    def test_unavailable_metrics_are_not_reported_as_zero(self) -> None:
        with tempfile.TemporaryDirectory() as tmp:
            proc = Path(tmp)
            self.assertIsNone(cgroup_dir(proc, proc))
            line = sample(proc, None)
            for name in ("MemAvailable", "SwapFree", "psi_", "system_oom_kill", "events_oom", "cgroup_"):
                self.assertNotIn(name, line)


@unittest.skipUnless(sys.platform == "linux", "仅在 Linux 执行发行脚本")
class ReleaseGradleTest(unittest.TestCase):
    def run_tasks(self, *tasks: str, fail: str = "") -> tuple[int, list[list[str]]]:
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            (root / "ci/distribution").mkdir(parents=True)
            shutil.copy(DIST / "release_resources.py", root / "ci/distribution")
            wrapper = root / "gradlew"
            wrapper.write_text(
                '#!/bin/bash\nprintf "%s\\t" "$@" >> calls\necho >> calls\n'
                'if [[ "$1" == "$FAIL_TASK" ]]; then exit 37; fi\n',
                encoding="utf-8",
            )
            wrapper.chmod(0o700)
            result = subprocess.run(
                ["bash", str(DIST / "run_release_gradle.sh"), *tasks], cwd=root,
                env={"PATH": os.environ["PATH"], "FAIL_TASK": fail}, timeout=8,
                capture_output=True, text=True,
            )
            self.assertEqual(result.stderr, "")
            return result.returncode, [
                line.strip().split("\t") for line in (root / "calls").read_text().splitlines()
            ]

    def test_monitor_flushes_final_sample_on_termination(self) -> None:
        with subprocess.Popen(
            [sys.executable, "-B", str(DIST / "release_resources.py")],
            stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True,
            env={"PATH": os.environ["PATH"]},
        ) as process:
            try:
                with selectors.DefaultSelector() as selector:
                    selector.register(process.stdout, selectors.EVENT_READ)
                    self.assertTrue(selector.select(timeout=8), "采样器未及时输出首个样本")
                self.assertTrue(process.stdout.readline().startswith("[release-resources] "))
                process.terminate()
                output, errors = process.communicate(timeout=5)
                self.assertEqual((process.returncode, errors), (0, ""))
                self.assertIn("[release-resources] final ", output)
            finally:
                if process.poll() is None:
                    process.kill()
                    process.communicate()

    def test_lint_and_package_have_separate_bounded_invocations(self) -> None:
        for task in (":app:verifyCiPreviewRelease", ":app:bundleRelease"):
            code, calls = self.run_tasks(task)
            self.assertEqual(code, 0)
            self.assertEqual([args[0] for args in calls], [":app:lintVitalRelease", task])
            for args in calls:
                for option in ("--no-daemon", "--no-parallel", "--max-workers=2",
                               "-Pkotlin.compiler.execution.strategy=in-process"):
                    self.assertIn(option, args)
                self.assertTrue(any(arg.startswith("-Dorg.gradle.jvmargs=-Xmx6144m ") for arg in args))
                self.assertNotIn("-x", args)
                self.assertNotIn("--exclude-task", args)

    def test_lint_failure_blocks_packaging_and_preserves_status(self) -> None:
        code, calls = self.run_tasks(":app:verifyCiPreviewRelease", fail=":app:lintVitalRelease")
        self.assertEqual((code, len(calls)), (37, 1))

    def test_packaging_failure_is_not_masked_by_monitor_exit(self) -> None:
        code, calls = self.run_tasks(":app:verifyCiPreviewRelease", fail=":app:verifyCiPreviewRelease")
        self.assertEqual((code, len(calls)), (37, 2))

    def test_regression_tasks_stay_together_without_another_lint_run(self) -> None:
        tasks = [":app:testDebugUnitTest", ":app:compileDebugAndroidTestKotlin",
                 ":app:compileDebugAndroidTestJavaWithJavac"]
        code, calls = self.run_tasks(*tasks)
        self.assertEqual((code, len(calls)), (0, 1))
        self.assertEqual(calls[0][:len(tasks)], tasks)
