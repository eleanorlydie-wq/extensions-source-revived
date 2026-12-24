"""Rules that decide what may be published. Nothing in this file writes to the repo.

An extension is built for one of two lanes, told apart by the library version at the start of
its version name:

- old lane: library 1.4 and lower, listed in index.min.json
- new lane: anything above, listed only in index.v2.min.json

The second index holds every package. Each entry is the build with the highest version code,
whichever lane it comes from, so it equals the first index until a new-lane build exists.
"""

import re
from collections.abc import Callable, Iterable
from dataclasses import dataclass, field
from pathlib import Path
from zipfile import ZipFile

PACKAGE_PREFIX = "eu.kanade.tachiyomi.extension."
OLD_INDEX_NAME = "index.min.json"
NEW_INDEX_NAME = "index.v2.min.json"

OLD, NEW = "old", "new"
OLD_LANE_MAX_LIB = (1, 4)

MODULE_REGEX = re.compile(r"[A-Za-z0-9_]+\.[A-Za-z0-9_]+")
SIGNATURE_FILE_REGEX = re.compile(r"META-INF/(MANIFEST\.MF|[^/]+\.(SF|RSA|DSA|EC))")


class PublishError(Exception):
    """Publishing must stop. Holds every problem found, not only the first one."""

    def __init__(self, problems: list[str]):
        super().__init__("\n".join(problems))
        self.problems = problems


def module_of(package: str) -> str:
    return package.removeprefix(PACKAGE_PREFIX)


def is_package(text: str) -> bool:
    return text.startswith(PACKAGE_PREFIX) and MODULE_REGEX.fullmatch(module_of(text)) is not None


def lane_of(entry: dict) -> str:
    match = re.match(r"(\d+)\.(\d+)\.", entry["version"])
    if not match:
        raise PublishError([f"{entry['pkg']}: version {entry['version']!r} does not start with MAJOR.MINOR."])
    return OLD if (int(match[1]), int(match[2])) <= OLD_LANE_MAX_LIB else NEW


# Lists and inputs


def _read_lines(path: Path) -> list[tuple[str, str]]:
    lines = []
    for number, line in enumerate(path.read_text("utf-8").splitlines(), start=1):
        if text := line.split("#", 1)[0].strip():
            lines.append((f"{path.name} line {number}", text))
    return lines


def read_packages(path: Path) -> set[str]:
    lines = _read_lines(path)
    if problems := [f"{where}: {text!r} is not a full package name." for where, text in lines if not is_package(text)]:
        raise PublishError(problems)
    return {text for _, text in lines}


def read_source_id_changes(path: Path) -> set[tuple[str, str]]:
    allowed, problems = set(), []
    for where, text in _read_lines(path):
        parts = text.split()
        if len(parts) == 2 and is_package(parts[0]) and re.fullmatch(r"[0-9]+", parts[1]):
            allowed.add((parts[0], parts[1]))
        else:
            problems.append(f"{where}: {text!r} is not '<package> <source id>'.")
    if problems:
        raise PublishError(problems)
    return allowed


@dataclass
class Lists:
    retired: set[str] = field(default_factory=set)
    kept: set[str] = field(default_factory=set)
    source_id_changes: set[tuple[str, str]] = field(default_factory=set)

    @classmethod
    def read(cls, folder: Path) -> "Lists":
        return cls(
            retired=read_packages(folder / "retired-packages.txt"),
            kept=read_packages(folder / "kept-without-source.txt"),
            source_id_changes=read_source_id_changes(folder / "allowed-source-id-changes.txt"),
        )


def has_source(source_dir: Path, module: str) -> bool:
    folder = source_dir.joinpath(*module.split("."))
    return any(folder.joinpath(name).is_file() for name in ("build.gradle", "build.gradle.kts"))


def parse_modules(text: str, source_dir: Path) -> list[str]:
    """Reads a list like "en.foo, all.bar". Accepts only names of existing source folders."""
    modules = list(dict.fromkeys(filter(None, re.split(r"[\s,]+", text))))
    if not modules:
        raise PublishError(["The module list is empty."])

    problems = []
    for module in modules:
        if not MODULE_REGEX.fullmatch(module):
            problems.append(f"{module!r} is not a module name. Write <lang>.<name>, for example en.example.")
        elif not has_source(source_dir, module):
            problems.append(f"{module!r} has no source folder src/{module.replace('.', '/')} on this branch.")
    if problems:
        raise PublishError(problems)
    return modules


