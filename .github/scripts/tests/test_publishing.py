"""Tests for the publishing scripts. Run from the repository root:

    pip install "protobuf>=7.35,<8"
    python -m unittest discover .github/scripts/tests -v
"""

import json
import os
import shutil
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path
from zipfile import ZipFile

SCRIPTS = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(SCRIPTS))

import publish_rules as rules  # noqa: E402

PREFIX = rules.PACKAGE_PREFIX


def entry(module: str, code: int, ids: tuple[str, ...] = (), lib: str = "1.4") -> dict:
    """An index entry. The default source id is made from the module name."""
    ids = ids or (str(sum(map(ord, module)) * 1_000_003),)
    version = f"{lib}.{code % 1000}"
    return {
        "name": f"Tachiyomi: {module} \u00e9\u4e2d",
        "pkg": PREFIX + module,
        "apk": f"tachiyomi-{module}-v{version}.apk",
        "lang": module.split(".")[0],
        "code": code,
        "version": version,
        "nsfw": 0,
        "sources": [{"name": f"Source {i}", "lang": "en", "id": i, "baseUrl": "https://example.org"} for i in ids],
    }


def new_entry(module: str, number: int, ids: tuple[str, ...] = ()) -> dict:
    return entry(module, 106_000 + number, ids, lib="1.6")


def write_apk(path: Path, contents: str, signature: str = "one") -> None:
    with ZipFile(path, "w") as apk:
        apk.writestr("classes.dex", contents)
        apk.writestr("META-INF/CERT.RSA", signature)


class PublishingTest(unittest.TestCase):
    """Runs the real scripts in the folder layout of the workflow: main/ next to repo/."""

    def setUp(self) -> None:
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.root = Path(folder.name)
        self.main = self.root / "main"
        self.repo = self.root / "repo"
        shutil.copytree(SCRIPTS, self.main / ".github/scripts", ignore=shutil.ignore_patterns("__pycache__"))
        shutil.copytree(SCRIPTS.parent / "publishing", self.main / ".github/publishing")
        for name in ("retired-packages", "kept-without-source", "allowed-source-id-changes"):
            self.write_list(name)

        self.published = [entry("all.one", 5), entry("en.two", 7, ("21", "22")), entry("en.twoPlus", 3)]
        for folder_name in ("apk", "icon"):
            (self.repo / folder_name).mkdir(parents=True)
        for item in self.published:
            self.add_source(rules.module_of(item["pkg"]))
            write_apk(self.repo / "apk" / item["apk"], "published")
            (self.repo / "icon" / f"{item['pkg']}.png").write_text("published")
        self.write_json(self.repo / "index.min.json", self.published)

    # Helpers

    def write_json(self, path: Path, value: object) -> None:
        path.write_text(json.dumps(value, ensure_ascii=False, separators=(",", ":")), "utf-8")

    def write_list(self, name: str, *lines: str) -> None:
        (self.main / ".github/publishing" / f"{name}.txt").write_text("# comment\n\n" + "\n".join(lines) + "\n")

    def add_source(self, module: str) -> None:
        folder = self.main / "src" / module.replace(".", "/")
        folder.mkdir(parents=True, exist_ok=True)
        (folder / "build.gradle").write_text("ext {}\n")

    def remove_source(self, module: str) -> None:
        shutil.rmtree(self.main / "src" / module.replace(".", "/"))

    def merge(self, *built: dict, contents: str = "built", signature: str = "one", requested: object = "built") -> subprocess.CompletedProcess:
        """Publishes the given builds. By default each of them counts as changed on purpose."""
        local = self.main / "repo"
        shutil.rmtree(local, ignore_errors=True)
        for folder_name in ("apk", "icon"):
            (local / folder_name).mkdir(parents=True)
        for item in built:
            write_apk(local / "apk" / item["apk"], contents, signature)
            (local / "icon" / f"{item['pkg']}.png").write_text(contents)
        self.write_json(local / "index.min.json", list(built))
        if requested == "built":
            requested = [rules.module_of(item["pkg"]) for item in built]
        return self.run_script(
            "merge-repo.py", self.repo, REQUESTED=json.dumps({"all": requested == "all", "modules": [] if requested == "all" else requested}),
        )

    def run_script(self, name: str, folder: Path, **env: str) -> subprocess.CompletedProcess:
        outside = {key: value for key, value in os.environ.items() if not key.startswith("GITHUB_")}
        return subprocess.run(
            [sys.executable, self.main / ".github/scripts" / name], cwd=folder, env=outside | env, capture_output=True, text=True,
        )

    def snapshot(self) -> dict[str, bytes]:
        return {str(path.relative_to(self.repo)): path.read_bytes() for path in sorted(self.repo.rglob("*")) if path.is_file()}

    def index(self, name: str = rules.OLD_INDEX_NAME) -> dict[str, dict]:
        return {rules.module_of(item["pkg"]): item for item in json.loads((self.repo / name).read_text("utf-8"))}

    def apks(self) -> set[str]:
        return {path.name for path in (self.repo / "apk").iterdir()}

    def icon(self, module: str) -> str:
        return (self.repo / "icon" / f"{PREFIX}{module}.png").read_text()

    def assert_published(self, result: subprocess.CompletedProcess) -> None:
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)

    def assert_refused(self, action, *expected: str) -> None:
        before = self.snapshot()
        result = action()
        self.assertEqual(result.returncode, 1, result.stdout + result.stderr)
        for text in expected:
            self.assertIn(text, result.stdout)
        self.assertNotIn("Traceback", result.stderr)
        self.assertEqual(self.snapshot(), before, "a refused run must not touch the published repo")


