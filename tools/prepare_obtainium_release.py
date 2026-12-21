"""Prepare local Obtainium bundles. Never create tags, push or upload."""
import argparse
import datetime
import json
import os
from pathlib import Path
import re
import shlex
import shutil
import subprocess
import sys
import tempfile
import zipfile

import release_tools as release
from release_tools import ROOT, PACKAGE, ReleaseError, digest, require, run

REPO = "jnesew/PlainPodDroid"


def version_key(name):
    require(release.VERSION.fullmatch(name), f"Invalid version {name!r}.")
    stable, _, rc = name.partition("-rc.")
    parts = stable.split(".")
    require(all(str(int(n)) == n for n in parts) and
            (not rc or (int(rc) > 0 and str(int(rc)) == rc)), "Use X.Y.Z or X.Y.Z-rc.N starting at rc.1.")
    return (*map(int, parts), not rc, int(rc or 0))


def validate_history(records, name, code, commit, candidate):
    current = version_key(name)
    existing = None
    for item in records:
        previous = version_key(item["version_name"])
        if previous == current:
            require(not candidate and existing is None and item["commit"] == commit and
                    item["version_code"] == code, "Version already released. Choose a new version and code.")
            existing = item
        else:
            require(previous < current and item["version_code"] < code,
                    f"Choose a newer version and higher code than {item['version_name']} ({item['version_code']}).")
    return existing


def api(endpoint, *options):
    return json.loads(run(["gh", "api", "--hostname", "github.com", f"repos/{REPO}/{endpoint}", *options]).stdout)


def remote_tag(tag):
    target = api(f"git/ref/tags/{tag}")["object"]
    if target["type"] == "tag":
        require(re.fullmatch("[0-9a-f]{40}", target["sha"]), "Invalid annotated tag.")
        target = api("git/tags/" + target["sha"])["object"]
    require(target["type"] == "commit" and re.fullmatch("[0-9a-f]{40}", target["sha"]),
            f"Missing commit for {tag}.")
    return target["sha"]


def download(tmp, asset):
    checksum = asset["digest"]
    require(checksum and re.fullmatch("sha256:[0-9a-f]{64}", checksum), "Missing GitHub APK SHA-256.")
    path = tmp / (checksum[7:] + ".apk")
    if not path.exists():
        with path.open("xb") as output:
            result = subprocess.run(["gh", "api", "--hostname", "github.com",
                                     f"repos/{REPO}/releases/assets/{int(asset['id'])}",
                                     "-H", "Accept: application/octet-stream"], stdout=output)
        require(result.returncode == 0, "Downloading published APK failed.")
    require(digest(path) == checksum[7:], "Published APK digest mismatch.")
    return path


def published(tmp, sdk, certificate, tag, commit, candidate):
    if not candidate:
        local = run(["git", "rev-parse", "--verify", f"refs/tags/{tag}^{{commit}}"]).stdout.strip()
        require(local == commit == remote_tag(tag), f"Both local and GitHub {tag} must point to HEAD.")
        require(api(f"compare/{commit}...main")["status"] in ("identical", "ahead"),
                "Release commit must be on GitHub main.")
    records, assets = [], {}
    for page in api("releases", "--paginate", "--slurp"):
        for item in page:
            if item["draft"]:
                continue
            ref = item["tag_name"]
            name = ref.removeprefix("v")
            version_key(name)
            require(ref == "v" + name and name not in assets, "Unexpected or duplicate GitHub release.")
            apks = [a for a in item["assets"] if a["name"].lower().endswith(".apk")]
            require(len(apks) == 1 and apks[0]["name"] == f"PlainPodDroid-{name}.apk",
                    f"Expected one Obtainium APK for {ref}.")
            path = download(tmp, apks[0])
            info = run([sdk / "build-tools" / release.BUILD_TOOLS / "aapt2", "dump", "badging", path]).stdout
            match = re.match(r"package: name='([^']+)' versionCode='([0-9]+)' versionName='([^']+)'", info)
            require(match and match[1] == PACKAGE and match[3] == name and
                    not re.search(r"(?m)^application-debuggable", info), f"Unexpected published APK for {ref}.")
            code = int(match[2])
            require(0 < code < 2100000000, f"Bad version code for {ref}.")
            release.verify_release_signatures(path, sdk, code, certificate)
            assets[name] = path
            records.append(dict(version_name=name, version_code=code, commit=remote_tag(ref),
                                sha256=apks[0]["digest"][7:], prerelease=item["prerelease"]))
    require(records, "No published PPodcast APK baseline found.")
    return sorted(records, key=lambda row: row["version_code"]), assets


