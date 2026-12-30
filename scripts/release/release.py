"""
Releases Ages and the Art and its companions, Ages and the Art: Imaging and Ages and the Art: Locomotion, for the beta:
tests and builds a commit in throwaway worktrees, tags it, and puts the jars, the pack and the three bundles under dist/<version>/.
notes/release-process.md is the design.

    scripts/release.sh [<version>] [<commit>]   release; the commit defaults to HEAD
    scripts/release.sh --resume [<version>]     carry on from the step that failed
    scripts/release.sh --rehearse [<version>]   everything but the tag and the pack commit, into dist/<version>-rehearsal/
    scripts/release.sh --offline ...            never asks origin anything, and pushes nothing

Without a version it offers the next patch, minor and major after the last release, or takes one typed in;
--resume without one picks up the release in progress.

Nothing leaves the machine before it asks. A failure before then removes the tag it made and leaves the
worktrees under build/release/<version>/ for a look.
"""

import argparse
import hashlib
import io
import json
import os
import re
import shutil
import subprocess
import sys
import socket
import tarfile
import threading
import tomllib
import urllib.error
import urllib.parse
import urllib.request
import xml.etree.ElementTree
import zipfile
from pathlib import Path

import bundles

ROOT = Path(__file__).resolve().parents[2]


def nearest_ephemeris(checkout: Path) -> Path:
    """The folder named ephemeris beside the checkout or beside a folder above it, as settings.gradle.kts finds it."""
    for folder in checkout.parents:
        candidate = folder / "ephemeris"
        if (candidate / "settings.gradle.kts").exists():
            return candidate
    return checkout.parent / "ephemeris"


EPHEMERIS = nearest_ephemeris(ROOT)
SETTINGS_FILE = ROOT / ".release" / "beta.properties"
SETTINGS_EXAMPLE = Path(__file__).resolve().parent / "beta.example.properties"
TESTER_GUIDE = Path(__file__).resolve().parent / "TESTERS.md"
CACHE = ROOT / "build" / "release-cache"
SERVER_RUN_FILES = ["eula.txt", "server.properties"]
SMOKE_SERVER = CACHE / "smoke-server"
SMOKE_SECONDS = 300
PACK_BRANCH = "pack"
# Each release's notes, written by hand: shown in game to whoever has not seen them, and heading the GitHub release's.
NOTES = "common/src/main/resources/assets/agesandtheart/changelog/{version}.txt"
PACK_RAW = "https://raw.githubusercontent.com/{slug}/{branch}/pack.toml"
ASSET_URL = "https://github.com/{slug}/releases/download/{tag}/{name}"

# The pack's entry for each jar, by the prefix the jar's name starts with.
JAR_ENTRIES = {
    "agesandtheart": "Ages and the Art",
    "agesandtheart_imaging": "Ages and the Art: Imaging",
    "agesandtheart_locomotion": "Ages and the Art: Locomotion",
    "ephemeris": "Ephemeris",
}

# The companions this repository builds beside Ages and the Art, by their prefix, each with the Gradle project it is in.
COMPANIONS = {
    "agesandtheart_imaging": "imaging",
    "agesandtheart_locomotion": "locomotion",
}

# The jars this repository builds and publishes on each release, by that prefix.
OUR_JARS = ("agesandtheart", *COMPANIONS)

# What the installer offers to leave out, on by default; a server without it refuses a player whose game has it.
OPTIONAL_ENTRIES = {
    "agesandtheart_imaging": "Take pictures of your Ages and frame them up or project them",
    "agesandtheart_locomotion": "Build trains, lifts, elevators, and gravity tracks",
}

STEPS = ["tag", "worktrees", "build", "jars", "pack", "bundles", "smoke", "publish"]

SERVER_CHECKS = ":common:releaseTest"
SERVER_CHECK_RESULTS = "common/build/test-results/releaseTest"

# What `:common:releaseTest` never reads. Its server is Fabric's with neither companion on it, and of the assets it reads
# only the language files.
UNREAD_BY_THE_SERVER_CHECKS = re.compile(
    r"(imaging|locomotion|neoforge|scripts)/|common/src/main/resources/assets/\w+/(?!lang/)|[^/]+\.md$"
)

# A source file with one of these imports is the client's: a dedicated server has none of these classes.
CLIENT_IMPORT = re.compile(r"^import (static )?(net\.minecraft\.client|com\.mojang\.blaze3d)\.", re.MULTILINE)

# Which pack entry carries each library the catalog pins, and how to read its version off the jar's name.
LIBRARY_PINS = [
    ("fabricApi", "fabric-api", r"fabric-api-(.+)\.jar"),
    ("flk", "fabric-language-kotlin", r"fabric-language-kotlin-(.+)\.jar"),
    ("forgeConfigApiPort", "forge-config-api-port", r"ForgeConfigAPIPort-v([0-9.]+)-"),
]


def fail(message: str) -> None:
    raise SystemExit(f"release: {message}")


def say(message: str) -> None:
    print(f"release: {message}", flush=True)