class MergeTest(PublishingTest):
    def test_nothing_built_keeps_everything(self) -> None:
        old_bytes = (self.repo / "index.min.json").read_bytes()
        before = self.apks()
        self.assert_published(self.merge())
        self.assertEqual((self.repo / "index.min.json").read_bytes(), old_bytes)
        self.assertEqual((self.repo / "index.v2.min.json").read_bytes(), old_bytes)
        self.assertEqual(self.apks(), before)
        self.assertEqual(self.index().keys(), {"all.one", "en.two", "en.twoPlus"})

    def test_repeated_merge_changes_nothing(self) -> None:
        self.assert_published(self.merge(entry("all.one", 6), new_entry("en.two", 8, ("21", "22"))))
        first = self.snapshot()
        self.assert_published(self.merge(entry("all.one", 6), new_entry("en.two", 8, ("21", "22"))))
        self.assertEqual(self.snapshot(), first)

    def test_new_version_replaces_only_its_own_apk(self) -> None:
        self.assert_published(self.merge(entry("en.two", 8, ("21", "22"))))
        self.assertEqual(self.apks(), {"tachiyomi-all.one-v1.4.5.apk", "tachiyomi-en.two-v1.4.8.apk", "tachiyomi-en.twoPlus-v1.4.3.apk"})
        self.assertEqual(self.index()["en.two"]["code"], 8)
        self.assertEqual(self.index(), self.index(rules.NEW_INDEX_NAME))
        self.assertEqual(self.icon("en.two"), "built")
        self.assertEqual(self.icon("en.twoPlus"), "published")

    def test_new_extension_is_added_in_order(self) -> None:
        self.assert_published(self.merge(entry("en.abc", 1)))
        self.assertEqual(list(self.index()), ["all.one", "en.abc", "en.two", "en.twoPlus"])

    def test_two_builds_of_one_package_are_refused(self) -> None:
        self.assert_refused(lambda: self.merge(entry("all.one", 6), new_entry("all.one", 6)), "more than once")


class VersionGateTest(PublishingTest):
    def test_same_code_with_other_contents_is_refused(self) -> None:
        self.assert_refused(lambda: self.merge(entry("all.one", 5)), "all.one changed", "Raise the version code")

    def test_lower_code_is_refused(self) -> None:
        self.assert_refused(lambda: self.merge(entry("all.one", 4)), "all.one changed", "1.4.4 (code 4)", "1.4.5 (code 5)")

    def test_manual_list_asks_for_every_build(self) -> None:
        self.assert_refused(lambda: self.merge(entry("all.one", 5), requested="all"), "all.one changed")

    def test_one_refused_build_stops_the_whole_run(self) -> None:
        self.assert_refused(lambda: self.merge(entry("all.one", 5), entry("en.twoPlus", 4)), "all.one changed")

    def test_same_contents_with_another_signature_pass(self) -> None:
        before = self.snapshot()
        self.assert_published(self.merge(entry("all.one", 5), contents="published", signature="two"))
        self.assertEqual(self.snapshot(), before | {"index.v2.min.json": before["index.min.json"]} | self.generated())

    def test_rebuild_nobody_asked_for_keeps_the_published_copy(self) -> None:
        before = self.snapshot()
        result = self.merge(entry("all.one", 5), entry("en.twoPlus", 2), requested=[])
        self.assert_published(result)
        self.assertIn("The published build stays", result.stdout)
        self.assertEqual(self.snapshot(), before | {"index.v2.min.json": before["index.min.json"]} | self.generated())

    def test_missing_build_is_reported(self) -> None:
        result = self.merge(requested=["en.two"])
        self.assert_published(result)
        self.assertIn("was built for: en.two", result.stdout)

    def generated(self) -> dict[str, bytes]:
        return {name: (self.repo / name).read_bytes() for name in ("index.html", "index.json", "index.pb")}


