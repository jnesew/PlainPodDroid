"""Hybrid release policy tests. Real SDK signing requires an explicit disposable-fixture opt-in."""
import hashlib
import importlib.util
import json
import os
from pathlib import Path
import pty
import secrets
import select
import shutil
import subprocess
import tempfile
import time
import unittest

TOOLS = Path(__file__).resolve().parents[1]
spec = importlib.util.spec_from_file_location("release_tools", TOOLS / "release_tools.py")
release = importlib.util.module_from_spec(spec)
spec.loader.exec_module(release)


class HybridPolicyTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)
        self.tools = self.root / "tools"
        self.tools.mkdir()
        self.policy = self.tools / "release-hybrid.json"
        self.pins = dict(base="ab"*32, classical="cd"*32, pqc="ef"*32, remove_rollback_from_code=None)

    def test_activation_and_recovery(self):
        self.assertIsNone(release.hybrid_policy(4, self.pins["base"], self.root))
        with self.assertRaises(release.ReleaseError):
            release.hybrid_policy(5, self.pins["base"], self.root)
        for cutoff in (None, 7):
            self.policy.write_text(json.dumps(dict(self.pins, remove_rollback_from_code=cutoff)))
            for code in (5, 6, 7, 8):
                policy = release.hybrid_policy(code, self.pins["base"], self.root)
                self.assertEqual(policy["rollback"], cutoff is None or code < cutoff)
                self.assertEqual(policy["min_sdk"], 37)

    def test_rejects_bad_pins_and_policy(self):
        for change in (dict(base="aa"*32), dict(pqc=None), dict(classical="bad"),
                       dict(classical=self.pins["pqc"]), dict(unknown=1),
                       dict(remove_rollback_from_code=5), dict(remove_rollback_from_code=True)):
            self.policy.write_text(json.dumps(self.pins | change))
            with self.assertRaises(release.ReleaseError):
                release.hybrid_policy(5, self.pins["base"], self.root)
        self.policy.write_text('{"base":null,' + json.dumps(self.pins)[1:])
        with self.assertRaises(release.ReleaseError):
            release.hybrid_policy(5, self.pins["base"], self.root)

    @unittest.skipUnless(os.environ.get("PLAINPOD_TEST_HYBRID") == "1", "Disposable signing opt-in required")
    def test_sdk_transition(self):
        sdk = Path(os.environ["ANDROID_HOME"])
        home = Path(os.environ["PLAINPOD_HYBRID_JAVA_HOME"])
        sdk36 = sdk / "build-tools/36.0.0"
        signer = sdk / "build-tools/37.0.0/apksigner"
        for name in ("release_tools.py", "sign-release-apk.sh", "HybridSigningProbe.java"):
            shutil.copyfile(TOOLS / name, self.tools / name)
        with tempfile.TemporaryDirectory() as private:
            keys = Path(private)
            password = secrets.token_urlsafe(24)
            env = dict(os.environ, JAVA_HOME=str(home), PATH=str(home / "bin")+":"+os.environ["PATH"],
                       FIXTURE_SECRET=password, PLAINPOD_HYBRID_DIR=private)

            def run(*cmd):
                return subprocess.run(cmd, check=True, env=env, cwd=keys, stdout=subprocess.PIPE).stdout

            def store(role):
                return ["--ks", role+".p12", "--ks-key-alias", "ppodcast-"+role,
                        "--ks-pass", "env:FIXTURE_SECRET"]

            for role in ("base", "classical", "pqc"):
                algorithm = (["-keyalg", "ML-DSA-65", "-sigalg", "ML-DSA-65"] if role == "pqc"
                             else ["-keyalg", "RSA", "-keysize", "4096"])
                args = ["-alias", "ppodcast-"+role, "-storetype", "PKCS12",
                        "-keystore", role+".p12", "-storepass:env", "FIXTURE_SECRET"]
                run("keytool", "-genkeypair", *args, *algorithm, "-validity", "1",
                    "-dname", "CN=Disposable "+role)
                self.pins[role] = hashlib.sha256(run("keytool", "-exportcert", *args)).hexdigest()
                if role != "base":
                    run(signer, "rotate", "--out", role+".lineage", "--old-signer", *store("base"),
                        "--set-rollback", "true", "--new-signer", *store(role))
            for path in keys.iterdir():
                path.chmod(0o600)
            self.policy.write_text(json.dumps(self.pins))
            policy = release.hybrid_policy(5, self.pins["base"], self.root)
            release.verify_hybrid(keys, sdk, policy, self.root)
            manifest = keys / "AndroidManifest.xml"
            manifest.write_text('''<manifest xmlns:android="http://schemas.android.com/apk/res/android"
                package="io.github.jnesew.plainpoddroid" android:versionCode="5" android:versionName="fixture">
                <uses-sdk android:minSdkVersion="29" android:targetSdkVersion="37"/>
                <application android:hasCode="false" android:label="Disposable signing test"/>
                </manifest>''')
            run(sdk36/"aapt2", "link", "-I", sdk/"platforms/android-37.0/android.jar",
                "--manifest", manifest, "-o", "unsigned.apk")
            apk = keys / "signed.apk"
            self.interactive(["bash", self.tools/"sign-release-apk.sh", "--sdk", sdk,
                              "--input", keys/"unsigned.apk", "--keystore", keys/"base.p12",
                              "--alias", "ppodcast-base", "--cert-sha256", policy["base"],
                              "--output", apk], dict(os.environ, PLAINPOD_HYBRID_DIR=private), password)
            self.assertEqual(policy, release.verify_release_signatures(apk, sdk, 5, policy["base"], self.root))
            run(signer, "sign", "--out", "legacy.apk", *store("base"), "unsigned.apk")
            self.assertIsNone(release.verify_release_signatures(keys/"legacy.apk", sdk, 4, policy["base"], self.root))
            with self.assertRaises(release.ReleaseError):
                release.verify_release_signatures(keys/"legacy.apk", sdk, 5, policy["base"], self.root)
            for source, expected in ((apk, dict(policy, rollback=False)),
                                     (apk, dict(policy, classical=policy["pqc"], pqc=policy["classical"]))):
                with self.assertRaises(release.ReleaseError):
                    release.verify_hybrid(source, sdk, expected, self.root)
            run(signer, "rotate", "--out", "wrong.lineage", "--old-signer", *store("classical"),
                "--set-rollback", "true", "--new-signer", *store("pqc"))
            (keys/"wrong.lineage").replace(keys/"pqc.lineage")
            with self.assertRaises(release.ReleaseError):
                release.verify_hybrid(keys, sdk, policy, self.root)
            data = bytearray(apk.read_bytes())
            data[50] ^= 1
            apk.write_bytes(data)
            with self.assertRaises(release.ReleaseError):
                release.verify_release_signatures(apk, sdk, 5, policy["base"], self.root)

    def interactive(self, cmd, env, password):
        # A temporary pseudo-terminal exercises the actual password prompts. Only fixture keys exist here.
        master, slave = pty.openpty()
        try:
            with subprocess.Popen(cmd, stdin=slave, stdout=slave, stderr=slave, env=env) as proc:
                output = b""
                sent = 0
                end = time.monotonic() + 60
                while time.monotonic() < end:
                    if select.select([master], [], [], 0.1)[0]:
                        output += os.read(master, 8192)
                        if sent < 3 and output.lower().count(b"keystore password") > sent:
                            os.write(master, password.encode() + b"\n")
                            sent += 1
                    elif proc.poll() is not None:
                        break
                if proc.poll() is None:
                    proc.kill()
                self.assertEqual(proc.wait(), 0, output.decode(errors="replace").replace(password, "[fixture]"))
        finally:
            os.close(master)
            os.close(slave)


if __name__ == "__main__":
    unittest.main()