def git(*arguments: str, cwd: Path = ROOT, check: bool = True) -> str:
    result = subprocess.run(["git", *arguments], cwd=cwd, capture_output=True, text=True)
    if check and result.returncode != 0:
        fail(f"git {' '.join(arguments)}: {result.stderr.strip()}")
    return result.stdout.strip()


def is_ancestor(older: str, newer: str) -> bool:
    return subprocess.run(["git", "merge-base", "--is-ancestor", older, newer], cwd=ROOT).returncode == 0


def repository_slug(repository: Path) -> str:
    """`owner/name` of a repository's origin, from either spelling of a GitHub address."""
    address = git("remote", "get-url", "origin", cwd=repository)
    match = re.search(r"github\.com[:/]([^/]+/[^/]+?)(\.git)?$", address)
    if not match:
        fail(f"origin of {repository.name} is {address}, which is not a GitHub repository")
    return match.group(1)


def sha512_of(path: Path) -> str:
    return hashlib.sha512(path.read_bytes()).hexdigest()


def asset_name(jar_name: str) -> str:
    """A release asset's name, with the `+` a build version carries turned into something no host rewrites."""
    return jar_name.replace("+", "-")


def check_can_publish(slug: str) -> None:
    """Refuses unless the account `gh` is acting as can push to [slug], which is who publishes the release."""
    acting = subprocess.run(["gh", "api", "user", "-q", ".login"], capture_output=True, text=True)
    if acting.returncode != 0:
        fail("gh is not logged in: run 'gh auth login'")
    account = acting.stdout.strip()
    permissions = subprocess.run(["gh", "api", f"repos/{slug}", "-q", ".permissions.push"], capture_output=True, text=True)
    if permissions.stdout.strip() != "true":
        owner = slug.split("/")[0]
        fail(f"gh is acting as {account}, who cannot publish to {slug}: run 'gh auth switch -u {owner}' first")


def exists_online(url: str) -> bool:
    request = urllib.request.Request(url, method="HEAD", headers={"User-Agent": "agesandtheart-release"})
    try:
        with urllib.request.urlopen(request, timeout=30):
            return True
    except urllib.error.HTTPError as error:
        if error.code == 404:
            return False
        raise


def number_parts(version: str) -> tuple[int, ...]:
    """`0.161.0+26.3` reads (0, 161, 0): the dotted numbers before anything else."""
    match = re.match(r"\d+(\.\d+)*", version)
    if not match:
        fail(f"'{version}' has no version number in it")
    return tuple(int(part) for part in match.group(0).split("."))


def compatibility_line(version: str) -> tuple[int, ...]:
    """Below 1.0 the minor version is the breaking one, as `BuildMatch` reads it; from 1.0, the major."""
    major, minor, _ = number_parts(version)
    return (0, minor) if major == 0 else (major,)


VERSION_SHAPE = r"\d+\.\d+\.\d+"


def catalog_versions() -> dict:
    return tomllib.loads((ROOT / "libs.versions.toml").read_text())["versions"]


def last_release(minecraft: str) -> str | None:
    """The newest version tagged for [minecraft], or None before the first."""
    tags = [tag for tag in git("tag", "--list", f"v*-mc{minecraft}").splitlines() if tag]
    versions = sorted(number_parts(tag[1:]) for tag in tags)
    return ".".join(str(part) for part in versions[-1]) if versions else None


def ask_for_version(last: str | None) -> str:
    """The next patch, minor or major after [last], or any version typed in."""
    major, minor, patch = number_parts(last or "0.0.0")
    presets = [
        ("patch", f"{major}.{minor}.{patch + 1}"),
        ("minor", f"{major}.{minor + 1}.0"),
        ("major", f"{major + 1}.0.0"),
    ]
    print(f"The last release is {last}." if last else "Nothing has been released yet.")
    for number, (kind, version) in enumerate(presets, start=1):
        print(f"  {number}) {version}  {kind}")
    other = str(len(presets) + 1)
    print(f"  {other}) another version")
    try:
        while True:
            answer = input("Release which version? ").strip()
            if answer.isdigit() and 1 <= int(answer) <= len(presets):
                return presets[int(answer) - 1][1]
            typed = input("Version: ").strip() if answer == other else answer
            if re.fullmatch(VERSION_SHAPE, typed):
                return typed
            print(f"'{typed}' is neither a choice nor a version like 0.1.0")
    except EOFError:
        fail("no version given, and no terminal to ask for one")


def is_finished(state: dict) -> bool:
    """Whether a release's every step is done, which leaves nothing to resume."""
    return all(step in state["done"] for step in STEPS)


def release_in_progress(rehearsal: bool) -> str:
    """The version of the one release left unfinished under build/release/, for --resume without a version."""
    suffix = "-rehearsal"
    states = (ROOT / "build" / "release").glob("*/state.json")
    names = [path.parent.name for path in states if not is_finished(json.loads(path.read_text()))]
    versions = sorted(name.removesuffix(suffix) for name in names if name.endswith(suffix) == rehearsal)
    if not versions:
        fail("nothing to resume")
    if len(versions) > 1:
        fail(f"more than one release to resume ({', '.join(versions)}); name one")
    say(f"resuming {versions[0]}")
    return versions[0]