class SourceIdTest(PublishingTest):
    def test_lost_source_id_is_refused(self) -> None:
        self.assert_refused(lambda: self.merge(entry("en.two", 8, ("21",))), "no longer has source id 22")

    def test_changed_source_id_is_refused_even_if_nobody_asked(self) -> None:
        self.assert_refused(lambda: self.merge(entry("en.two", 8, ("21", "23")), requested=[]), "no longer has source id 22")

    def test_new_lane_must_keep_the_ids_too(self) -> None:
        self.assert_refused(lambda: self.merge(new_entry("en.two", 8, ("21",))), "no longer has source id 22")

    def test_allowed_change_passes_for_the_listed_id_only(self) -> None:
        self.write_list("allowed-source-id-changes", f"{PREFIX}en.two 22  # reason")
        self.assert_refused(lambda: self.merge(entry("en.two", 8, ("23",))), "no longer has source id 21")
        self.assert_published(self.merge(entry("en.two", 8, ("21", "23"))))

    def test_additional_source_passes(self) -> None:
        self.assert_published(self.merge(entry("en.two", 8, ("21", "22", "23"))))


class RetireTest(PublishingTest):
    def test_missing_source_folder_is_refused(self) -> None:
        self.remove_source("en.two")
        self.assert_refused(self.merge, f"{PREFIX}en.two is published but has no source folder", "retired-packages.txt")

    def test_folder_without_build_file_counts_as_missing(self) -> None:
        (self.main / "src/en/two/build.gradle").unlink()
        self.assert_refused(self.merge, "en.two is published but has no source folder")

    def test_renamed_folder_is_refused(self) -> None:
        self.remove_source("en.two")
        self.add_source("en.renamed")
        self.assert_refused(lambda: self.merge(entry("en.renamed", 1, ("21", "22"))), "en.two is published but has no source folder")

    def test_kept_package_stays(self) -> None:
        self.remove_source("en.two")
        self.write_list("kept-without-source", f"{PREFIX}en.two")
        self.assert_published(self.merge(entry("all.one", 6)))
        self.assertIn("en.two", self.index())
        self.assertIn("tachiyomi-en.two-v1.4.7.apk", self.apks())

    def test_retired_package_leaves_both_lanes(self) -> None:
        self.assert_published(self.merge(new_entry("en.two", 8, ("21", "22"))))
        self.remove_source("en.two")
        self.write_list("retired-packages", f"{PREFIX}en.two  # reason")
        self.assert_published(self.merge())
        for name in (rules.OLD_INDEX_NAME, rules.NEW_INDEX_NAME):
            self.assertEqual(self.index(name).keys(), {"all.one", "en.twoPlus"})
        self.assertEqual(self.apks(), {"tachiyomi-all.one-v1.4.5.apk", "tachiyomi-en.twoPlus-v1.4.3.apk"})
        self.assertFalse((self.repo / "icon" / f"{PREFIX}en.two.png").exists())

    def test_retired_package_with_a_source_folder_is_refused(self) -> None:
        self.write_list("retired-packages", f"{PREFIX}en.two")
        self.assert_refused(self.merge, "is retired but src/en/two still exists")

    def test_package_on_both_lists_is_refused(self) -> None:
        self.write_list("retired-packages", f"{PREFIX}en.gone")
        self.write_list("kept-without-source", f"{PREFIX}en.gone")
        self.assert_refused(self.merge, "both retired and kept")

    def test_bad_list_line_is_refused(self) -> None:
        self.write_list("retired-packages", "en.two")
        self.assert_refused(self.merge, "retired-packages.txt line 3", "not a full package name")


