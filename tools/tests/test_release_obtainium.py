"""Offline release workflow tests. All SDK, signing and GitHub calls are doubles."""
import argparse
import contextlib
import io
import json
from pathlib import Path
import sys
import tempfile
import unittest
from unittest.mock import patch, Mock

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import prepare_obtainium_release as bundle
sys.path.pop(0)


class HistoryTest(unittest.TestCase):
    def test_numeric_rc_order_promotion_and_rebuild(self):
        old = dict(version_name="1.1.0-rc.2", version_code=6, commit="a", prerelease=True)
        for name in ("1.1.0-rc.10", "1.1.0", "1.2.0-rc.1"):
            self.assertIsNone(bundle.validate_history([old], name, 7, "b", True))
        self.assertIs(old, bundle.validate_history([old], old["version_name"], 6, "a", False))
        for args in (("1.1.0-rc.2", 6, "a", True), ("1.1.0-rc.2", 7, "a", False),
                     ("1.1.0-rc.2", 6, "b", False), ("1.1.0", 6, "b", False),
                     ("1.0.9", 7, "b", False), ("1.2.0-rc.0", 7, "b", False)):
            with self.subTest(args=args), self.assertRaises(bundle.ReleaseError):
                bundle.validate_history([old], *args)

    def test_bump_counts_previews_and_promotes_with_new_code(self):
        history = [dict(version_name="1.0.1-rc.3", version_code=8)]
        self.assertEqual(("1.1.0-rc.1", 9), bundle.next_version("1.0.0", 4, history, "minor-rc"))
        self.assertEqual(("1.0.1-rc.4", 9), bundle.next_version("1.0.1-rc.3", 8, history, "rc"))
        self.assertEqual(("1.0.1", 9), bundle.next_version("1.0.1-rc.3", 8, history, "promote"))
        with self.assertRaises(bundle.ReleaseError):
            bundle.next_version("1.0.0", 4, history, "promote")

    def test_published_asset_checks_and_tag_binding(self):
        commit = "f"*40
        tag = dict(object=dict(type="commit", sha=commit))
        asset = dict(name="PlainPodDroid-1.0.0.apk", digest="sha256:" + "d"*64)
        item = dict(draft=False, tag_name="v1.0.0", prerelease=False, assets=[asset])
        pages = [[dict(draft=True)], [item]]
        badging = f"package: name='{bundle.PACKAGE}' versionCode='4' versionName='1.0.0'"
        with patch.object(bundle, "api", side_effect=[tag, dict(status="ahead"), pages, tag]), \
             patch.object(bundle, "run", side_effect=[Mock(stdout=commit), Mock(stdout=badging)]), \
             patch.object(bundle, "download", return_value="verified.apk"), \
             patch.object(bundle.release, "verify_release_signatures") as verify:
            history, assets = bundle.published(None, Path("sdk"), "pin", "v1.1.0", commit, False)
            self.assertEqual(4, history[0]["version_code"])
            self.assertEqual({"1.0.0": "verified.apk"}, assets)
            verify.assert_called_once_with("verified.apk", Path("sdk"), 4, "pin")
        with patch.object(bundle, "api", return_value=tag), patch.object(bundle, "run", return_value=Mock(stdout="b")):
            with self.assertRaises(bundle.ReleaseError):
                bundle.published(None, None, "pin", "v1.1.0", "b", False)
        with patch.object(bundle, "api", return_value=pages):
            item["assets"].append(asset)
            with self.assertRaises(bundle.ReleaseError):
                bundle.published(None, None, "pin", "v1.1.0", commit, True)

    def test_published_checksum_mismatch(self):
        with tempfile.TemporaryDirectory() as tmp, patch.object(bundle.subprocess, "run", return_value=Mock(returncode=0)):
            with self.assertRaises(bundle.ReleaseError):
                bundle.download(Path(tmp), dict(id=1, digest="sha256:" + "d"*64))


