"""Decides what a publishing run builds, before anything is built.

Reads from the environment:
  MODULES        module list of a manual run, for example "en.foo, all.bar". Empty otherwise.
  FULL_REBUILD   "true" to rebuild everything
  BASE_REF       commit to compare with when neither of the two is given
  PUBLISHED_DIR  folder that holds the published index files

Writes the build matrix and the "requested" output that merge-repo.py uses.
"""

import itertools
import json
import os
import re
import subprocess
import sys
from pathlib import Path

import publish_rules as rules

EMPTY_TREE = "4b825dc642cb6eb9a060e54bf8d69288fbee4904"
SOURCE_FILE_REGEX = re.compile(r"src/([A-Za-z0-9_]+)/([A-Za-z0-9_]+)/")

SCRIPTS = Path(__file__).parent
SOURCE_DIR = Path("src")


def write_output(name: str, value: object) -> None:
    line = f"{name}={json.dumps(value)}"
    print(line)
    if path := os.getenv("GITHUB_OUTPUT"):
        with open(path, "a", encoding="utf-8") as output:
            output.write(line + "\n")


def published_packages(folder: Path) -> set[str]:
    packages = {entry["pkg"] for entry in json.loads((folder / rules.OLD_INDEX_NAME).read_text("utf-8"))}
    new_index = folder / rules.NEW_INDEX_NAME
    if new_index.is_file():
        packages |= {entry["pkg"] for entry in json.loads(new_index.read_text("utf-8"))}
    return packages


def changed_modules(base_ref: str) -> list[str]:
    """Modules whose own folder changed, unlike those that only use changed shared code."""
    files = subprocess.run(
        ["git", "diff", "--name-only", "--no-renames", "-z", base_ref, "--", "src"],
        check=True, capture_output=True, text=True,
    ).stdout.split("\0")
    modules = {".".join(match.groups()) for file in files if (match := SOURCE_FILE_REGEX.match(file))}
    return sorted(module for module in modules if rules.has_source(SOURCE_DIR, module))


def main() -> None:
    module_list = os.environ["MODULES"]
    full_rebuild = os.environ["FULL_REBUILD"] == "true"
    if module_list and full_rebuild:
        raise rules.PublishError(["Give a module list or ask for a full rebuild, not both."])

    lists = rules.Lists.read(SCRIPTS.parent / "publishing")
    rules.check_sources(published_packages(Path(os.environ["PUBLISHED_DIR"])), SOURCE_DIR, lists)

    if module_list:
        modules = rules.parse_modules(module_list, SOURCE_DIR)
        tasks = [f":src:{module.replace('.', ':')}:assembleRelease" for module in modules]
        chunks = itertools.batched(tasks, int(os.environ["CI_CHUNK_SIZE"]))
        write_output("matrix", {"chunk": [{"number": i, "modules": chunk} for i, chunk in enumerate(chunks, start=1)]})
        write_output("requested", {"all": True, "modules": modules})
        return

    base_ref = EMPTY_TREE if full_rebuild else os.environ["BASE_REF"]
    if not re.fullmatch(r"[0-9a-f]{40}", base_ref):
        raise rules.PublishError([f"BASE_REF {base_ref!r} is not a commit id."])
    # Writes the matrix output itself.
    subprocess.run([sys.executable, SCRIPTS / "generate-build-matrices.py", base_ref, "Release"], check=True)
    modules = [] if base_ref == EMPTY_TREE else changed_modules(base_ref)
    write_output("requested", {"all": False, "modules": modules})


if __name__ == "__main__":
    try:
        main()
    except rules.PublishError as error:
        print("Nothing will be built or published:")
        for problem in error.problems:
            print(f"  - {problem}")
        print(f"::error::Publishing stopped, {len(error.problems)} problem(s). See the log of this step.")
        sys.exit(1)
