"""Run the standalone editor-engine and session regression tests using a JDK."""
import json
import os
from pathlib import Path
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]


def verify_reports(outputs):
    expected = {
        "automatic": (4, 2, 2), "typed-balanced": (2, 8, 4), "typed-steady": (2, 8, 1),
        "typed-fast": (2, 16, 1), "rotation": (6, 24, 3), "stop": (0, 0, 0),
        "manual": (0, 0, 0), "oversized": (0, 0, 0),
    }
    for case, counts in expected.items():
        folder = outputs / case
        [report_file] = folder.glob("activity-lab-*-report.json")
        report = json.loads(report_file.read_text(encoding="utf-8"))
        assert report["type"] == "LOCAL_SYNTHETIC_TEST_REPORT"
        assert report["simulated_mode"] == 'Test "mode"\\local\nrotation'
        assert report["interval_seconds"] == 15
        assert tuple(report["synthetic_" + field] for field in ("steps", "additions", "deletions")) == counts
        if case == "automatic":
            assert report["behavior"] == "automatic" and "pattern" not in report and "typing_style" not in report
        else:
            assert report["behavior"] == "typed" and report["typing_style"] in ("character", "instant")
            assert report["pattern"]
        for entry in report["files"]:
            file = folder / entry["name"]
            assert file.parent == folder and file.is_file(), file
            if entry["language"] == "JSON":
                contents = json.loads(file.read_text(encoding="utf-8"))
                size = {"automatic": 0, "typed-balanced": 4, "typed-steady": 7, "typed-fast": 15, "rotation": 7}[case]
                assert len(contents["entries"]) == size, case


def main():
    with tempfile.TemporaryDirectory(prefix="activity-lab-java-tests-") as temporary:
        staging = Path(temporary)
        classes = staging / "classes"
        outputs = staging / "outputs"
        classes.mkdir()
        outputs.mkdir()
        core = ROOT / "src" / "lab" / "activity"
        sources = [core / name for name in ("Catalog.java", "Engine.java", "SessionRun.java")]
        sources.extend(ROOT / "tests" / name for name in ("EngineTest.java", "SessionTest.java"))
        subprocess.run(["java", "-m", "jdk.compiler/com.sun.tools.javac.Main", "-encoding", "UTF-8",
                        "-d", str(classes), *map(str, sources)], check=True)
        cp = os.pathsep.join(map(str, (classes, ROOT / "resources")))
        for test in ("EngineTest", "SessionTest"):
            args = [str(outputs)] if test == "SessionTest" else []
            subprocess.run(["java", "-ea", "-cp", cp, "lab.activity." + test, *args], check=True)
        verify_reports(outputs)
        print("All local JSON reports and saved JSON samples passed validation.")


if __name__ == "__main__":
    main()