def read_properties(path: Path) -> dict[str, str]:
    properties = {}
    for line in path.read_text().splitlines():
        line = line.strip()
        if line and not line.startswith("#") and "=" in line:
            key, value = line.split("=", 1)
            properties[key.strip()] = value.strip()
    return properties


class Release:
    def __init__(self, version: str, rehearsal: bool, offline: bool):
        self.version = version
        self.rehearsal = rehearsal
        self.offline = offline or rehearsal
        catalog = catalog_versions()
        self.catalog = catalog
        self.minecraft = catalog["minecraft"]
        self.tag = f"v{version}-mc{self.minecraft}"
        self.build = f"{version}+{self.minecraft}"
        self.ephemeris_version = catalog["ephemeris"]
        self.ephemeris_tag = f"v{self.ephemeris_version}-mc{self.minecraft}"
        name = f"{version}-rehearsal" if rehearsal else version
        self.work = ROOT / "build" / "release" / name
        self.dist = ROOT / "dist" / name
        self.state_file = self.work / "state.json"
        self.state: dict = {"done": []}
        self.slug = repository_slug(ROOT)
        self.ephemeris_slug = repository_slug(EPHEMERIS)
        self.pack_url = PACK_RAW.format(slug=self.slug, branch=PACK_BRANCH)

    # --- state, so a failed release can be resumed rather than tagged again

    def load_state(self) -> None:
        if not self.state_file.exists():
            fail(f"nothing to resume: no {self.state_file}")
        self.state = json.loads(self.state_file.read_text())
        if is_finished(self.state):
            fail(f"{self.version} is finished; there is nothing to resume")

    def save_state(self) -> None:
        self.work.mkdir(parents=True, exist_ok=True)
        self.state_file.write_text(json.dumps(self.state, indent=2) + "\n")

    def is_done(self, step: str) -> bool:
        return step in self.state["done"]

    def mark_done(self, step: str) -> None:
        self.state["done"].append(step)
        self.save_state()

    @property
    def codebase(self) -> Path:
        return self.work / "codebase"

    @property
    def ephemeris_worktree(self) -> Path:
        return self.work / "ephemeris"

    @property
    def uses_published_ephemeris(self) -> bool:
        """A real, online release ships the Ephemeris jar its own release published, not a rebuild of it."""
        return not self.rehearsal and not self.offline

    @property
    def ephemeris_jar_name(self) -> str:
        return f"ephemeris-fabric-{self.minecraft}-{self.ephemeris_version}+{self.minecraft}.jar"

    def our_jar(self, prefix: str) -> Path:
        """One of this release's own jars, by its prefix, as the build leaves it in dist/."""
        return self.dist / "jars" / f"{prefix}-fabric-{self.minecraft}-{self.build}.jar"

    def jar_url(self, jar_name: str) -> str:
        """Where a jar of ours or Ephemeris's is, or will be, published."""
        is_ours = jar_name.startswith("agesandtheart")
        slug, tag = (self.slug, self.tag) if is_ours else (self.ephemeris_slug, self.ephemeris_tag)
        return ASSET_URL.format(slug=slug, tag=tag, name=urllib.parse.quote(asset_name(jar_name)))

    # --- step 0: refuse what cannot be released, before anything is made

    def preflight(self, commit_name: str) -> None:
        if not re.fullmatch(VERSION_SHAPE, self.version):
            fail(f"'{self.version}' is not a version like 0.1.0")
        if self.rehearsal:
            self.remove_worktrees()
            shutil.rmtree(self.work, ignore_errors=True)
            shutil.rmtree(self.dist, ignore_errors=True)
        if self.work.exists():
            fail(f"{self.work} exists from an earlier attempt: --resume it, or remove it and run 'git worktree prune'")
        if self.dist.exists():
            fail(f"{self.dist} already holds a release")
        commit = git("rev-parse", "--verify", f"{commit_name}^{{commit}}")
        self.state["commit"] = commit

        released = [tag for tag in git("tag", "--list", f"v*-mc{self.minecraft}").splitlines() if tag]
        versions = sorted((number_parts(tag[1:]), tag) for tag in released)
        if versions and versions[-1][0] >= number_parts(self.version):
            fail(f"{self.version} is not after the last release, {versions[-1][1]}")
        if git("rev-parse", "-q", "--verify", f"refs/tags/{self.tag}", check=False):
            fail(f"{self.tag} already exists here")
        if not self.offline:
            result = subprocess.run(["git", "ls-remote", "--tags", "origin", f"refs/tags/{self.tag}"],
                                    cwd=ROOT, capture_output=True, text=True, timeout=30)
            if result.returncode != 0:
                fail("origin cannot be reached; fix the remote or pass --offline")
            if result.stdout.strip():
                fail(f"{self.tag} already exists on origin")
            if not self.rehearsal:
                check_can_publish(self.slug)
            git("fetch", "-q", "origin", "main", PACK_BRANCH)
            # A release from a commit origin's main lacks leaves the next release, from any machine, without it.
            if not self.rehearsal and not is_ancestor(commit, "origin/main"):
                fail(f"{commit[:8]} is not on origin's main: push main first, so the next release starts from it")
            self.catch_the_pack_up()

        record = git("show", f"{commit}:common/compatibility.record")
        recorded_line = next(line.split("=", 1)[1] for line in record.splitlines() if line.startswith("line="))
        if compatibility_line(self.version) < number_parts(recorded_line):
            fail(f"the content at {commit[:8]} needs a release on line {recorded_line} or later, and {self.version} is not")
        notes = NOTES.format(version=self.version)
        if subprocess.run(["git", "cat-file", "-e", f"{commit}:{notes}"], cwd=ROOT, capture_output=True).returncode != 0:
            fail(f"{commit[:8]} has no {notes}: write this release's notes first")

        self.check_tools()
        self.check_ephemeris()
        self.check_pack()
        self.check_settings()
        missing_run_files = [name for name in SERVER_RUN_FILES if not (ROOT / "fabric/runs/server" / name).exists()]
        if missing_run_files:
            fail("the server checks need fabric/runs/server set up: run ./gradlew :fabric:runServer once")
        self.state["last_tag"] = versions[-1][1] if versions else None

    def catch_the_pack_up(self) -> None:
        """
        Fast-forwards the local pack branch to origin's, so a release is never committed on a pack another
        machine has moved on from — that push is the last step, after the release is already public. Refuses a
        pack with commits origin does not have. Expects `origin/pack` freshly fetched.
        """
        local = git("rev-parse", "-q", "--verify", f"refs/heads/{PACK_BRANCH}", check=False)
        remote = git("rev-parse", f"origin/{PACK_BRANCH}")
        if local == remote:
            return
        if local and not is_ancestor(local, remote):
            fail(f"'{PACK_BRANCH}' has commits origin's does not: push or reconcile it, then run again")
        git("update-ref", f"refs/heads/{PACK_BRANCH}", remote, *([local] if local else []))
        say(f"'{PACK_BRANCH}' was behind origin's; brought it up to {remote[:8]}")
        
    def check_tools(self) -> None:
        needed = ["packwiz"] if self.offline else ["packwiz", "gh"]
        missing = [tool for tool in needed if shutil.which(tool) is None]
        if missing:
            fail(f"not on PATH: {', '.join(missing)} (notes/release-process.md)")

    def check_ephemeris(self) -> None:
        if not (EPHEMERIS / ".git").exists():
            fail(f"no Ephemeris repository at {EPHEMERIS}")
        tagged = git("rev-parse", "-q", "--verify", f"refs/tags/{self.ephemeris_tag}", cwd=EPHEMERIS, check=False)
        if tagged:
            self.state["ephemeris_ref"] = self.ephemeris_tag
        elif self.rehearsal:
            self.state["ephemeris_ref"] = git("rev-parse", "HEAD", cwd=EPHEMERIS)
            say(f"Ephemeris has no {self.ephemeris_tag}; rehearsing against its HEAD")
        else:
            fail(f"Ephemeris {self.ephemeris_version} is not released: run scripts/release.sh "
                 f"{self.ephemeris_version} in {EPHEMERIS}, or move the catalog's 'ephemeris'")
        if self.uses_published_ephemeris and not exists_online(self.jar_url(self.ephemeris_jar_name)):
            fail(f"Ephemeris {self.ephemeris_version} is tagged but has no jar published at "
                 f"{self.jar_url(self.ephemeris_jar_name)}: finish its release first")

    def check_pack(self) -> None:
        if not git("rev-parse", "-q", "--verify", f"refs/heads/{PACK_BRANCH}", check=False):
            fail(f"no '{PACK_BRANCH}' branch (notes/release-process.md §4)")
        pack = tomllib.loads(git("show", f"{PACK_BRANCH}:pack.toml"))
        if pack["versions"]["minecraft"] != self.minecraft:
            fail(f"the pack is for Minecraft {pack['versions']['minecraft']}, not {self.minecraft}")
        if number_parts(pack["versions"]["fabric"]) < number_parts(self.catalog["fabricLoader"]):
            fail(f"the pack's Fabric loader {pack['versions']['fabric']} is older than the catalog's {self.catalog['fabricLoader']}")
        for catalog_key, entry, pattern in LIBRARY_PINS:
            meta = tomllib.loads(git("show", f"{PACK_BRANCH}:mods/{entry}.pw.toml"))
            match = re.search(pattern, meta["filename"])
            if not match:
                fail(f"cannot read a version off the pack's {meta['filename']}")
            if number_parts(match.group(1)) < number_parts(self.catalog[catalog_key]):
                fail(f"the pack's {entry} {match.group(1)} is older than the catalog's {self.catalog[catalog_key]}")

    def check_settings(self) -> None:
        if not SETTINGS_FILE.exists():
            fail(f"no {SETTINGS_FILE.relative_to(ROOT)}: copy {SETTINGS_EXAMPLE.relative_to(ROOT)} there and fill it in")
        settings = read_properties(SETTINGS_FILE)
        missing = [key for key in read_properties(SETTINGS_EXAMPLE) if key not in settings]
        if missing:
            fail(f"{SETTINGS_FILE.relative_to(ROOT)} is missing {', '.join(missing)}")
        if settings["server.address"].startswith("example.invalid") and not self.rehearsal:
            fail(f"{SETTINGS_FILE.relative_to(ROOT)} still names example.invalid as the server")

    # --- the steps

    def tag_commit(self) -> None:
        git("tag", "-a", self.tag, self.state["commit"], "-m", f"Ages and the Art {self.version} for Minecraft {self.minecraft}")

    def make_worktrees(self) -> None:
        # A release directory removed by hand leaves its worktrees registered in both repositories.
        git("worktree", "prune")
        git("worktree", "prune", cwd=EPHEMERIS)
        git("worktree", "add", "--detach", str(self.codebase), self.tag)
        git("worktree", "add", "--detach", str(self.ephemeris_worktree), self.state["ephemeris_ref"], cwd=EPHEMERIS)
        server_run = self.codebase / "fabric/runs/server"
        server_run.mkdir(parents=True, exist_ok=True)
        for name in SERVER_RUN_FILES:
            shutil.copy2(ROOT / "fabric/runs/server" / name, server_run / name)

    def build_and_check(self) -> None:
        """
        The jars and the checks in one run of Gradle, the server checks only where something they read has changed. One
        that fails keeps none of the others from running, and a resumed release runs again only the server checks that
        failed: those that passed did so on the same commit.
        """
        tasks = [":fabric:build", *[f":{project}:fabric:build" for project in COMPANIONS.values()], ":locomotion:common:test"]
        last = self.state.get("last_tag")
        read = self.changes_the_server_checks_read(last) if last else []
        if last and not read:
            say(f"leaving out the server checks: nothing they read has changed since {last}, which passed them")
        else:
            if read:
                say(f"the server checks run: they read {len(read)} of the files changed since {last}, such as {read[0]}")
            tasks += self.server_checks_left()
        try:
            self.gradle(self.codebase, "build", "--continue", *tasks)
        except SystemExit:
            self.remember_the_failed_server_checks()
            raise

    def server_checks_left(self) -> list[str]:
        """The task that runs the server checks, narrowed to those an earlier attempt left failing, or nothing where it left none."""
        failed = self.state.get("failed_server_checks")
        if failed is None:
            return [SERVER_CHECKS]
        if not failed:
            say("leaving out the server checks: an earlier attempt passed them on this commit")
            return []
        say(f"running again only the server checks that failed: {', '.join(name.rsplit('.', 1)[-1] for name in failed)}")
        return [SERVER_CHECKS, *(argument for name in failed for argument in ("--tests", name))]

    def remember_the_failed_server_checks(self) -> None:
        """
        Which server checks the attempt that just failed left failing, for a resume to run again. An attempt whose server
        checks never finished says nothing of them, and leaves what is known as it was.
        """
        log = (self.work / "logs" / "build.log").read_text()
        has_run = re.search(rf"^> Task {SERVER_CHECKS}( FAILED)?$", log, re.MULTILINE)
        if not has_run or "\nBUILD FAILED" not in log:
            return
        failure = re.search(rf"^Execution failed for task '{SERVER_CHECKS}'.*\n(.*)", log, re.MULTILINE)
        if failure is None:
            self.state["failed_server_checks"] = []
        elif "There were failing tests" in failure.group(1):
            failed = failed_specs(self.codebase / SERVER_CHECK_RESULTS)
            if failed:
                self.state["failed_server_checks"] = failed
        self.save_state()

    def changes_the_server_checks_read(self, last: str) -> list[str]:
        """The files changed since the release tagged [last] that the server checks may read; any not known to be unread counts."""
        commit = self.state["commit"]
        changed = git("diff", "--name-only", "--no-renames", last, commit).splitlines()

        def is_the_clients(path: str) -> bool:
            if not path.endswith((".kt", ".java")) or "/src/main/" not in path:
                return False
            versions = [git("show", f"{revision}:{path}", check=False) for revision in (last, commit)]
            return all(CLIENT_IMPORT.search(source) for source in versions if source)

        return [path for path in changed if not UNREAD_BY_THE_SERVER_CHECKS.match(path) and not is_the_clients(path)]

    def collect_jars(self) -> None:
        ours = self.codebase / f"fabric/build/libs/agesandtheart-fabric-{self.minecraft}-{self.build}.jar"
        companions = [self.codebase / f"{project}/fabric/build/libs/{prefix}-fabric-{self.minecraft}-{self.build}.jar"
                      for prefix, project in COMPANIONS.items()]
        ephemeris_build = f"{self.ephemeris_version}+{self.minecraft}"
        for jar in (ours, *companions):
            self.expect_jar(jar, self.build)
        jars = self.dist / "jars"
        jars.mkdir(parents=True, exist_ok=True)
        if self.uses_published_ephemeris:
            ephemeris = bundles.fetched(self.jar_url(self.ephemeris_jar_name), jars, self.ephemeris_jar_name)
            self.expect_jar(ephemeris, ephemeris_build)
        else:
            self.gradle(self.ephemeris_worktree, "build-ephemeris", ":fabric:assemble")
            ephemeris = self.ephemeris_worktree / f"fabric/build/libs/{self.ephemeris_jar_name}"
            if not ephemeris.exists() and self.rehearsal:
                built = (self.ephemeris_worktree / "fabric/build/libs").glob(f"ephemeris-fabric-{self.minecraft}-*.jar")
                ephemeris = next(jar for jar in built if not jar.stem.endswith(("-sources", "-javadoc")))
            elif not self.rehearsal:
                self.expect_jar(ephemeris, ephemeris_build)
        with zipfile.ZipFile(ours) as jar:
            build_properties = jar.read("agesandtheart-build.properties").decode()
        if f"build={self.build}" not in build_properties.splitlines():
            fail(f"the jar's build properties do not say build={self.build}")
        for jar in (ours, *companions, ephemeris):
            if jar.parent != jars:
                shutil.copy2(jar, jars / jar.name)

    def expect_jar(self, jar: Path, version: str) -> None:
        if not jar.exists():
            fail(f"no {jar.relative_to(self.work)}: the build did not read the tag")
        with zipfile.ZipFile(jar) as archive:
            declared = json.loads(archive.read("fabric.mod.json"))["version"]
        if declared != version:
            fail(f"{jar.name} says {declared}, not {version}")

    def assemble_pack(self) -> None:
        """The pack branch as it stands, with an entry for each jar naming where its release asset is, and this release's version."""
        pack = self.dist / "pack"
        if pack.exists():
            shutil.rmtree(pack)
        pack.mkdir(parents=True)
        archive = subprocess.run(["git", "archive", PACK_BRANCH], cwd=ROOT, capture_output=True, check=True).stdout
        with tarfile.open(fileobj=io.BytesIO(archive)) as tar:
            tar.extractall(pack, filter="data")
        for jar in sorted((self.dist / "jars").iterdir()):
            prefix = jar.name.split("-", 1)[0]
            lines = [
                f'name = "{JAR_ENTRIES[prefix]}"',
                f'filename = "{jar.name}"',
                'side = "both"',
                "",
                "[download]",
                f'url = "{self.jar_url(jar.name)}"',
                'hash-format = "sha512"',
                f'hash = "{sha512_of(jar)}"',
                "",
            ]
            if prefix in OPTIONAL_ENTRIES:
                lines += ["[option]", "optional = true", "default = true", f'description = "{OPTIONAL_ENTRIES[prefix]}"', ""]
            (pack / "mods" / f"{prefix}.pw.toml").write_text("\n".join(lines))
        self.set_pack_version(pack)

    def set_pack_version(self, pack: Path) -> None:
        manifest = pack / "pack.toml"
        manifest.write_text(re.sub(r'(?m)^version = ".*"$', f'version = "{self.build}"', manifest.read_text()))
        subprocess.run(["packwiz", "refresh"], cwd=pack, check=True, capture_output=True)

    def make_bundles(self) -> None:
        settings = read_properties(SETTINGS_FILE)
        release = bundles.Release(self.version, self.minecraft, self.catalog["fabricLoader"], self.lwjgl(), self.pack_url)
        bundles.mods_of(self.dist / "pack", CACHE, self.dist / "jars")
        bootstrap = bundles.bootstrap_jar(settings, CACHE)
        made = [
            bundles.prism_instance(self.dist, release, settings, bootstrap),
            bundles.windows_portable(self.dist, release, settings, bootstrap, CACHE),
            bundles.server(self.dist, release, settings, bootstrap, CACHE),
        ]
        guide = TESTER_GUIDE.read_text()
        for placeholder, value in (("@VERSION@", self.version), ("@ADDRESS@", settings["server.address"]),
                                   ("@FEEDBACK@", settings["feedback"])):
            guide = guide.replace(placeholder, value)
        (self.dist / "TESTERS.md").write_text(guide)
        (self.dist / "CHANGELOG.md").write_text(self.changelog())
        self.state["bundles"] = [str(path) for path in made]

    def boot_the_server_bundle(self) -> None:
        """
        Starts the server bundle outside any dev environment, with the mods its pack names put in by hand, and
        writes an Age in it. The dev game is widened and transformed by the build, so this is the only step
        that sees the jars as a player's game will. It does not run the bootstrap, which is a rehearsal's walk.
        The folder persists so the vanilla server is downloaded once.
        """
        say("booting the server bundle (log: build/release-cache/smoke-server/logs/latest.log)")
        for transient in ("mods", "world", "logs", "crash-reports"):
            shutil.rmtree(SMOKE_SERVER / transient, ignore_errors=True)
        SMOKE_SERVER.mkdir(parents=True, exist_ok=True)
        server_zip = next(Path(path) for path in self.state["bundles"] if path.endswith("-server.zip"))
        with zipfile.ZipFile(server_zip) as archive:
            archive.extractall(SMOKE_SERVER)
        (SMOKE_SERVER / "mods").mkdir()
        for mod in bundles.mods_of(self.dist / "pack", CACHE, self.dist / "jars"):
            if mod.is_for_servers:
                shutil.copy2(mod.path, SMOKE_SERVER / "mods" / mod.filename)
        shutil.copy2(ROOT / "fabric/runs/server/eula.txt", SMOKE_SERVER / "eula.txt")
        with socket.socket() as probe:
            probe.bind(("127.0.0.1", 0))
            port = probe.getsockname()[1]
        (SMOKE_SERVER / "server.properties").write_text(
            f"server-port={port}\nonline-mode=false\nenable-rcon=false\npause-when-empty-seconds=0\n"
        )
        java = Path(java_environment().get("JAVA_HOME", "")) / "bin" / "java"
        server = subprocess.Popen(
            [str(java) if java.exists() else "java", "-Xmx3G", "-jar", "fabric-server-launch.jar", "nogui"],
            cwd=SMOKE_SERVER, stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True,
        )
        # Ends the read below by closing the server's output, should it go quiet.
        watchdog = threading.Timer(SMOKE_SECONDS, server.kill)
        watchdog.start()
        try:
            self.await_line(server, "Done (", "the server never finished starting")
            server.stdin.write("age write smoke 1 age gentle landmass\n")
            server.stdin.flush()
            self.await_line(server, "Created Age agesandtheart:smoke", "the server could not write an Age")
            server.stdin.write("stop\n")
            server.stdin.flush()
            server.wait(timeout=60)
        finally:
            watchdog.cancel()
            if server.poll() is None:
                server.kill()

    def await_line(self, server: subprocess.Popen, wanted: str, failure: str) -> None:
        for line in server.stdout:
            if wanted in line:
                return
            # A mod's own printout, such as Create's complaint that a config it is about to write is missing on a
            # first boot. A server that fails still stops, and the end of its output fails below.
            if "[STDERR]" in line:
                continue
            if "Exception" in line or "/ERROR]" in line:
                fail(f"{failure}: {line.strip()} (see {SMOKE_SERVER / 'logs/latest.log'})")
        fail(f"{failure} (see {SMOKE_SERVER / 'logs/latest.log'})")

    def lwjgl(self) -> str:
        """The LWJGL Prism pairs with this Minecraft, which an instance names beside it."""
        url = f"https://meta.prismlauncher.org/v1/net.minecraft/{self.minecraft}.json"
        with urllib.request.urlopen(url) as response:
            requires = json.load(response)["requires"]
        requirement = next(entry for entry in requires if entry["uid"] == "org.lwjgl3")
        return requirement.get("suggests") or requirement["equals"]

    def changelog(self) -> str:
        """The release's notes, then every commit's subject since the last release, oldest first."""
        heading = f"# Ages and the Art {self.build}\n\n"
        notes = git("show", f"{self.tag}:{NOTES.format(version=self.version)}") + "\n\n"
        last = self.state.get("last_tag")
        if not last:
            return heading + notes + "The first release of the beta.\n"
        subjects = git("log", "--reverse", "--format=- %s", f"{last}..{self.tag}")
        return heading + notes + f"Every change since {last}:\n\n{subjects}\n"

    def confirm_and_publish(self) -> None:
        commit = git("log", "-1", "--format=%h %s", self.state["commit"])
        print()
        print(f"  Ages and the Art {self.build}")
        print(f"  commit     {commit}")
        print(f"  Ephemeris  {self.state['ephemeris_ref']}")
        print(f"  out        {self.dist}")
        for bundle in self.state["bundles"]:
            print(f"             {Path(bundle).name}")
        print(f"  pack       {self.pack_url}")
        print()
        if self.rehearsal:
            return
        if self.offline:
            say(f"tagged {self.tag} locally (offline); push it, publish its release and push '{PACK_BRANCH}' when origin is back")
        else:
            answer = input(f"Publish {self.tag} as a release on {self.slug}, then move the pack? [y/N] ")
            if answer.strip().lower() != "y":
                fail("not published; nothing left the machine (the tag is removed)")
            self.publish_release()
        self.commit_pack()
        if not self.offline:
            git("push", "origin", PACK_BRANCH)

    def publish_release(self) -> None:
        """
        The tag, then the release with our jars on it, each checked by downloading it back. Only then does the
        pack name them, so no client is ever pointed at a file that is not there.
        """
        git("push", "origin", self.tag)
        self.state["tag_pushed"] = True
        self.save_state()
        jars = [self.our_jar(prefix) for prefix in OUR_JARS]
        staged = []
        for jar in jars:
            asset = self.dist / "assets" / asset_name(jar.name)
            asset.parent.mkdir(exist_ok=True)
            shutil.copy2(jar, asset)
            staged.append(str(asset))
        already_released = subprocess.run(["gh", "release", "view", self.tag, "--repo", self.slug],
                                          capture_output=True).returncode == 0
        if already_released:
            subprocess.run(["gh", "release", "upload", self.tag, *staged, "--repo", self.slug, "--clobber"], check=True)
        else:
            subprocess.run(["gh", "release", "create", self.tag, *staged, "--repo", self.slug, "--verify-tag",
                            "--prerelease", "--title", f"Ages and the Art {self.build}",
                            "--notes-file", str(self.dist / "CHANGELOG.md")], check=True)
        for jar in jars:
            request = urllib.request.Request(self.jar_url(jar.name), headers={"User-Agent": "agesandtheart-release"})
            with urllib.request.urlopen(request, timeout=120) as response:
                published = hashlib.sha512(response.read()).hexdigest()
            if published != sha512_of(jar):
                fail(f"the jar published at {self.jar_url(jar.name)} is not the one that was built; the pack is not moved")
        say(f"published {self.tag}")

    def commit_pack(self) -> None:
        """The pack branch's record of this release: its version and an entry for each jar."""
        worktree = self.work / "pack"
        git("worktree", "remove", "--force", str(worktree), check=False)
        git("worktree", "prune")
        if not self.offline:
            # Asked again: a release takes minutes, and another machine may have moved the pack meanwhile.
            git("fetch", "-q", "origin", PACK_BRANCH)
            self.catch_the_pack_up()
        git("worktree", "add", str(worktree), PACK_BRANCH)
        for prefix in JAR_ENTRIES:
            shutil.copy2(self.dist / "pack" / "mods" / f"{prefix}.pw.toml", worktree / "mods" / f"{prefix}.pw.toml")
        self.set_pack_version(worktree)
        git("add", "-A", cwd=worktree)
        git("commit", "-q", "-m", f"Ages and the Art {self.build}", cwd=worktree)

    def gradle(self, project: Path, log_name: str, *tasks: str) -> None:
        log = self.work / "logs" / f"{log_name}.log"
        log.parent.mkdir(parents=True, exist_ok=True)
        say(f"{' '.join(tasks)} in {project.name} (log: {log.relative_to(ROOT)})")
        with log.open("w") as out:
            result = subprocess.run(["./gradlew", "--console=plain", *tasks], cwd=project, stdout=out,
                                    stderr=subprocess.STDOUT, env=java_environment())
        if result.returncode != 0:
            print("".join(log.read_text().splitlines(keepends=True)[-40:]), file=sys.stderr)
            fail(f"{' '.join(tasks)} failed; the whole log is {log}")

    def remove_worktrees(self) -> None:
        """Each worktree this release made, and anything a build wrote back into one after it was removed."""
        for worktree, repository in ((self.codebase, ROOT), (self.ephemeris_worktree, EPHEMERIS), (self.work / "pack", ROOT)):
            git("worktree", "remove", "--force", str(worktree), cwd=repository, check=False)
            shutil.rmtree(worktree, ignore_errors=True)
            git("worktree", "prune", cwd=repository)

    def remove_tag(self) -> None:
        git("tag", "-d", self.tag, check=False)

    def run(self) -> None:
        actions = {
            "tag": self.tag_commit,
            "worktrees": self.make_worktrees,
            "build": self.build_and_check,
            "jars": self.collect_jars,
            "pack": self.assemble_pack,
            "bundles": self.make_bundles,
            "smoke": self.boot_the_server_bundle,
            "publish": self.confirm_and_publish,
        }
        try:
            for step in STEPS:
                if self.is_done(step):
                    continue
                actions[step]()
                self.mark_done(step)
        except BaseException:
            if not self.is_done("publish") and not self.state.get("tag_pushed"):
                self.remove_tag()
                self.state["done"] = [step for step in self.state["done"] if step != "tag"]
                self.save_state()
            raise
        if self.rehearsal:
            self.remove_tag()
        self.remove_worktrees()
        say(f"{'rehearsed' if self.rehearsal else 'released'} {self.build}: {self.dist}")


