#!/usr/bin/env python3
"""Build Netting APK without Gradle (no daemon / no TCP).

Pipeline: aapt2 compile+link -> javac R -> kotlinc (+Compose compiler)
-> unit tests -> d8 -> zipalign -> apksigner (debug key).
Dependencies come from resolve_deps.py (deps.json).
"""
import json
import os
import pathlib
import re
import shutil
import subprocess
import sys
import zipfile

ROOT = pathlib.Path(__file__).resolve().parent          # manual/
PROJECT = ROOT.parent                                    # netting/
TOOLCHAIN = PROJECT / ".toolchain"
SDK = TOOLCHAIN / "android-sdk"
BUILD_TOOLS = SDK / "build-tools" / "35.0.0"
ANDROID_JAR = SDK / "platforms" / "android-35" / "android.jar"
JAVA_HOME = TOOLCHAIN / "jdk"
BUILD = ROOT / "build"
EXTRACTED = ROOT / "extracted"

ENV = dict(os.environ)
ENV["JAVA_HOME"] = str(JAVA_HOME)
ENV["PATH"] = f"{JAVA_HOME}/bin:" + ENV.get("PATH", "")

# Classes already provided by a newer artifact.
DEX_EXCLUDE = {("androidx.collection", "collection-ktx")}


def run(cmd, **kw):
    print("+", " ".join(str(c) for c in cmd)[:300], flush=True)
    r = subprocess.run([str(c) for c in cmd], env=ENV, text=True,
                       capture_output=True, **kw)
    if r.stdout:
        print(r.stdout[-4000:])
    if r.returncode != 0:
        print(r.stderr[-8000:], file=sys.stderr)
        raise SystemExit(f"FAILED ({r.returncode}): {cmd[0]}")
    return r


def compiler_cmd(with_compose=True):
    """Kotlin compiler via the embeddable jar (the kotlinc CLI cannot load
    the Compose plugin registrar in this environment)."""
    def dep(pattern):
        matches = sorted((ROOT / "deps").glob(pattern))
        assert matches, pattern
        return str(matches[0])
    cp = ":".join([
        str(ROOT / "kotlin-compiler-embeddable.jar"),
        str(ROOT / "kotlin-compose-compiler-plugin-embeddable.jar"),
        dep("*kotlin-stdlib-2.0.21.jar"),
        dep("*annotations-23.0.0.jar"),
        dep("*kotlinx-coroutines-core-jvm-*.jar"),
        str(ROOT / "kotlinc/lib/trove4j.jar"),
    ])
    cmd = [JAVA_HOME / "bin/java", "-Xmx1536m", "-cp", cp,
           "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler",
           "-no-stdlib", "-no-reflect"]
    if with_compose:
        cmd.append("-Xplugin=" + str(ROOT / "kotlin-compose-compiler-plugin-embeddable.jar"))
    return cmd