def check_sources(published: Iterable[str], source_dir: Path, lists: Lists) -> None:
    """Every published package needs a source folder, or an explicit decision on one of the lists."""
    problems = [f"{package} is both retired and kept. Remove it from one list." for package in sorted(lists.retired & lists.kept)]
    problems += [
        f"{package} is retired but src/{module_of(package).replace('.', '/')} still exists. Delete the folder or the retire entry."
        for package in sorted(lists.retired)
        if has_source(source_dir, module_of(package))
    ]
    problems += [
        f"{package} is published but has no source folder on this branch. To remove it for users, add it to "
        "retired-packages.txt. To keep it published, add it to kept-without-source.txt."
        for package in sorted(set(published) - lists.retired - lists.kept)
        if not has_source(source_dir, module_of(package))
    ]
    if problems:
        raise PublishError(problems)


# Merge


def same_apk_contents(first: Path, second: Path) -> bool:
    """Compares the files inside two APKs and ignores the signature files."""

    def contents(path: Path) -> list[tuple[str, int, int]]:
        with ZipFile(path) as apk:
            return sorted(
                (file.filename, file.file_size, file.CRC)
                for file in apk.infolist()
                if not SIGNATURE_FILE_REGEX.fullmatch(file.filename)
            )

    return contents(first) == contents(second)


@dataclass
class Plan:
    old_index: list[dict]
    new_index: list[dict]
    copy_apks: list[str] = field(default_factory=list)
    copy_icons: list[str] = field(default_factory=list)
    remove_apks: list[str] = field(default_factory=list)
    remove_icons: list[str] = field(default_factory=list)
    notes: list[str] = field(default_factory=list)
    warnings: list[str] = field(default_factory=list)


def _by_package(entries: Iterable[dict], where: str) -> dict[str, dict]:
    packages, problems = {}, []
    for entry in entries:
        if entry["pkg"] in packages:
            problems.append(f"{where} lists {entry['pkg']} more than once.")
        packages[entry["pkg"]] = entry
    if problems:
        raise PublishError(problems)
    return packages


def _describe(entry: dict) -> str:
    return f"{entry['version']} (code {entry['code']})"


def _icon(package: str) -> str:
    return f"{package}.png"