class LaneTest(PublishingTest):
    OLD_APK = "tachiyomi-en.two-v1.4.7.apk"

    def test_new_lane_build_leaves_the_old_lane_alone(self) -> None:
        self.assert_published(self.merge())
        before = self.snapshot()
        self.assert_published(self.merge(new_entry("en.two", 8, ("21", "22"))))
        after = self.snapshot()
        self.assertEqual({name for name in after if after[name] != before.get(name)}, {"index.v2.min.json", "apk/tachiyomi-en.two-v1.6.8.apk"})
        self.assertEqual(before.keys() - after.keys(), set())
        self.assertEqual(self.index()["en.two"]["code"], 7)
        self.assertEqual(self.index(rules.NEW_INDEX_NAME)["en.two"]["code"], 106_008)

    def test_old_lane_rebuild_leaves_the_new_lane_alone(self) -> None:
        self.assert_published(self.merge(new_entry("en.two", 8, ("21", "22"))))
        new_index = (self.repo / "index.v2.min.json").read_bytes()
        self.assert_published(self.merge(entry("en.two", 9, ("21", "22"))))
        self.assertEqual((self.repo / "index.v2.min.json").read_bytes(), new_index)
        self.assertEqual(self.index()["en.two"]["code"], 9)
        self.assertIn("tachiyomi-en.two-v1.6.8.apk", self.apks())
        self.assertNotIn(self.OLD_APK, self.apks())

    def test_new_lane_update_replaces_only_the_new_lane_apk(self) -> None:
        self.assert_published(self.merge(new_entry("en.two", 8, ("21", "22"))))
        self.assert_published(self.merge(new_entry("en.two", 9, ("21", "22"))))
        self.assertIn(self.OLD_APK, self.apks())
        self.assertIn("tachiyomi-en.two-v1.6.9.apk", self.apks())
        self.assertNotIn("tachiyomi-en.two-v1.6.8.apk", self.apks())

    def test_new_lane_only_extension_stays_out_of_the_old_index(self) -> None:
        self.add_source("en.fresh")
        self.assert_published(self.merge(new_entry("en.fresh", 1)))
        self.assertNotIn("en.fresh", self.index())
        self.assertIn("en.fresh", self.index(rules.NEW_INDEX_NAME))
        self.assertEqual(self.icon("en.fresh"), "built")

    def test_new_lane_code_must_be_higher_than_the_old_one(self) -> None:
        self.assert_refused(lambda: self.merge(entry("en.two", 7, ("21", "22"), lib="1.6")), "must have a higher code")

    def test_new_lane_version_gate(self) -> None:
        self.assert_published(self.merge(new_entry("en.two", 8, ("21", "22"))))
        self.assert_refused(lambda: self.merge(new_entry("en.two", 8, ("21", "22")), contents="other"), "en.two changed")

    def test_higher_old_lane_build_takes_over_the_second_index(self) -> None:
        self.assert_published(self.merge(new_entry("en.two", 8, ("21", "22"))))
        self.assert_published(self.merge(entry("en.two", 106_009, ("21", "22"))))
        self.assertEqual(self.index(rules.NEW_INDEX_NAME)["en.two"]["version"], "1.4.9")
        self.assertIn("tachiyomi-en.two-v1.6.8.apk", self.apks())

        # Retiring also removes the APK that no index lists any more.
        self.remove_source("en.two")
        self.write_list("retired-packages", f"{PREFIX}en.two")
        self.assert_published(self.merge())
        self.assertEqual(self.apks(), {"tachiyomi-all.one-v1.4.5.apk", "tachiyomi-en.twoPlus-v1.4.3.apk"})

    def test_lost_second_index_is_refused(self) -> None:
        self.assert_published(self.merge(new_entry("en.two", 8, ("21", "22"))))
        (self.repo / "index.v2.min.json").unlink()
        self.assert_refused(self.merge, "index.v2.min.json is missing")