def next_version(name, code, history, kind):
    current = version_key(name)
    latest = max([current] + [version_key(row["version_name"]) for row in history])
    new_code = max([code] + [row["version_code"] for row in history]) + 1
    require(new_code < 2100000000, "No supported version code remains.")
    if kind in ("rc", "promote"):
        require(current == latest and not current[3], "Start with a current -rc.N version.")
        suffix = "" if kind == "promote" else f"-rc.{current[4]+1}"
        return name.partition("-rc.")[0] + suffix, new_code
    parts = list(latest[:3])
    index = ("major", "minor", "patch").index(kind.removesuffix("-rc"))
    parts[index] += 1
    parts[index+1:] = [0] * (2-index)
    return ".".join(map(str, parts)) + ("-rc.1" if kind.endswith("-rc") else ""), new_code


def bump(name, code):
    notes = ROOT / f"docs/release-notes/{name}.md"
    changes = ROOT / f"fastlane/metadata/android/en-US/changelogs/{code}.txt"
    additions = {notes: f"# PPodcast {name}\n\nTODO: Write release notes.\n",
                 changes: "TODO: Summarize the changes for listeners.\n"}
    changelog = ROOT / "CHANGELOG.md"
    properties = ROOT / "gradle.properties"
    recipe = ROOT / f"distribution/fdroid/{PACKAGE}.yml"
    originals = {p: p.read_text() for p in (properties, recipe, changelog)}
    require(not any(p.exists() or p.is_symlink() for p in additions) and
            not any(p.is_symlink() for p in originals), "Refusing to overwrite notes or edit symlinks.")
    updates = originals.copy()
    for path, key, value in ((properties, "plainPodDroidVersionName=", name),
                             (properties, "plainPodDroidVersionCode=", code),
                             (recipe, "CurrentVersion: ", name), (recipe, "CurrentVersionCode: ", code)):
        updates[path], count = re.subn("^" + key + ".*$", key + str(value), updates[path], flags=re.M)
        require(count == 1, f"Expected exactly one {key} in {path.name}.")
    require(not re.search("^## " + re.escape(name) + r"(?: |$)", originals[changelog], re.M),
            "Changelog entry already exists.")
    entry = f"## {name} — {datetime.date.today()}\n\nTODO: Summarize changes.\n\n"
    updates[changelog], count = re.subn("^## ", entry + "## ", originals[changelog], count=1, flags=re.M)
    require(count, "Missing changelog headings.")
    created = []
    try:
        for path, text in additions.items():
            with path.open("x") as output:
                created.append(path)
                output.write(text)
        for path, text in updates.items():
            path.write_text(text)
    except BaseException:
        for path in created:
            path.unlink(missing_ok=True)
        for path, text in originals.items():
            if path.read_text() != text:
                path.write_text(text)
        raise
    print(f"Prepared {name} (code {code}). Replace the TODO text in all three files before committing.")


def file_hashes(directory):
    require(directory.is_dir() and not directory.is_symlink(), f"Unsafe bundle path: {directory}")
    entries = list(directory.iterdir())
    require(all(p.is_file() and not p.is_symlink() for p in entries), "Unexpected bundle directory or symlink.")
    return {p.name: digest(p) for p in entries}


def saved_apk(directory, identity, filename):
    require(not directory.is_symlink(), "Refusing a symlinked bundle.")
    if not directory.exists():
        return None
    hashes = file_hashes(directory)
    require(set(hashes) == {filename, filename + ".sha256", "release.json", "release-notes.md",
                            "changelog-en-US.txt"}, f"Wrong bundle contents in {directory}.")
    manifest = json.loads((directory / "release.json").read_text())
    require(all(manifest[key] == value for key, value in identity.items()),
            f"Different source, channel or identity in {directory}.")
    del hashes["release.json"], hashes[filename + ".sha256"]
    require(manifest["files"] == hashes and (directory / (filename + ".sha256")).read_bytes() ==
            f"{hashes[filename]}  {filename}\n".encode(), f"Modified bundle in {directory}.")
    return directory / filename


def finish(staging, destination):
    require(not destination.is_symlink(), "Refusing a symlinked destination.")
    if destination.exists():
        require(file_hashes(staging) == file_hashes(destination),
                f"Conflicting bundle in {destination}. Existing files preserved.")
    else:
        staging.rename(destination)