def main():
    deps = json.load(open(ROOT / "deps.json"))
    if BUILD.exists():
        shutil.rmtree(BUILD)
    if EXTRACTED.exists():
        shutil.rmtree(EXTRACTED)
    (BUILD / "flat").mkdir(parents=True)
    (BUILD / "gen").mkdir(parents=True)
    EXTRACTED.mkdir(parents=True)

    # ---- Extract AARs -----------------------------------------------------
    lib_jars = []       # for compile classpath
    dex_jars = []       # for d8
    res_dirs = []       # (name, path)
    extra_packages = []
    native_libs = []    # (arcname, path)
    assets = []
    for d in deps:
        name = f"{d['group']}__{d['artifact']}"
        f = pathlib.Path(d["file"])
        if d["type"] == "jar":
            lib_jars.append(f)
            if (d["group"], d["artifact"]) not in DEX_EXCLUDE:
                dex_jars.append(f)
            continue
        dest = EXTRACTED / name
        dest.mkdir(parents=True)
        with zipfile.ZipFile(f) as z:
            z.extractall(dest)
        manifest = dest / "AndroidManifest.xml"
        if manifest.exists():
            m = re.search(r'package="([^"]+)"', manifest.read_text(errors="ignore"))
            if m and m.group(1) != "dev.netting.muse":
                extra_packages.append(m.group(1))
        classes = dest / "classes.jar"
        if classes.exists() and classes.stat().st_size > 0:
            lib_jars.append(classes)
            if (d["group"], d["artifact"]) not in DEX_EXCLUDE:
                dex_jars.append(classes)
        for extra in sorted((dest / "libs").glob("*.jar")) if (dest / "libs").exists() else []:
            lib_jars.append(extra)
            dex_jars.append(extra)
        res = dest / "res"
        if res.exists() and any(res.rglob("*")):
            res_dirs.append((name, res))
        jni = dest / "jni"
        if jni.exists():
            for so in jni.rglob("*.so"):
                native_libs.append((f"lib/{so.parent.name}/{so.name}", so))
        asset_dir = dest / "assets"
        if asset_dir.exists():
            for a in asset_dir.rglob("*"):
                if a.is_file():
                    assets.append((f"assets/{a.relative_to(asset_dir)}", a))

    extra_packages = sorted(set(extra_packages))
    print(f"{len(lib_jars)} compile jars, {len(res_dirs)} res dirs, "
          f"{len(extra_packages)} extra packages, {len(native_libs)} native libs")

    # ---- aapt2 compile ----------------------------------------------------
    aapt2 = BUILD_TOOLS / "aapt2"
    flat_files = []
    app_res = PROJECT / "app/src/main/res"
    for name, res in [("app", app_res)] + res_dirs:
        out = BUILD / "flat" / f"{name}.zip"
        run([aapt2, "compile", "--dir", res, "-o", out])
        flat_files.append(out)

    # ---- aapt2 link -------------------------------------------------------
    resources_apk = BUILD / "resources.apk"
    # aapt2 requires a package attribute (Gradle normally injects it).
    manifest_src = (PROJECT / "app/src/main/AndroidManifest.xml").read_text()
    manifest_out = BUILD / "AndroidManifest.xml"
    manifest_out.write_text(manifest_src.replace(
        "<manifest ", '<manifest package="dev.netting.muse" ', 1))
    run([
        aapt2, "link",
        "-o", resources_apk,
        "-I", ANDROID_JAR,
        "--manifest", manifest_out,
        "--version-code", "9",
        "--version-name", "0.2.3-01",
        "--min-sdk-version", "26",
        "--target-sdk-version", "35",
        "--auto-add-overlay",
        "--extra-packages", ":".join(extra_packages),
        "--java", BUILD / "gen",
        *flat_files,
    ])

    # ---- Compile R.java ---------------------------------------------------
    r_sources = [str(p) for p in (BUILD / "gen").rglob("R.java")]
    print(f"{len(r_sources)} R.java files")
    r_classes = BUILD / "r-classes"
    r_classes.mkdir()
    run([JAVA_HOME / "bin/javac", "-cp", ANDROID_JAR, "-d", r_classes, *r_sources])

    # ---- Compile Kotlin + Compose ----------------------------------------
    classpath = ":".join([str(ANDROID_JAR), str(r_classes)] + [str(j) for j in lib_jars])
    sources = [str(p) for p in (PROJECT / "app/src/main/java").rglob("*.kt")]
    app_classes = BUILD / "app-classes"
    app_classes.mkdir()
    run(compiler_cmd(with_compose=True) + [
        "-classpath", classpath,
        "-d", app_classes,
        "-jvm-target", "17",
        *sources,
    ])

    # ---- Unit tests -------------------------------------------------------
    for artifact, url in [
        ("junit-4.13.2.jar", "https://repo.maven.apache.org/maven2/junit/junit/4.13.2/junit-4.13.2.jar"),
        ("hamcrest-core-1.3.jar", "https://repo.maven.apache.org/maven2/org/hamcrest/hamcrest-core/1.3/hamcrest-core-1.3.jar"),
    ]:
        dest = ROOT / artifact
        if not dest.exists():
            run(["curl", "-sSL", "--fail", "-o", dest, url])
    test_classes = BUILD / "test-classes"
    test_classes.mkdir()
    test_sources = [str(p) for p in (PROJECT / "app/src/test/java").rglob("*.kt")]
    run(compiler_cmd(with_compose=False) + [
        "-classpath", f"{app_classes}:{ROOT}/junit-4.13.2.jar:" + classpath,
        "-d", test_classes, "-jvm-target", "17", *test_sources,
    ])
    run([
        JAVA_HOME / "bin/java",
        "-cp", f"{test_classes}:{app_classes}:{ROOT}/junit-4.13.2.jar:{ROOT}/hamcrest-core-1.3.jar:"
               + ":".join(str(j) for j in lib_jars),
        "org.junit.runner.JUnitCore", "dev.netting.muse.FormatTest",
    ])

    # ---- Dex --------------------------------------------------------------
    app_jar = BUILD / "app.jar"
    run([JAVA_HOME / "bin/jar", "cf", app_jar, "-C", app_classes, ".",
         "-C", r_classes, "."])
    dex_dir = BUILD / "dex"
    dex_dir.mkdir()
    run([
        BUILD_TOOLS / "d8",
        "--min-api", "26",
        "--lib", ANDROID_JAR,
        "--output", dex_dir,
        app_jar, *dex_jars,
    ])
    dex_files = sorted(dex_dir.glob("classes*.dex"))
    print("dex files:", [(d.name, d.stat().st_size // 1024) for d in dex_files])

    # ---- Package, align, sign --------------------------------------------
    unsigned = BUILD / "netting-unsigned.apk"
    shutil.copy(resources_apk, unsigned)
    with zipfile.ZipFile(unsigned, "a", zipfile.ZIP_DEFLATED) as z:
        for dex in dex_files:
            z.write(dex, dex.name)
        for arcname, path in native_libs:
            z.write(path, arcname)
        for arcname, path in assets:
            z.write(path, arcname)

    aligned = BUILD / "netting-aligned.apk"
    run([BUILD_TOOLS / "zipalign", "-p", "-f", "4", unsigned, aligned])

    keystore = ROOT / "debug.keystore"
    if not keystore.exists():
        run([
            JAVA_HOME / "bin/keytool", "-genkeypair",
            "-keystore", keystore, "-storepass", "android", "-keypass", "android",
            "-alias", "androiddebugkey", "-keyalg", "RSA", "-keysize", "2048",
            "-validity", "10000", "-dname", "CN=Android Debug,O=Android,C=US",
        ])

    out_dir = PROJECT.parent / "your_files"
    out_dir.mkdir(exist_ok=True)
    final_apk = out_dir / "Netting-0.2.3-01.apk"
    run([
        BUILD_TOOLS / "apksigner", "sign",
        "--ks", keystore, "--ks-pass", "pass:android", "--key-pass", "pass:android",
        "--out", final_apk, aligned,
    ])
    run([BUILD_TOOLS / "apksigner", "verify", "--print-certs", final_apk])
    run([BUILD_TOOLS / "aapt", "dump", "badging", final_apk])
    print(f"APK: {final_apk} ({final_apk.stat().st_size / 1e6:.1f} MB)")


if __name__ == "__main__":
    main()