class PlanTest(PublishingTest):
    """The step that runs before the build."""

    def setUp(self) -> None:
        super().setUp()
        for folder_name in ("lib", "lib-multisrc"):
            (self.main / folder_name).mkdir()
        self.write_json(self.main / ".github/always_build.json", [])
        self.git("init", "--quiet")
        self.commit()
        self.base = self.git("rev-parse", "HEAD").strip()

    def git(self, *args: str) -> str:
        identity = ("-c", "user.name=test", "-c", "user.email=test@example.org", "-c", "commit.gpgsign=false")
        return subprocess.run(["git", *identity, *args], cwd=self.main, check=True, capture_output=True, text=True).stdout

    def commit(self) -> None:
        self.git("add", "--all")
        self.git("commit", "--quiet", "--allow-empty", "--message", "test")

    def plan(self, modules: str = "", full_rebuild: bool = False, base: str | None = None) -> subprocess.CompletedProcess:
        self.output = self.root / "output"
        self.output.write_text("")
        return self.run_script(
            "plan-publish.py", self.main, MODULES=modules, FULL_REBUILD=str(full_rebuild).lower(), PUBLISHED_DIR=str(self.repo),
            BASE_REF=self.base if base is None else base, CI="true", CI_CHUNK_SIZE="2", GITHUB_OUTPUT=str(self.output),
        )

    def outputs(self) -> tuple[list[str], object]:
        values = dict(line.split("=", 1) for line in self.output.read_text().splitlines())
        chunks = json.loads(values["matrix"])["chunk"]
        self.assertEqual([chunk["number"] for chunk in chunks], list(range(1, len(chunks) + 1)))
        self.assertTrue(all(len(chunk["modules"]) <= 2 for chunk in chunks))
        return [task for chunk in chunks for task in chunk["modules"]], json.loads(values["requested"])

    def test_module_list(self) -> None:
        self.assert_published(self.plan("en.two, all.one\nen.two en.twoPlus"))
        tasks, requested = self.outputs()
        self.assertEqual(tasks, [":src:en:two:assembleRelease", ":src:all:one:assembleRelease", ":src:en:twoPlus:assembleRelease"])
        self.assertEqual(requested, {"all": True, "modules": ["en.two", "all.one", "en.twoPlus"]})

    def test_hostile_or_wrong_module_lists_are_refused(self) -> None:
        for text in (
            "en.two;id", "$(id)", "`id`", "en.two&&id", "../../etc", "en.two/.", "en/two", ":src:en:two", "en.two:assembleDebug", "--init-script=x",
            "en", "en.two.three", "en.", "en.missing", "\u0435n.two", "en.two\u2028x", "en.two en.missing", "'en.two'", " ", ",",
        ):
            with self.subTest(text=text):
                self.assert_refused(lambda: self.plan(text), "Nothing will be built")
                self.assertEqual(self.output.read_text(), "")

    def test_module_list_with_full_rebuild_is_refused(self) -> None:
        self.assert_refused(lambda: self.plan("en.two", full_rebuild=True), "not both")

    def test_push_builds_the_changed_extension(self) -> None:
        (self.main / "src/en/two/Two.kt").write_text("changed")
        self.commit()
        self.assert_published(self.plan())
        self.assertEqual(self.outputs(), ([":src:en:two:assembleRelease"], {"all": False, "modules": ["en.two"]}))

    def test_full_rebuild_builds_everything_and_requests_nothing(self) -> None:
        (self.main / "gradle.properties").write_text("")
        self.commit()
        self.assert_published(self.plan(full_rebuild=True, base=""))
        tasks, requested = self.outputs()
        self.assertEqual(len(tasks), 3)
        self.assertEqual(requested, {"all": False, "modules": []})

    def test_missing_base_commit_is_refused(self) -> None:
        self.assert_refused(lambda: self.plan(base=""), "is not a commit id")

    def test_deleted_folder_stops_every_kind_of_run(self) -> None:
        self.remove_source("en.two")
        self.commit()
        for arguments in ({}, {"modules": "all.one"}, {"full_rebuild": True}):
            with self.subTest(arguments):
                self.assert_refused(lambda: self.plan(**arguments), "en.two is published but has no source folder")

    def test_deleted_folder_passes_once_it_is_retired(self) -> None:
        self.remove_source("en.two")
        self.write_list("retired-packages", f"{PREFIX}en.two")
        self.commit()
        self.assert_published(self.plan())
        self.assertEqual(self.outputs(), ([], {"all": False, "modules": []}))

    def test_new_lane_only_package_needs_a_source_folder_too(self) -> None:
        self.write_json(self.repo / "index.v2.min.json", [*self.published, new_entry("en.fresh", 1)])
        self.assert_refused(self.plan, "en.fresh is published but has no source folder")


if __name__ == "__main__":
    unittest.main()