def build(args, tmp, reuse, name, code, commit):
    candidate = tmp / "candidate"
    release.prepare(argparse.Namespace(output=candidate, sdk=args.sdk, offline=args.offline or args.development))
    provenance, unsigned = release.checked_candidate(candidate, name, code, commit)
    if args.development:
        return provenance, unsigned
    if reuse:
        signed, expected_hash = reuse
    else:
        signed = tmp / "signed.apk"
        release.sign_prepared(argparse.Namespace(candidate=candidate, release_root=None, output=signed,
                              sdk=args.sdk, keystore=args.keystore, alias=args.alias, cert_sha256=args.cert_sha256))
        expected_hash = digest(signed)
    packet = tmp / "packet"
    release.package_release(argparse.Namespace(candidate=candidate, output=packet, apk=signed,
                            sdk=args.sdk, cert_sha256=args.cert_sha256))
    receipt = json.loads((packet / "PROVENANCE.json").read_text())
    verified = packet / receipt["asset"]
    require(digest(verified) == expected_hash, "Signed APK changed during preparation.")
    return receipt, verified


def stage(tmp, apk, receipt, identity, baseline, filename, notes, changes):
    bundle = tmp / "bundle"
    bundle.mkdir(mode=0o700)
    shutil.copyfile(apk, bundle / filename)
    shutil.copyfile(notes, bundle / "release-notes.md")
    shutil.copyfile(changes, bundle / "changelog-en-US.txt")
    files = file_hashes(bundle)
    report = receipt["apk"]
    require(files[filename] == report["sha256"], "Staged APK changed.")
    manifest = dict(identity, files=files, toolchain=receipt["toolchain"], published_baseline=baseline,
                    unsigned_sha256=receipt.get("unsigned_sha256", report["sha256"]),
                    checks={"release_gates": "passed", "apk_inspection": "passed",
                            "signatures_and_payload": "passed" if identity["certificate_sha256"] else "not_run",
                            "connected_android_tests": "not_run", "manual_device_tests": "not_run"})
    if "hybrid_signing" in report:
        manifest["hybrid_signing"] = report["hybrid_signing"]
    release.write_json(bundle / "release.json", manifest)
    (bundle / (filename + ".sha256")).write_text(f"{files[filename]}  {filename}\n", encoding="ascii")
    return bundle


def publication_command(directory, filename, tag, prerelease):
    assets = [str(directory / f) for f in (filename, filename + ".sha256", "release.json")]
    command = ["gh", "release", "create", tag, *assets, "--repo", REPO, "--verify-tag",
               "--title", tag, "--notes-file", str(directory / "release-notes.md")]
    if prerelease:
        command.append("--prerelease")
    return shlex.join(command)


