#!/usr/bin/env python3
"""Fail-closed unsigned APK validation; independent of candidate version."""
import argparse
import hashlib
import pathlib
import re
import tempfile
import unittest
import xml.etree.ElementTree as ET
import zipfile

ANDROID = "{http://schemas.android.com/apk/res/android}"
PACKAGE = "nl.mijnairco"
MIN_SDK = "29"
TARGET_SDK = "36"
PERMISSIONS = {
    "android.permission.INTERNET",
    "android.permission.ACCESS_NETWORK_STATE",
    "android.permission.ACCESS_WIFI_STATE",
    "android.permission.CHANGE_WIFI_MULTICAST_STATE",
}
FORBIDDEN = (
    b"Lnl/iziairco/AppUpdates;", b"Lnl/iziairco/UpdateSource;",
    b"Lnl/iziairco/UpdateSchedule;", b"android.intent.action.INSTALL_PACKAGE",
)
NOTICES = "assets/THIRD-PARTY-NOTICES.txt"


def require(condition, message):
    if not condition:
        raise ValueError(message)


def metadata(root):
    manifest = ET.parse(root / "AndroidManifest.xml").getroot()
    release = ET.parse(root / "res/values/release.xml").getroot()
    sdk = manifest.find("uses-sdk")
    require(manifest.get("package") == PACKAGE, "Unexpected source package")
    require(sdk is not None and sdk.get(ANDROID + "minSdkVersion") == MIN_SDK
            and sdk.get(ANDROID + "targetSdkVersion") == TARGET_SDK, "Source SDK policy mismatch")
    version = manifest.get(ANDROID + "versionCode", "")
    name = release.findtext("string[@name='app_version']", "")
    require(version.isdecimal() and int(version) >= 41, "Invalid source versionCode")
    require(re.fullmatch(r"\d+\.\d+\.\d+(?: RC\d+)?", name), "Invalid source versionName")
    require(manifest.get(ANDROID + "versionName") == "@string/app_version", "Version resource mismatch")
    require({p.get(ANDROID + "name") for p in manifest.findall("uses-permission")} == PERMISSIONS,
            "Source permissions changed; review policy explicitly")
    return version, name


def validate_badging(text, version, name):
    lines = text.splitlines()
    package_lines = [line for line in lines if line.startswith("package:")]
    require(len(package_lines) == 1, "Missing or duplicate package metadata")
    fields = re.findall(r"(\w+)='([^']*)'", package_lines[0])
    require(len(dict(fields)) == len(fields), "Duplicate package fields")
    fields = dict(fields)
    for key, expected in (("name", PACKAGE), ("versionCode", version),
                          ("versionName", name), ("compileSdkVersion", TARGET_SDK)):
        require(fields.get(key) == expected, f"Badging {key}: expected {expected!r}, got {fields.get(key)!r}")
    # aapt/aapt2 releases have used both labels for the minimum SDK.
    def sdk_values(keys):
        return [m.group(2) for line in lines
                if (m := re.fullmatch(r"(\w+):'([^']*)'\s*", line)) and m.group(1) in keys]
    minimum = sdk_values({"sdkVersion", "minSdkVersion"})
    target = sdk_values({"targetSdkVersion"})
    require(bool(minimum) and set(minimum) == {MIN_SDK}, "Minimum SDK missing or incorrect")
    require(target == [TARGET_SDK], "Target SDK missing, duplicated or incorrect")
    perms = set(re.findall(r"^uses-permission(?:-sdk-\d+)?: name='([^']+)'", text, re.M))
    require(perms == PERMISSIONS, f"APK permissions mismatch: {sorted(perms ^ PERMISSIONS)}")
    require("android.permission.REQUEST_INSTALL_PACKAGES" not in text, "Installer permission remains")


def validate_zip(apk, notices):
    require(b"APK Sig Block 42" not in apk.read_bytes(), "Unexpected APK signing block")
    with zipfile.ZipFile(apk) as z:
        names = z.namelist()
        require(len(names) == len(set(names)), "Duplicate ZIP entries")
        require(z.testzip() is None, "APK ZIP integrity failure")
        require("AndroidManifest.xml" in names and "classes.dex" in names, "Missing manifest or DEX")
        require(z.read(NOTICES) == notices, "Packaged notices mismatch")
        for entry in names:
            if re.fullmatch(r"classes(?:\d+)?\.dex", entry):
                data = z.read(entry)
                for token in FORBIDDEN:
                    require(token not in data, f"Retired updater/installer reference in {entry}: {token!r}")
            require(not (entry.upper().startswith("META-INF/") and
                         entry.upper().endswith((".RSA", ".DSA", ".EC", ".SF"))),
                    "Unexpected JAR signature")


