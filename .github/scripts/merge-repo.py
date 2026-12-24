import html
import os
import sys
import json
from pathlib import Path
import re
import shutil

from google.protobuf import json_format

import index_pb2
import publish_rules as rules

REMOTE_REPO: Path = Path.cwd()
MAIN: Path = REMOTE_REPO.parent.joinpath("main")
LOCAL_REPO: Path = MAIN.joinpath("repo")

def load_index(path: Path) -> list[dict]:
    with path.open(encoding="utf-8") as index_file:
        return json.load(index_file)

def file_names(folder: Path) -> set[str]:
    return {file.name for file in folder.iterdir()}

def load_published_new_index(old_index: list[dict], apks: set[str]) -> list[dict]:
    path = REMOTE_REPO.joinpath(rules.NEW_INDEX_NAME)
    if path.is_file():
        return load_index(path)
    # Before the first new-lane build the old index lists every APK. Without this check a lost
    # second index would silently drop all new-lane builds.
    if unlisted := sorted(apks - {entry["apk"] for entry in old_index}):
        raise rules.PublishError([
            f"{rules.NEW_INDEX_NAME} is missing, but {rules.OLD_INDEX_NAME} does not list {len(unlisted)} "
            f"published APK files, for example {unlisted[0]}. Restore {rules.NEW_INDEX_NAME} first."
        ])
    return old_index

def make_plan() -> rules.Plan:
    lists = rules.Lists.read(MAIN.joinpath(".github/publishing"))
    # Written by plan-publish.py: the packages that somebody changed or asked for by name.
    requested = json.loads(os.environ["REQUESTED"])

    apks = file_names(REMOTE_REPO.joinpath("apk"))
    old_index = load_index(REMOTE_REPO.joinpath(rules.OLD_INDEX_NAME))
    new_index = load_published_new_index(old_index, apks)
    built = load_index(LOCAL_REPO.joinpath("index.min.json"))

    rules.check_sources({entry["pkg"] for entry in old_index + new_index}, MAIN.joinpath("src"), lists)
    plan = rules.plan_merge(
        published_old=old_index,
        published_new=new_index,
        published_apks=apks,
        published_icons=file_names(REMOTE_REPO.joinpath("icon")),
        built=built,
        lists=lists,
        is_requested=lambda package: requested["all"] or rules.module_of(package) in requested["modules"],
        is_same_build=lambda apk: rules.same_apk_contents(REMOTE_REPO.joinpath("apk", apk), LOCAL_REPO.joinpath("apk", apk)),
    )
    if missing := sorted(set(requested["modules"]) - {rules.module_of(entry["pkg"]) for entry in built}):
        plan.warnings.append(f"No APK with a matching package name was built for: {', '.join(missing)}")
    return plan

def report(title: str, lines: list[str]) -> None:
    text = f"{title}\n" + "".join(f"  - {line}\n" for line in lines)
    print(text)
    if path := os.getenv("GITHUB_STEP_SUMMARY"):
        with open(path, "a", encoding="utf-8") as summary_file:
            summary_file.write(text.replace("\n  - ", "\n- ") + "\n")

try:
    plan = make_plan()
except rules.PublishError as error:
    report("Nothing was published:", error.problems)
    print(f"::error::Publishing stopped, {len(error.problems)} problem(s). See the log of this step.")
    sys.exit(1)

for folder, names in (("apk", plan.remove_apks), ("icon", plan.remove_icons)):
    for name in names:
        REMOTE_REPO.joinpath(folder, name).unlink()
for folder, names in (("apk", plan.copy_apks), ("icon", plan.copy_icons)):
    for name in names:
        shutil.copy2(LOCAL_REPO.joinpath(folder, name), REMOTE_REPO.joinpath(folder, name))

legacy_index = plan.old_index

def extract_extension_lib(version: str) -> str:
    if match := re.search(r'(\d+)\.(\d+)', version):
        return f"{match.group(1)}.{match.group(2)}"

    raise ValueError(f"Version {version} doesn't contain MAJOR.MINOR")

index = index_pb2.Index(
    name = "Keiyoushi",
    badgeLabel = "KEI",
    signingKey = "0bbd2d7c25bfae3a0fc1beadc21c583176c27183e9d0d559add7be3b4145a69c",
    contact=index_pb2.Contact(
        website="https://keiyoushi.github.io",
        discord="https://discord.gg/3FbCpdKbdY"
    ),
    extensions=[
        index_pb2.Extension(
            name=extension["name"].replace("Tachiyomi: ", ""),
            packageName=extension["pkg"],
            resources=index_pb2.Resources(
                apkUrl=f"https://raw.githubusercontent.com/eleanorlydie-wq/extensions/refs/heads/repo/apk/{extension["apk"]}",
                iconUrl=f"https://raw.githubusercontent.com/eleanorlydie-wq/extensions/refs/heads/repo/icon/{extension["pkg"]}.png",
            ),
            extensionLib=extract_extension_lib(extension["version"]),
            versionCode=extension["code"],
            versionName=extension["version"],
            sources=[
                index_pb2.Source(
                    id=int(source["id"]),
                    name=source["name"],
                    language=source["lang"],
                    homeUrl=source["baseUrl"],
                    contentRating=index_pb2.ContentRating.CONTENT_RATING_PORNOGRAPHIC if extension["nsfw"] == 1 else index_pb2.CONTENT_RATING_SAFE,
                )
                for source in extension["sources"]
            ]
        )
        for extension in legacy_index
    ]
)

with REMOTE_REPO.joinpath("index.json").open("w", encoding="utf-8") as index_file:
    index_file.write(json_format.MessageToJson(index, always_print_fields_with_no_presence=False, preserving_proto_field_name=True))

with REMOTE_REPO.joinpath("index.pb").open("wb") as index_pb_file:
    index_pb_file.write(index.SerializeToString())

for index_name, entries in ((rules.OLD_INDEX_NAME, legacy_index), (rules.NEW_INDEX_NAME, plan.new_index)):
    with REMOTE_REPO.joinpath(index_name).open("w", encoding="utf-8") as index_min_file:
        json.dump(entries, index_min_file, ensure_ascii=False, separators=(",", ":"))

with REMOTE_REPO.joinpath("index.html").open("w", encoding="utf-8") as index_html_file:
    index_html_file.write('<!DOCTYPE html>\n<html>\n<head>\n<meta charset="UTF-8">\n<title>apks</title>\n</head>\n<body>\n<pre>\n')
    for entry in legacy_index:
        apk_escaped = 'apk/' + html.escape(entry["apk"])
        name_escaped = html.escape(entry["name"])
        index_html_file.write(f'<a href="{apk_escaped}">{name_escaped}</a>\n')
    index_html_file.write('</pre>\n</body>\n</html>\n')

report(f"Published changes: {len(plan.notes)}", plan.notes)
report(f"{len(plan.old_index)} packages in {rules.OLD_INDEX_NAME}, {len(plan.new_index)} in {rules.NEW_INDEX_NAME}.", [])
if plan.warnings:
    report("Warnings:", plan.warnings)
    print(f"::warning::{len(plan.warnings)} publishing warning(s). See the log of this step.")