def prepare(args):
    commit = release.checkpoint()
    tree = run(["git", "rev-parse", "HEAD^{tree}"]).stdout.strip()
    name, code = release.source_version()
    version_key(name)
    args.sdk = release.sdk_path(args.sdk)
    if args.bump:
        require(args.cert_sha256 and not any((args.check, args.development, args.candidate, args.prerelease,
                args.stable, args.keystore, args.alias)), "Use --bump alone with --cert-sha256 and optional --sdk.")
        with tempfile.TemporaryDirectory() as tmp:
            history, _ = published(Path(tmp), args.sdk, release.normalize_certificate(args.cert_sha256),
                                   f"v{name}", commit, True)
        require(release.checkpoint() == commit, "Source changed during version checks.")
        bump(*next_version(name, code, history, args.bump))
        return
    notes = ROOT / f"docs/release-notes/{name}.md"
    changes = ROOT / f"fastlane/metadata/android/en-US/changelogs/{code}.txt"
    require(notes.read_text().startswith(f"# PPodcast {name}\n") and changes.read_text().strip() and
            all("TODO:" not in p.read_text() for p in (notes, changes, ROOT / "CHANGELOG.md")),
            "Provide release notes and a listing changelog for this version.")
    run([sys.executable, "-B", "tools/verify-metadata.py"])
    dist = ROOT / "dist"
    require(not dist.is_symlink(), "Refusing a symlinked dist directory.")
    tag = f"v{name}"
    trial = dist / f"candidate-{tag}"
    public = dist / f"obtainium-{tag}"
    stem = f"PlainPodDroid-{name}"
    filename = stem + ("-development-unsigned.apk" if args.development else ".apk")
    destination = trial if args.candidate else public
    policy = certificate = None
    if args.development:
        require(not (args.prerelease or args.stable or args.keystore or args.alias or args.cert_sha256),
                "Development builds do not accept signing or publication options.")
        destination = dist / f"development-{tag}-{commit[:12]}"
    else:
        require(args.cert_sha256, "Supply the original trusted --cert-sha256.")
        certificate = args.cert_sha256 = release.normalize_certificate(args.cert_sha256)
        policy = release.hybrid_policy(code, certificate)
        require(not (args.stable and "-rc." in name), "Release candidates must be prereleases.")
    prerelease = bool(args.prerelease or "-rc." in name or (policy and not args.stable))
    identity = dict(schema=1, package=PACKAGE, version_name=name, version_code=code,
                    certificate_sha256=certificate, tree=tree, prerelease=prerelease)
    publishable = not (args.development or args.candidate)
    manifest = dict(identity, publishable=publishable, commit=commit, tag=tag if publishable else None)
    if not args.check:
        dist.mkdir(exist_ok=True, mode=0o700)
    lock = dist / ".release-preparation.lock"
    if not args.check:
        try:
            lock.mkdir()
        except FileExistsError as error:
            raise ReleaseError(f"Release lock exists at {lock}. Check for another run.") from error
    try:
        with tempfile.TemporaryDirectory(dir=None if args.check else dist, prefix=".release-") as directory:
            tmp = Path(directory)
            reuse = existing = None
            baseline = []
            if args.development:
                saved_apk(destination, manifest, filename)
            else:
                history, assets = published(tmp, args.sdk, certificate, tag, commit, args.candidate)
                existing = validate_history(history, name, code, commit, args.candidate)
                baseline = [r for r in history if r != existing]
                saved = saved_apk(trial, dict(identity, publishable=False, tag=None), filename)
                prior = saved_apk(public, dict(identity, publishable=True, commit=commit, tag=tag), filename)
                for path in (saved, prior, assets.get(name)):
                    if path is not None:
                        sha = digest(path)
                        require(not reuse or reuse[1] == sha, "Candidate, public or published APKs differ.")
                        release.verify_release_signatures(path, args.sdk, code, certificate)
                        reuse = path, sha
                if not reuse:
                    require(args.keystore and args.alias and args.alias != "androiddebugkey" and
                            re.fullmatch(r"[a-zA-Z0-9][a-zA-Z0-9_.-]*", args.alias), "Supply --keystore and --alias for a new signed APK.")
                    key = Path(args.keystore).expanduser().resolve(strict=True)
                    require(key.is_file() and not key.is_relative_to(ROOT) and not key.stat().st_mode & 0o077,
                            "Use a private keystore outside the checkout.")
                    args.keystore = str(key)
                    if policy:
                        folder = Path(os.environ.get("PLAINPOD_HYBRID_DIR", ""))
                        require(folder.is_absolute() and folder.is_dir() and not folder.resolve().is_relative_to(ROOT)
                                and all((folder / f"{role}.p12").is_file() for role in ("classical", "pqc")),
                                "Set PLAINPOD_HYBRID_DIR to the external hybrid signing directory.")
                        release.verify_hybrid(folder, args.sdk, policy)
            require(release.checkpoint() == commit, "Source changed during preflight.")
            if args.check:
                print(f"Preflight passed for {tag} (code {code}): {destination}")
                return
            try:
                receipt, apk = build(args, tmp, reuse, name, code, commit)
            except ReleaseError:
                for log in sorted(tmp.glob("candidate/gate-*.log")):
                    if log.stat().st_size:
                        print(log.read_text()[-2000:], file=sys.stderr)
                raise
            if not args.development:
                final, _ = published(tmp, args.sdk, certificate, tag, commit, args.candidate)
                require(history == final, "Published history changed during preparation. Retry.")
            staging = stage(tmp, apk, receipt, manifest, baseline, filename, notes, changes)
            require(release.checkpoint() == commit, "Source changed while staging.")
            finish(staging, destination)
    finally:
        if not args.check:
            lock.rmdir()
    print(f"Prepared {destination}")
    if existing:
        print("Already published. Verified the same signed APK.")
    elif publishable:
        print("After device testing and review, publish manually with")
        print(publication_command(destination, filename, tag, prerelease))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--development", action="store_true", help="Offline unsigned local build without GitHub or keys.")
    mode.add_argument("--candidate", action="store_true", help="Signed test APK before pushing the commit or tag.")
    channel = parser.add_mutually_exclusive_group()
    channel.add_argument("--prerelease", action="store_true", help="Stage a GitHub prerelease (default for RC and hybrid).")
    channel.add_argument("--stable", action="store_true", help="Stage a stable numbered version for general availability.")
    parser.add_argument("--bump", choices=("major", "minor", "patch", "major-rc", "minor-rc", "patch-rc",
                                           "rc", "promote"), help="Edit version metadata and create draft notes only.")
    parser.add_argument("--check", action="store_true", help="Preflight only. No build, signing or staging.")
    parser.add_argument("--sdk")
    parser.add_argument("--offline", action="store_true", help="Run Gradle offline. Signed modes still check origin.")
    parser.add_argument("--cert-sha256", help="Trusted original signing certificate fingerprint.")
    parser.add_argument("--keystore")
    parser.add_argument("--alias")
    try:
        prepare(parser.parse_args())
    except (ReleaseError, OSError, ValueError, TypeError, KeyError, zipfile.BadZipFile) as error:
        parser.exit(1, f"Obtainium: {error}\n")


if __name__ == "__main__":
    main()
