"""Runs the publishing scripts against a copy of the real published repo. Nothing is uploaded.

    python .github/scripts/tests/dry_run.py PUBLISHED_REPO MISSING_MODULES [--old-script FILE]

PUBLISHED_REPO   checkout of the published repo. It is only read.
MISSING_MODULES  text file with one <lang>.<name> per line, removed from the source tree in scenario 4
--old-script     an earlier merge-repo.py whose output must be the same for the old lane
"""

import argparse
import hashlib
import json
import os
import shutil
import subprocess
import sys
import tempfile
from pathlib import Path
from zipfile import ZipFile, ZipInfo

SCRIPTS = Path(__file__).resolve().parents[1]
SOURCE_ROOT = SCRIPTS.parents[1]
sys.path.insert(0, str(SCRIPTS))

import publish_rules as rules  # noqa: E402

INDEX_FILES = ("index.min.json", "index.json", "index.pb", "index.html")
PILOT = "all.mangadex"
OTHER = "en.asurascans"


class Run:
    """A fresh copy of the published repo and the source tree, laid out as in the workflow."""

    def __init__(self, root: Path, published: Path, missing: set[str] = frozenset()):
        shutil.rmtree(root, ignore_errors=True)
        self.main, self.repo = root / "main", root / "repo"
        shutil.copytree(published, self.repo, ignore=shutil.ignore_patterns(".git"))
        shutil.copytree(SCRIPTS, self.main / ".github/scripts", ignore=shutil.ignore_patterns("__pycache__"))
        shutil.copytree(SCRIPTS.parent / "publishing", self.main / ".github/publishing")
        for build_file in SOURCE_ROOT.glob("src/*/*/build.gradle*"):
            if ".".join(build_file.parts[-3:-1]) not in missing:
                target = self.main / build_file.relative_to(SOURCE_ROOT)
                target.parent.mkdir(parents=True)
                shutil.copyfile(build_file, target)
        self.before = self.hashes()

    def hashes(self) -> dict[str, str]:
        files = sorted(path for path in self.repo.rglob("*") if path.is_file())
        return {str(path.relative_to(self.repo)): hashlib.sha256(path.read_bytes()).hexdigest() for path in files}

    def index(self, name: str = rules.OLD_INDEX_NAME) -> dict[str, dict]:
        return {rules.module_of(item["pkg"]): item for item in json.loads((self.repo / name).read_text("utf-8"))}

    def set_list(self, name: str, modules: set[str]) -> None:
        text = "".join(f"{rules.PACKAGE_PREFIX}{module}\n" for module in sorted(modules))
        (self.main / ".github/publishing" / f"{name}.txt").write_text(text)

    def build(self, entries: list[dict], changed: bool) -> None:
        """Stands in for the build: published APKs, with one more file inside when changed."""
        local = self.main / "repo"
        shutil.rmtree(local, ignore_errors=True)
        for folder in ("apk", "icon"):
            (local / folder).mkdir(parents=True)
        published = self.index()
        for entry in entries:
            shutil.copyfile(self.repo / "apk" / published[rules.module_of(entry["pkg"])]["apk"], local / "apk" / entry["apk"])
            shutil.copyfile(self.repo / "icon" / f"{entry['pkg']}.png", local / "icon" / f"{entry['pkg']}.png")
            if changed:
                with ZipFile(local / "apk" / entry["apk"], "a") as apk:
                    apk.writestr(ZipInfo("changed"), entry["version"])
        (local / "index.min.json").write_text(json.dumps(entries, ensure_ascii=False), "utf-8")

    def merge(self, requested: list[str]) -> subprocess.CompletedProcess:
        return self.script("merge-repo.py", self.repo, REQUESTED=json.dumps({"all": False, "modules": requested}))

    def script(self, name: str, folder: Path, *args: str, **env: str) -> subprocess.CompletedProcess:
        outside = {key: value for key, value in os.environ.items() if not key.startswith("GITHUB_")}
        command = [sys.executable, self.main / ".github/scripts" / name, *args]
        return subprocess.run(command, cwd=folder, env=outside | env, capture_output=True, text=True)

    def changes(self) -> dict[str, list[str]]:
        after = self.hashes()
        return {
            "added": sorted(after.keys() - self.before.keys()),
            "removed": sorted(self.before.keys() - after.keys()),
            "changed": sorted(name for name in after.keys() & self.before.keys() if after[name] != self.before[name]),
        }