def plan_merge(
    *,
    published_old: list[dict],
    published_new: list[dict],
    published_apks: set[str],
    published_icons: set[str],
    built: list[dict],
    lists: Lists,
    is_requested: Callable[[str], bool],
    is_same_build: Callable[[str], bool],
) -> Plan:
    """Lays the built extensions over the published ones, or raises PublishError.

    is_requested tells whether somebody changed or asked for this very package. Other packages
    are only rebuilt along with shared code or in a full rebuild. is_same_build compares a built
    APK with the published APK of the same file name.
    """
    before_old = _by_package(published_old, OLD_INDEX_NAME)
    before_new = _by_package(published_new, NEW_INDEX_NAME)
    before = {
        OLD: before_old,
        NEW: {package: entry for package, entry in before_new.items() if lane_of(entry) == NEW},
    }
    problems = [f"{OLD_INDEX_NAME} lists the new-lane build {entry['apk']}." for entry in published_old if lane_of(entry) == NEW]
    used_apks = {entry["apk"] for lane in before.values() for entry in lane.values()}

    after = {lane: dict(entries) for lane, entries in before.items()}
    plan = Plan(old_index=[], new_index=[])
    _by_package(built, "The build output")

    for entry in sorted(built, key=lambda item: item["pkg"]):
        package, lane = entry["pkg"], lane_of(entry)
        current = before[lane].get(package)
        other = before[NEW if lane == OLD else OLD].get(package)
        unchanged = False

        if package in lists.retired:
            problems.append(f"{package} was built but is on the retire list.")
            continue

        if current and entry["code"] <= current["code"]:
            unchanged = entry["code"] == current["code"] and entry["apk"] == current["apk"] and is_same_build(entry["apk"])
            if not unchanged:
                if is_requested(package):
                    problems.append(
                        f"{package} changed, but its version {_describe(entry)} is not higher than the published "
                        f"{_describe(current)}. Raise the version code."
                    )
                else:
                    plan.warnings.append(
                        f"{package} was rebuilt with different contents as version {_describe(entry)}, which is not "
                        f"higher than the published {_describe(current)}. The published build stays."
                    )
                continue

        if other and lane == NEW and entry["code"] <= other["code"]:
            problems.append(f"{package} {_describe(entry)} must have a higher code than the old-lane build {_describe(other)}.")
        if other and lane == OLD and entry["code"] == other["code"]:
            problems.append(f"{package} {_describe(entry)} has the same code as the new-lane build {_describe(other)}.")

        replaced = [item for item in (current, other) if item and item["code"] <= entry["code"]]
        ids = {str(source["id"]) for source in entry["sources"]}
        lost = {str(source["id"]): source for item in replaced for source in item["sources"] if str(source["id"]) not in ids}
        for source_id, source in sorted(lost.items()):
            if (package, source_id) not in lists.source_id_changes:
                problems.append(
                    f"{package} {_describe(entry)} no longer has source id {source_id} ({source['name']!r}, "
                    f"{source['lang']}). If this is intended, list it in allowed-source-id-changes.txt."
                )

        after[lane][package] = entry
        if unchanged:
            continue
        if entry["apk"] in used_apks:
            problems.append(f"{package}: {entry['apk']} already exists in the published repo.")
        plan.copy_apks.append(entry["apk"])
        plan.notes.append(f"{package}: {_describe(current) if current else 'new'} -> {_describe(entry)}, {lane} lane")

    retired = sorted((before_old.keys() | before_new.keys()) & lists.retired)
    for package in retired:
        plan.notes.append(f"{package}: retired")
        for entries in after.values():
            entries.pop(package, None)

    highest = dict(after[OLD])
    for package, entry in after[NEW].items():
        if package not in highest or entry["code"] > highest[package]["code"]:
            highest[package] = entry
        else:
            plan.warnings.append(f"{package}: the old-lane build {_describe(highest[package])} replaces {_describe(entry)} in {NEW_INDEX_NAME}.")
    plan.old_index = sorted(after[OLD].values(), key=lambda item: item["pkg"])
    plan.new_index = sorted(highest.values(), key=lambda item: item["pkg"])

    # Both lanes share one icon per package, and the old lane owns it while it has the package.
    copied = set(plan.copy_apks)
    plan.copy_icons = sorted(
        _icon(package)
        for lane, entries in after.items()
        for package, entry in entries.items()
        if entry["apk"] in copied and (lane == OLD or package not in after[OLD])
    )

    # An APK goes away only when a newer build of its own lane replaces it, or when it is retired.
    listed = {entry["apk"] for entry in plan.old_index + plan.new_index}
    replaced_apks = {
        entry["apk"]
        for lane, entries in before.items()
        for package, entry in entries.items()
        if after[lane].get(package) is not entry
    }
    retired_prefixes = tuple(f"tachiyomi-{module_of(package)}-v" for package in retired)
    replaced_apks |= {apk for apk in published_apks if retired_prefixes and apk.startswith(retired_prefixes)}
    plan.remove_apks = sorted((replaced_apks & published_apks) - listed)
    plan.remove_icons = sorted({_icon(package) for package in retired} & published_icons)

    if not problems:
        problems = _check_result(plan, before_old, before_new, published_apks, published_icons, lists.retired)
    if problems:
        raise PublishError(problems)
    return plan


def _check_result(
    plan: Plan,
    before_old: dict[str, dict],
    before_new: dict[str, dict],
    published_apks: set[str],
    published_icons: set[str],
    retired: set[str],
) -> list[str]:
    """Checks the finished plan on its own, so that a mistake above cannot unpublish anything."""
    problems = []
    apks = (published_apks - set(plan.remove_apks)) | set(plan.copy_apks)
    icons = (published_icons - set(plan.remove_icons)) | set(plan.copy_icons)
    for name, before, after in (
        (OLD_INDEX_NAME, before_old, plan.old_index),
        (NEW_INDEX_NAME, before_new, plan.new_index),
    ):
        gone = before.keys() - {entry["pkg"] for entry in after} - retired
        problems += [f"{package} would disappear from {name} without being retired." for package in sorted(gone)]
        problems += [f"{name} would list {entry['apk']}, which is missing." for entry in after if entry["apk"] not in apks]
        problems += [f"{name} would list {entry['pkg']}, which has no icon." for entry in after if _icon(entry["pkg"]) not in icons]

    unlisted = sorted(apks - {entry["apk"] for entry in plan.old_index + plan.new_index})
    if unlisted:
        plan.warnings.append(f"{len(unlisted)} APK files are in no index and were left alone: {', '.join(unlisted[:10])}")
    return problems