def sha256(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def compare(first, second):
    with zipfile.ZipFile(first) as a, zipfile.ZipFile(second) as b:
        require(set(a.namelist()) == set(b.namelist()), "Repeated build ZIP inventory differs")
        changed = [n for n in a.namelist() if a.read(n) != b.read(n)]
        require(not changed, f"Repeated build payload differs: {changed}")
    identical = sha256(first) == sha256(second)
    print(f"Repeat build first SHA256:  {sha256(first)}")
    print(f"Repeat build second SHA256: {sha256(second)}")
    print("Repeat build payload: PASS; exact APK bytes:", "IDENTICAL" if identical else "DIFFER (ZIP metadata)")
    # A payload match is not a claim of byte-for-byte reproducibility.


class NegativeChecks(unittest.TestCase):
    def setUp(self):
        self.text = ("package: name='nl.mijnairco' versionCode='42' versionName='0.5.2 RC11' compileSdkVersion='36'\n"
                     "minSdkVersion:'29'\ntargetSdkVersion:'36'\n" +
                     "\n".join(f"uses-permission: name='{p}'" for p in sorted(PERMISSIONS)))

    def test_badging_variants(self):
        for label in ("minSdkVersion", "sdkVersion"):
            validate_badging(self.text.replace("minSdkVersion", label), "42", "0.5.2 RC11")

    def test_badging_rejects(self):
        for text in (
            self.text.replace("versionCode='42'", "versionCode='41'"),
            self.text.replace("0.5.2 RC11", "0.5.2 RC10"),
            self.text.replace("nl.mijnairco", "nl.other"),
            self.text.replace("compileSdkVersion='36'", "compileSdkVersion='35'"),
            self.text.replace("minSdkVersion:'29'", "minSdkVersion:'28'"),
            self.text.replace("targetSdkVersion:'36'", "targetSdkVersion:'35'"),
            self.text + "\nsdkVersion:'28'",
            self.text + "\nuses-permission: name='android.permission.REQUEST_INSTALL_PACKAGES'",
            self.text + "\nuses-permission: name='android.permission.CAMERA'",
            self.text.replace("targetSdkVersion:'36'\n", ""),
        ):
            with self.subTest(text=text):
                with self.assertRaises(ValueError):
                    validate_badging(text, "42", "0.5.2 RC11")

    def test_zip_rejects(self):
        with tempfile.TemporaryDirectory() as tmp:
            p = pathlib.Path(tmp) / "fixture.apk"
            def fixture(dex=b"safe", notice=b"license", extra=None):
                with zipfile.ZipFile(p, "w") as z:
                    z.writestr("AndroidManifest.xml", b"fixture")
                    z.writestr("classes.dex", dex)
                    z.writestr(NOTICES, notice)
                    if extra:
                        z.writestr(extra[0], extra[1])
            fixture()
            validate_zip(p, b"license")
            for kwargs in ({"dex": FORBIDDEN[0]}, {"notice": b"wrong"},
                           {"extra": ("classes2.dex", FORBIDDEN[1])},
                           {"extra": ("META-INF/TEST.RSA", b"signature")},
                           {"extra": ("extra", b"APK Sig Block 42")}):
                fixture(**kwargs)
                with self.subTest(kwargs=kwargs):
                    with self.assertRaises(ValueError):
                        validate_zip(p, b"license")


    def test_compare_rejects_changed_payload_or_inventory(self):
        with tempfile.TemporaryDirectory() as tmp:
            first = pathlib.Path(tmp) / "first.apk"
            second = pathlib.Path(tmp) / "second.apk"
            def fixture(path, entries):
                with zipfile.ZipFile(path, "w") as archive:
                    for name, value in entries.items():
                        archive.writestr(name, value)
            fixture(first, {"classes.dex": b"same"})
            fixture(second, {"classes.dex": b"same"})
            compare(first, second)
            fixture(second, {"classes.dex": b"different"})
            with self.assertRaisesRegex(ValueError, "payload differs"):
                compare(first, second)
            fixture(second, {"classes.dex": b"same", "extra": b"extra"})
            with self.assertRaisesRegex(ValueError, "inventory differs"):
                compare(first, second)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    sub = parser.add_subparsers(dest="command", required=True)
    check = sub.add_parser("verify")
    check.add_argument("apk", type=pathlib.Path)
    check.add_argument("badging", type=pathlib.Path)
    check.add_argument("--root", type=pathlib.Path, default=pathlib.Path("."))
    repeat = sub.add_parser("compare")
    repeat.add_argument("first", type=pathlib.Path)
    repeat.add_argument("second", type=pathlib.Path)
    sub.add_parser("self-test")
    args = parser.parse_args()
    if args.command == "self-test":
        result = unittest.TextTestRunner(verbosity=2).run(
            unittest.defaultTestLoader.loadTestsFromTestCase(NegativeChecks))
        return 0 if result.wasSuccessful() else 1
    if args.command == "compare":
        compare(args.first, args.second)
    else:
        version, name = metadata(args.root)
        validate_badging(args.badging.read_text(), version, name)
        validate_zip(args.apk, (args.root / "THIRD-PARTY-NOTICES.txt").read_bytes())
        print(f"Verified unsigned APK package={PACKAGE}, code={version}, name={name}, SDK={MIN_SDK}/{TARGET_SDK}")
        print(f"SHA256: {sha256(args.apk)}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
