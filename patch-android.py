#!/usr/bin/env python3
"""
Runs after `npx cap add android`. Applies the native pieces the web layer
can't do on its own, then leaves the rest of the generated project untouched.

  1. MainActivity: screen stays awake (a sleeping screen eats touches) and the
     proximity sensor plugin is registered; native/ProximityPlugin.java is
     copied in next to it
  2. VIBRATE and WAKE_LOCK permissions (count buzz; call-style proximity)
  3. portrait lock
  4. versionName from package.json, versionCode from the CI run number
  5. every build signed with the same key, from repo secrets
"""
import pathlib, re, sys

root = pathlib.Path("android/app/src/main")

# ---- 1. MainActivity: keep the screen on, register the sensor plugin -------
act = next(root.glob("java/**/MainActivity.java"), None)
if act is None:
    sys.exit("MainActivity.java not found — did `npx cap add android` run?")

pkg = re.search(r"^package\s+([\w.]+);", act.read_text(), re.M).group(1)
act.write_text(f"""package {pkg};

import android.os.Bundle;
import android.view.WindowManager;
import com.getcapacitor.BridgeActivity;

public class MainActivity extends BridgeActivity {{
    @Override
    public void onCreate(Bundle savedInstanceState) {{
        // must come before super.onCreate: that is where the bridge gets built
        registerPlugin(ProximityPlugin.class);
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }}
}}
""")
print(f"patched MainActivity ({pkg})")

src = pathlib.Path("native/ProximityPlugin.java").read_text()
src = re.sub(r"^package\s+[\w.]+;", f"package {pkg};", src, count=1, flags=re.M)
(act.parent / "ProximityPlugin.java").write_text(src)
print("added ProximityPlugin")

# ---- 2 & 3. Manifest: vibrate permission + portrait lock -------------------
mf = root / "AndroidManifest.xml"
xml = mf.read_text()

# VIBRATE: navigator.vibrate() confirms each count.
# WAKE_LOCK: the proximity plugin holds the call-style screen-off lock, which is
# what makes some phones (Galaxy Note 20 Ultra) actually power the sensor.
for perm in ("VIBRATE", "WAKE_LOCK"):
    if f"android.permission.{perm}" not in xml:
        xml = xml.replace(
            "    <application",
            f'    <uses-permission android:name="android.permission.{perm}" />\n    <application',
            1,
        )
        print(f"added {perm} permission")

if "android:screenOrientation" not in xml:
    xml, n = re.subn(
        r'(<activity\b[^>]*?android:name="\.MainActivity")',
        r'\1\n            android:screenOrientation="portrait"',
        xml,
        count=1,
    )
    if n == 0:
        sys.exit("could not find the MainActivity <activity> tag to lock orientation")
    print("locked orientation to portrait")

mf.write_text(xml)
print("manifest patched")

# ---- 4. Version name from package.json, build number from CI ---------------
import json, os

version = json.loads(pathlib.Path("package.json").read_text())["version"]
build = os.environ.get("GITHUB_RUN_NUMBER", "1")
bg = pathlib.Path("android/app/build.gradle")
gradle = bg.read_text()
gradle = re.sub(r'versionName\s+"[^"]*"', f'versionName "{version}"', gradle, count=1)
gradle = re.sub(r'versionCode\s+\d+', f'versionCode {build}', gradle, count=1)
print(f"version set to {version} (build {build})")

# ---- 5. Sign every build with the same key ---------------------------------
# Without this each CI runner invents a fresh debug key, and Android refuses to
# install an update whose signature differs from the installed app.
# The key is not in the repo: CI writes it from the SIGNING_KEYSTORE_BASE64
# secret, and the password comes from SIGNING_PASSWORD at build time.
if not pathlib.Path("signing/salah.keystore").exists():
    print("signing/salah.keystore not found - building with a throwaway debug key")
elif "signing/salah.keystore" not in gradle:
    gradle, n = re.subn(
        r"^(\s*)buildTypes\s*\{",
        "\\1signingConfigs {\n"
        "\\1    debug {\n"
        "\\1        storeFile file('../../signing/salah.keystore')\n"
        "\\1        storeType 'pkcs12'\n"
        "\\1        storePassword System.getenv('SIGNING_PASSWORD')\n"
        "\\1        keyAlias 'salah'\n"
        "\\1        keyPassword System.getenv('SIGNING_PASSWORD')\n"
        "\\1    }\n"
        "\\1}\n"
        "\\1buildTypes {",
        gradle,
        count=1,
        flags=re.M,
    )
    if n == 0:
        sys.exit("could not find buildTypes in build.gradle to add the signing key")
    print("signing with signing/salah.keystore")

bg.write_text(gradle)