def failed_specs(results: Path) -> list[str]:
    """The class of every spec with a failure among a test task's [results], or none where one failed outside any spec."""
    suites = [xml.etree.ElementTree.parse(path).getroot() for path in sorted(results.glob("TEST-*.xml"))]
    failed = [suite.get("name") for suite in suites if int(suite.get("failures")) + int(suite.get("errors")) > 0]
    return failed if all(re.fullmatch(r"[\w.]+", name) for name in failed) else []


def java_environment() -> dict[str, str]:
    """The JDK `.sdkmanrc` pins, when SDKMAN has it, since a non-login shell may have none at all."""
    environment = dict(os.environ)
    sdkmanrc = ROOT / ".sdkmanrc"
    if sdkmanrc.exists():
        pinned = read_properties(sdkmanrc).get("java")
        home = Path.home() / ".sdkman/candidates/java" / (pinned or "")
        if pinned and home.is_dir():
            environment["JAVA_HOME"] = str(home)
            environment["PATH"] = f"{home / 'bin'}:{environment['PATH']}"
    return environment


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("version", nargs="?")
    parser.add_argument("commit", nargs="?")
    parser.add_argument("--resume", action="store_true")
    parser.add_argument("--rehearse", action="store_true")
    parser.add_argument("--offline", action="store_true")
    arguments = parser.parse_args()

    version, commit = arguments.version, arguments.commit
    # A lone argument that is no version is the commit, with the version still to be asked for.
    if version is not None and commit is None and not re.fullmatch(VERSION_SHAPE, version):
        version, commit = None, version
    if version is None and arguments.resume:
        version = release_in_progress(arguments.rehearse)
    elif version is None:
        version = ask_for_version(last_release(catalog_versions()["minecraft"]))

    release = Release(version, rehearsal=arguments.rehearse, offline=arguments.offline)
    if arguments.resume:
        release.load_state()
        if not release.is_done("tag"):
            release.check_ephemeris()
        if not release.offline:
            check_can_publish(release.slug)
    else:
        release.preflight(commit or "HEAD")
        release.save_state()
    release.run()


if __name__ == "__main__":
    main()