def bumped(entry: dict, code: int, lib: str = "1.4") -> dict:
    version = f"{lib}.{code % 1000}"
    return entry | {"code": code, "version": version, "apk": f"tachiyomi-{rules.module_of(entry['pkg'])}-v{version}.apk"}


def check(condition: bool, text: str) -> None:
    print(f"  {'ok  ' if condition else 'FAIL'} {text}")
    if not condition:
        sys.exit(f"Dry run failed: {text}")


def succeeded(result: subprocess.CompletedProcess) -> None:
    if result.returncode != 0:
        sys.exit(result.stdout + result.stderr)


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("published", type=Path)
    parser.add_argument("missing", type=Path)
    parser.add_argument("--old-script", type=Path)
    args = parser.parse_args()

    with tempfile.TemporaryDirectory() as folder:
        root = Path(folder)

        def start(missing: set[str] = frozenset()) -> Run:
            return Run(root / "run", args.published, missing)

        run = start()
        published = run.index()
        total = len(published)
        entries = list(published.values())

        def check_packages(run: Run, expected: set[str] = published.keys()) -> None:
            for name in (rules.OLD_INDEX_NAME, rules.NEW_INDEX_NAME):
                found = run.index(name)
                check(found.keys() == expected, f"{len(found)} packages in {name}")
                files = all((run.repo / "apk" / item["apk"]).is_file() for item in found.values())
                icons = all((run.repo / "icon" / f"{item['pkg']}.png").is_file() for item in found.values())
                check(files and icons, f"every APK and icon listed in {name} exists")

        def check_old_script(run: Run, built: list[dict], changed: bool) -> None:
            """The earlier script must write the same old-lane files from the same build."""
            if not args.old_script:
                return
            old = Run(root / "old", args.published)
            shutil.copyfile(args.old_script, old.main / ".github/scripts/merge-repo.py")
            old.build(built, changed)
            succeeded(old.script("merge-repo.py", old.repo, json.dumps([rules.module_of(entry["pkg"]) for entry in built])))
            ours, theirs = run.hashes(), old.hashes()
            ours.pop(rules.NEW_INDEX_NAME)
            check(ours == theirs, f"all {len(theirs)} files are identical to the output of the earlier script")

        print(f"Published now: {total} packages")

        print("1. Nothing changed")
        run.build([], changed=False)
        succeeded(run.merge([]))
        check_packages(run)
        check(run.changes() == {"added": [rules.NEW_INDEX_NAME], "removed": [], "changed": []}, "the only difference is the second index")
        same = (run.repo / rules.NEW_INDEX_NAME).read_bytes() == (run.repo / rules.OLD_INDEX_NAME).read_bytes()
        check(same, "the second index is identical to the first")
        check_old_script(run, [], changed=False)

        print(f"2. One changed extension ({OTHER})")
        run = start()
        update = bumped(published[OTHER], published[OTHER]["code"] + 1)
        run.build([update], changed=True)
        succeeded(run.merge([OTHER]))
        check_packages(run)
        changes = run.changes()
        check(changes["removed"] == [f"apk/{published[OTHER]['apk']}"], f"removed only {published[OTHER]['apk']}")
        check(changes["added"] == [f"apk/{update['apk']}", rules.NEW_INDEX_NAME], f"added only {update['apk']} and the second index")
        check(changes["changed"] == sorted(INDEX_FILES), "changed only the index files")
        check_old_script(run, [update], changed=True)

        print("3a. Full rebuild with the same contents")
        run = start()
        run.build(entries, changed=False)
        succeeded(run.merge([]))
        check_packages(run)
        check(run.changes() == {"added": [rules.NEW_INDEX_NAME], "removed": [], "changed": []}, "the only difference is the second index")
        check_old_script(run, entries, changed=False)

        print("3b. Full rebuild where every APK differs but no version was raised")
        run = start()
        run.build(entries, changed=True)
        result = run.merge([])
        succeeded(result)
        check_packages(run)
        check(run.changes() == {"added": [rules.NEW_INDEX_NAME], "removed": [], "changed": []}, "the only difference is the second index")
        check(result.stdout.count("The published build stays") == total, f"{total} warnings that the published build stays")

        missing = set(args.missing.read_text().split())
        print(f"4. Source tree without {len(missing)} packages")
        run = start(missing)
        published_dir = {"PUBLISHED_DIR": str(run.repo), "MODULES": PILOT, "FULL_REBUILD": "false", "CI_CHUNK_SIZE": "80"}
        run.build([], changed=False)
        for name, result in (
            ("before the build", run.script("plan-publish.py", run.main, **published_dir)),
            ("in the merge step", run.merge([])),
        ):
            check(result.returncode == 1, f"not decided yet: the run stops {name}")
            named = {module for module in missing if f"{rules.PACKAGE_PREFIX}{module} is published but has no source" in result.stdout}
            check(named == missing, f"the message names all {len(named)} packages")
        check(run.changes() == {"added": [], "removed": [], "changed": []}, f"the published copy is untouched, {len(run.index())} packages")
        run.set_list("kept-without-source", missing)
        succeeded(run.script("plan-publish.py", run.main, **published_dir))
        succeeded(run.merge([]))
        check_packages(run)
        check(run.changes()["removed"] == [], f"all {len(missing)} on the keep list: nothing is removed")
        gone = set(sorted(missing)[:2])
        run.set_list("kept-without-source", missing - gone)
        run.set_list("retired-packages", gone)
        succeeded(run.merge([]))
        check_packages(run, published.keys() - gone)
        expected = {f"apk/{published[module]['apk']}" for module in gone} | {f"icon/{published[module]['pkg']}.png" for module in gone}
        check(set(run.changes()["removed"]) == expected, "two of them on the retire list: exactly these two are removed")

        print(f"5. New-lane build of a package that is in the old lane ({PILOT})")
        run = start()
        old_apk = f"apk/{published[PILOT]['apk']}"
        new_lane = bumped(published[PILOT], 106_000 + published[PILOT]["code"] + 1, lib="1.6")
        run.build([new_lane], changed=True)
        succeeded(run.merge([PILOT]))
        check_packages(run)
        changes = run.changes()
        check(changes["removed"] == [] and changes["changed"] == [], f"all {len(run.before)} old files are untouched, {old_apk} included")
        check(changes["added"] == [f"apk/{new_lane['apk']}", rules.NEW_INDEX_NAME], f"added only {new_lane['apk']} and the second index")
        other_entries = {module: item for module, item in run.index(rules.NEW_INDEX_NAME).items() if module != PILOT}
        check(other_entries == {module: item for module, item in published.items() if module != PILOT}, f"the second index differs in {PILOT} only")

        print("   then an old-lane rebuild of the same package")
        new_index = (run.repo / rules.NEW_INDEX_NAME).read_bytes()
        update = bumped(published[PILOT], published[PILOT]["code"] + 1)
        run.build([update], changed=True)
        succeeded(run.merge([PILOT]))
        check_packages(run)
        changes = run.changes()
        check(changes["removed"] == [old_apk], f"removed only {old_apk}")
        check((run.repo / "apk" / new_lane["apk"]).is_file(), f"{new_lane['apk']} is still there")
        check(run.index()[PILOT] == update, f"the first index has {update['version']}")
        check((run.repo / rules.NEW_INDEX_NAME).read_bytes() == new_index, f"the second index is unchanged and has {new_lane['version']}")

    print("All scenarios passed.")


if __name__ == "__main__":
    main()