class BundleTest(unittest.TestCase):
    def setUp(self):
        stack = contextlib.ExitStack()
        self.addCleanup(stack.close)
        tmp = Path(stack.enter_context(tempfile.TemporaryDirectory()))
        self.key = tmp / "dummy"
        self.key.touch(mode=0o600)
        self.root = tmp / "source"
        self.dist = self.root / "dist"
        self.name = "1.1.0-rc.1"
        self.commit = "a"*40
        self.filename = f"PlainPodDroid-{self.name}.apk"
        for path, text in [(f"docs/release-notes/{self.name}.md", f"# PPodcast {self.name}\n\nExample"),
                           ("fastlane/metadata/android/en-US/changelogs/4.txt", "Example")]:
            p = self.root / path
            p.parent.mkdir(parents=True)
            p.write_text(text)
        (self.root / "CHANGELOG.md").write_text("# Changelog\n\n## 1.0.0 — 2026-01-01\n")

        def mock(obj, name, **kwargs):
            return stack.enter_context(patch.object(obj, name, **kwargs))
        mock(bundle, "ROOT", new=self.root)
        mock(bundle, "run", return_value=Mock(stdout="b"*40))
        mock(bundle.release, "checkpoint", side_effect=lambda: self.commit)
        mock(bundle.release, "source_version", return_value=(self.name, 4))
        mock(bundle.release, "sdk_path", return_value=tmp)
        self.history = mock(bundle, "published", return_value=([], {}))
        self.verify = mock(bundle.release, "verify_release_signatures")
        self.prepare = mock(bundle.release, "prepare")
        mock(bundle.release, "checked_candidate", side_effect=self.unsigned)
        self.sign = mock(bundle.release, "sign_prepared", side_effect=lambda args: args.output.write_bytes(b"signed"))
        mock(bundle.release, "package_release", side_effect=self.package)

    def unsigned(self, path, *args):
        path.mkdir()
        apk = path / "app-unsigned.apk"
        apk.write_bytes(b"unsigned")
        return {"toolchain": {}, "apk": {"sha256": bundle.digest(apk)}}, apk

    def package(self, args):
        args.output.mkdir()
        apk = args.output / self.filename
        apk.write_bytes(args.apk.read_bytes())
        bundle.release.write_json(args.output / "PROVENANCE.json",
                                  dict(asset=self.filename, apk=dict(sha256=bundle.digest(apk)), toolchain={}))

    def invoke(self, **kwargs):
        options = dict(bump=None, check=False, development=False, candidate=False, offline=False, stable=False,
                       prerelease=False, cert_sha256="ab"*32, sdk=None, alias=None, keystore=None)
        with contextlib.redirect_stdout(io.StringIO()) as out:
            bundle.prepare(argparse.Namespace(**(options | kwargs)))
        return out.getvalue()

    def candidate(self):
        self.assertNotIn("gh release", self.invoke(candidate=True, keystore=self.key, alias="fixture"))
        return self.dist / f"candidate-v{self.name}"

    def test_development_offline_and_preflight(self):
        self.invoke(development=True, cert_sha256=None, check=True)
        self.assertFalse(self.dist.exists())
        self.prepare.assert_not_called()
        self.invoke(development=True, cert_sha256=None)
        self.history.assert_not_called()
        self.sign.assert_not_called()
        self.assertTrue(self.prepare.call_args.args[0].offline)
        directory = self.dist / f"development-v{self.name}-{self.commit[:12]}"
        self.assertTrue((directory / f"PlainPodDroid-{self.name}-development-unsigned.apk").is_file())
        self.assertFalse(json.loads((directory / "release.json").read_text())["publishable"])

    def test_candidate_promotion_uses_exact_bytes_after_commit_signing(self):
        candidate = self.candidate()
        self.commit = "c"*40
        for _ in range(2):
            command = self.invoke()
            self.assertIn("--prerelease", command)
            self.assertIn("--verify-tag", command)
        self.sign.assert_called_once()
        self.verify.assert_called()
        target = self.dist / f"obtainium-v{self.name}"
        self.assertEqual((candidate / self.filename).read_bytes(), (target / self.filename).read_bytes())
        manifest = json.loads((target / "release.json").read_text())
        self.assertEqual(self.commit, manifest["commit"])
        self.assertTrue(manifest["prerelease"] and manifest["publishable"])
        self.assertEqual(f"v{self.name}", manifest["tag"])
        self.assertNotIn("--prerelease", bundle.publication_command(target, "example.apk", "v1.1.0", False))
        with self.assertRaises(bundle.ReleaseError):
            self.invoke(stable=True)

    def test_tamper_conflict_and_lock_preservation(self):
        candidate = self.candidate()
        lock = self.dist / ".release-preparation.lock"
        lock.mkdir()
        with self.assertRaises(bundle.ReleaseError):
            self.invoke()
        lock.rmdir()
        apk = candidate / self.filename
        apk.write_bytes(b"changed")
        with self.assertRaises(bundle.ReleaseError):
            self.invoke()
        self.assertEqual(b"changed", apk.read_bytes())
        self.assertEqual([candidate], list(self.dist.iterdir()))
        self.sign.assert_called_once()

    def test_bump_writes_matching_metadata_once(self):
        recipe = self.root / f"distribution/fdroid/{bundle.PACKAGE}.yml"
        recipe.parent.mkdir(parents=True)
        recipe.write_text("CurrentVersion: 1.0.0\nCurrentVersionCode: 4\n")
        (self.root / "gradle.properties").write_text("plainPodDroidVersionName=1.0.0\nplainPodDroidVersionCode=4\n")
        with contextlib.redirect_stdout(io.StringIO()):
            bundle.bump("1.0.1-rc.1", 5)
        self.assertIn("CurrentVersion: 1.0.1-rc.1\nCurrentVersionCode: 5", recipe.read_text())
        self.assertIn("plainPodDroidVersionCode=5", (self.root / "gradle.properties").read_text())
        self.assertIn("## 1.0.1-rc.1", (self.root / "CHANGELOG.md").read_text())
        self.assertTrue((self.root / "fastlane/metadata/android/en-US/changelogs/5.txt").exists())
        with self.assertRaises(bundle.ReleaseError):
            bundle.bump("1.0.1-rc.1", 5)

    def test_hybrid_stable_number_defaults_to_preview_and_rebuild_never_publishes(self):
        self.name = "1.1.0"
        self.filename = "PlainPodDroid-1.1.0.apk"
        (self.root / "docs/release-notes/1.1.0.md").write_text("# PPodcast 1.1.0\n\nExample")
        (self.root / "fastlane/metadata/android/en-US/changelogs/5.txt").write_text("Example")
        signed = self.root / self.filename
        signed.write_bytes(b"published")
        record = dict(version_name=self.name, version_code=5, commit=self.commit, sha256=bundle.digest(signed))
        self.history.return_value = ([record], {self.name: signed})
        with patch.object(bundle.release, "source_version", return_value=(self.name, 5)), \
             patch.object(bundle.release, "hybrid_policy", return_value={"rollback": True}):
            output = self.invoke()
        self.assertNotIn("gh release", output)
        self.assertTrue(json.loads((self.dist / "obtainium-v1.1.0/release.json").read_text())["prerelease"])
        self.sign.assert_not_called()

    def test_history_change_aborts_staging(self):
        self.history.side_effect = [([], {}), ([{"version_code": 5}], {})]
        with self.assertRaisesRegex(bundle.ReleaseError, "history changed"):
            self.candidate()
        self.assertEqual([], list(self.dist.iterdir()))


if __name__ == "__main__":
    unittest.main()
