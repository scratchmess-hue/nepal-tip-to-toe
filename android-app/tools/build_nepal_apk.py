#!/usr/bin/env python3
"""Build, JUnit 5 Test, Compile (Kotlin 2.3.10 + Compose + MapLibre 13.8.1), DEX (Google D8),
Package (aapt2 + arm64-v8a libmaplibre.so), Align & Sign (v2+v3) Nepal Tip-to-Toe APK on ARM64."""

from __future__ import annotations

import math
import os
import shutil
import struct
import subprocess
import zipfile
import zlib
from pathlib import Path
from xml.sax.saxutils import escape

ANDROID_ROOT = Path(__file__).resolve().parent.parent
REPO_ROOT = ANDROID_ROOT.parent
WORKSPACE = REPO_ROOT.parent
TOOLCHAIN = WORKSPACE / ".android_toolchain"
TC_KOTLIN = TOOLCHAIN / "kotlin"
TC_DEPS = TOOLCHAIN / "omni_deps"
EXTRA_DEPS = WORKSPACE / "bidesh-nepal/.extra_deps"
ML_DEPS = ANDROID_ROOT / ".deps"
AAPT2_BIN = "/data/data/com.vscodroid/pc/usr/bin/aapt2"
BUILD_DIR = REPO_ROOT / ".local_build"
DIST_DIR = REPO_ROOT / "dist"

APP_PKG = "np.org.nepaltiptotoe"
VERSION_CODE = "5"
VERSION_NAME = "1.0.4"
ML_AAR_DIR = ML_DEPS / "android-sdk-13.8.1"
ML_GESTURES_DIR = ML_DEPS / "maplibre-android-gestures-0.0.4"


def _png_chunk(ctype: bytes, payload: bytes) -> bytes:
    crc = zlib.crc32(ctype + payload) & 0xFFFFFFFF
    return struct.pack(">I", len(payload)) + ctype + payload + struct.pack(">I", crc)


def generate_nepal_icon(out_path: Path, size: int = 192) -> None:
    """Render Nepal Tip-to-Toe Himalayan Summit & Contour Launcher Icon."""
    rows = bytearray()
    cx = cy = (size - 1) / 2.0
    r_corner = size * 0.22
    pad = size * 0.04
    inner_half = size / 2.0 - pad

    for y in range(size):
        rows.append(0)
        dy = y - cy
        ny = dy / (size * 0.5)
        for x in range(size):
            dx = x - cx
            nx = dx / (size * 0.5)
            qx = abs(dx) - (inner_half - r_corner)
            qy = abs(dy) - (inner_half - r_corner)
            dist = math.hypot(max(qx, 0.0), max(qy, 0.0)) + min(max(qx, qy), 0.0) - r_corner
            if dist > 1.2:
                rows.extend((0, 0, 0, 0))
                continue
            alpha = 255 if dist <= 0 else int(max(0.0, min(1.0, 1.2 - dist)) * 255)

            # Deep Himalayan Slate background (#0B1320) with Khumbu Cyan contour rings
            r, g, b = 11, 19, 32
            rad = math.hypot(nx, ny)
            if abs(rad - 0.72) < 0.025 or abs(rad - 0.54) < 0.018:
                r, g, b = 56, 189, 248

            # Twin snow-capped Himalayan peaks (Everest + Annapurna silhouette)
            peak1_y = -0.42 + abs(nx + 0.08) * 1.15
            peak2_y = -0.22 + abs(nx - 0.28) * 1.10
            ridge_y = min(peak1_y, peak2_y)
            if ny >= ridge_y and ny <= 0.55:
                if ny < ridge_y + 0.22:
                    r, g, b = 248, 250, 252  # Snow cap
                elif ny < 0.28:
                    r, g, b = 16, 185, 129   # Mid-Hills emerald
                else:
                    r, g, b = 245, 158, 11   # Terai golden lowlands
            # Crimson summit beacon dot (GLOF / Elevation pin)
            if math.hypot(nx + 0.08, ny + 0.48) < 0.085:
                r, g, b = 239, 68, 68

            rows.extend((r, g, b, alpha))

    ihdr = struct.pack(">IIBBBBB", size, size, 8, 6, 0, 0, 0)
    idat = zlib.compress(bytes(rows), 9)
    png = b"\x89PNG\r\n\x1a\n" + _png_chunk(b"IHDR", ihdr) + _png_chunk(b"IDAT", idat) + _png_chunk(b"IEND", b"")
    out_path.parent.mkdir(parents=True, exist_ok=True)
    out_path.write_bytes(png)


def _parse_cp_r_fields(data: bytes) -> list[tuple[str, str]]:
    if len(data) < 10 or data[:4] != b"\xca\xfe\xba\xbe":
        return []
    cp_count = struct.unpack(">H", data[8:10])[0]
    pos = 10
    cp: list[tuple | None] = [None] * cp_count
    i = 1
    while i < cp_count:
        tag = data[pos]
        pos += 1
        if tag == 1:
            ln = struct.unpack(">H", data[pos:pos + 2])[0]
            pos += 2
            cp[i] = ("Utf8", data[pos:pos + ln].decode("utf-8", "replace"))
            pos += ln
        elif tag in (3, 4):
            pos += 4
        elif tag in (5, 6):
            pos += 8
            i += 1
        elif tag in (7, 8, 16, 19, 20):
            idx = struct.unpack(">H", data[pos:pos + 2])[0]
            pos += 2
            cp[i] = (tag, idx)
        elif tag in (9, 10, 11, 12, 17, 18):
            a, b = struct.unpack(">HH", data[pos:pos + 4])
            pos += 4
            cp[i] = (tag, a, b)
        elif tag == 15:
            pos += 3
        else:
            break
        i += 1
    out: list[tuple[str, str]] = []
    for item in cp:
        if item and item[0] == 9:
            cls_e = cp[item[1]]
            nat_e = cp[item[2]]
            if cls_e and nat_e and cls_e[0] == 7 and nat_e[0] == 12:
                cls_utf = cp[cls_e[1]]
                fld_utf = cp[nat_e[1]]
                if cls_utf and fld_utf:
                    cls_name = cls_utf[1]
                    if "/R$" in cls_name:
                        out.append((cls_name, fld_utf[1]))
    return out


def collect_r_refs(jars: list[Path]) -> dict[str, dict[str, set[str]]]:
    by_pkg: dict[str, dict[str, set[str]]] = {}
    for j in jars:
        if not j.exists():
            continue
        with zipfile.ZipFile(j) as z:
            for n in z.namelist():
                if not n.endswith(".class"):
                    continue
                for cls, fld in _parse_cp_r_fields(z.read(n)):
                    pkg_path, r_inner = cls.split("/R$", 1)
                    pkg = pkg_path.replace("/", ".")
                    by_pkg.setdefault(pkg, {}).setdefault(r_inner, set()).add(fld)
    return by_pkg


def collect_actual_xml_res_names(res_dir: Path) -> dict[str, set[str]]:
    """Scan actual XML files in a res/ directory to find truly defined resource names by type."""
    import xml.etree.ElementTree as ET
    found: dict[str, set[str]] = {}
    if not res_dir.exists():
        return found
    for xml_file in res_dir.rglob("*.xml"):
        parent_name = xml_file.parent.name
        if not parent_name.startswith("values"):
            continue
        try:
            root = ET.parse(xml_file).getroot()
        except Exception:
            continue
        for child in root:
            tag = child.tag
            name = child.attrib.get("name")
            if not name:
                continue
            if tag == "item":
                rtype = child.attrib.get("type", "")
                if rtype:
                    found.setdefault(rtype, set()).add(name)
            else:
                found.setdefault(tag, set()).add(name)
    return found


def emit_androidx_xml_resources(
    by_pkg: dict[str, dict[str, set[str]]],
    res_values_dir: Path,
    existing_by_type: dict[str, set[str]],
) -> None:
    """Emit XML resources for AndroidX R refs without colliding with actually-defined app/MapLibre XML resources."""
    strings: set[str] = set()
    ids: set[str] = set()
    bools: set[str] = set()
    integers: set[str] = set()
    dimens: set[str] = set()
    colors: set[str] = set()
    styles: set[str] = set()

    for pkg, kinds in by_pkg.items():
        if pkg.startswith("org.maplibre"):
            continue  # MapLibre's own AAR res/ is compiled directly with aapt2!
        strings.update(kinds.get("string", ()))
        ids.update(kinds.get("id", ()))
        bools.update(kinds.get("bool", ()))
        integers.update(kinds.get("integer", ()))
        dimens.update(kinds.get("dimen", ()))
        colors.update(kinds.get("color", ()))
        styles.update(kinds.get("style", ()))

    lines = ['<?xml version="1.0" encoding="utf-8"?>', "<resources>"]
    for s in sorted(strings - existing_by_type.get("string", set())):
        label = s.replace("m3c_", "").replace("_", " ")
        lines.append(f'    <string name="{escape(s)}" formatted="false">{escape(label)}</string>')
    for i in sorted(ids - existing_by_type.get("id", set())):
        lines.append(f'    <item type="id" name="{escape(i)}" />')
    for b in sorted(bools - existing_by_type.get("bool", set())):
        lines.append(f'    <bool name="{escape(b)}">false</bool>')
    for it in sorted(integers - existing_by_type.get("integer", set())):
        lines.append(f'    <integer name="{escape(it)}">0</integer>')
    for d in sorted(dimens - existing_by_type.get("dimen", set())):
        lines.append(f'    <dimen name="{escape(d)}">0dp</dimen>')
    for c in sorted(colors - existing_by_type.get("color", set())):
        lines.append(f'    <color name="{escape(c)}">#FF0B1320</color>')
    for st in sorted(styles - existing_by_type.get("style", set())):
        lines.append(f'    <style name="{escape(st)}" />')
    lines.append("</resources>")

    res_values_dir.mkdir(parents=True, exist_ok=True)
    (res_values_dir / "androidx_deps.xml").write_text("\n".join(lines), encoding="utf-8")


def fill_missing_r_java_stubs(by_pkg: dict[str, dict[str, set[str]]], gen_dir: Path) -> None:
    """Ensure every referenced R$* class AND individual field exists in generated R.java."""
    for pkg, kinds in by_pkg.items():
        r_java = gen_dir / pkg.replace(".", "/") / "R.java"
        if not r_java.exists():
            continue
        existing = r_java.read_text(encoding="utf-8")
        extra_blocks: list[str] = []
        for kind, fields in sorted(kinds.items()):
            class_marker = f"public static final class {kind} {{"
            if class_marker in existing:
                missing_fields = [f for f in sorted(fields) if f" {f}=" not in existing and f" {f} =" not in existing]
                if missing_fields:
                    pos = existing.index(class_marker) + len(class_marker)
                    inject = []
                    for fld in missing_fields:
                        if kind == "styleable" and "_" not in fld and fld[0].isupper():
                            inject.append(f"\n    public static final int[] {fld} = new int[] {{ 0x01010000 }};")
                        else:
                            inject.append(f"\n    public static final int {fld} = 0;")
                    existing = existing[:pos] + "".join(inject) + existing[pos:]
            else:
                block = [f"    public static final class {kind} {{"]
                for fld in sorted(fields):
                    if kind == "styleable" and "_" not in fld and fld[0].isupper():
                        block.append(f"        public static final int[] {fld} = new int[] {{ 0x01010000 }};")
                    else:
                        block.append(f"        public static final int {fld} = 0;")
                block.append("    }")
                extra_blocks.extend(block)
        if extra_blocks:
            idx = existing.rfind("}")
            existing = existing[:idx] + "\n" + "\n".join(extra_blocks) + "\n}\n"
        r_java.write_text(existing, encoding="utf-8")


def verify_zero_missing_r_fields(all_jars: list[Path], r_jar: Path) -> None:
    """Fail-fast static bytecode gate ensuring zero NoSuchFieldError on any R$* field at runtime."""
    all_refs = collect_r_refs(all_jars)
    defined: dict[str, set[str]] = {}
    with zipfile.ZipFile(r_jar) as z:
        for n in z.namelist():
            if not n.endswith(".class") or "/R$" not in n:
                continue
            data = z.read(n)
            cp_count = struct.unpack(">H", data[8:10])[0]
            pos = 10
            cp: list[str | None] = [None] * cp_count
            i = 1
            while i < cp_count:
                tag = data[pos]; pos += 1
                if tag == 1:
                    ln = struct.unpack(">H", data[pos:pos + 2])[0]; pos += 2
                    cp[i] = data[pos:pos + ln].decode("utf-8", "replace"); pos += ln
                elif tag in (3, 4): pos += 4
                elif tag in (5, 6): pos += 8; i += 1
                elif tag in (7, 8, 16, 19, 20): pos += 2
                elif tag in (9, 10, 11, 12, 17, 18): pos += 4
                elif tag == 15: pos += 3
                else: break
                i += 1
            pos += 6
            if_cnt = struct.unpack(">H", data[pos:pos + 2])[0]; pos += 2 + if_cnt * 2
            fld_cnt = struct.unpack(">H", data[pos:pos + 2])[0]; pos += 2
            flds: set[str] = set()
            for _ in range(fld_cnt):
                _, name_idx, _, attr_cnt = struct.unpack(">HHHH", data[pos:pos + 8]); pos += 8
                if cp[name_idx]:
                    flds.add(cp[name_idx])
                for _ in range(attr_cnt):
                    _, alen = struct.unpack(">HI", data[pos:pos + 6]); pos += 6 + alen
            defined[n[:-6]] = flds

    missing = []
    for pkg, kinds in sorted(all_refs.items()):
        for kind, fields in sorted(kinds.items()):
            cls_key = pkg.replace(".", "/") + "/R$" + kind
            def_flds = defined.get(cls_key, set())
            for fld in sorted(fields):
                if fld not in def_flds:
                    missing.append(f"{cls_key}.{fld}")
    if missing:
        raise RuntimeError(f"BUILD GATE FAILED: {len(missing)} missing R$* fields: {missing[:15]}")
    print("      Verified 0 missing R$* fields across all AndroidX + MapLibre + App classes.", flush=True)


def run_aapt2(args: list[str]) -> None:
    res = subprocess.run(["pc-run", AAPT2_BIN, "--", *args], capture_output=True, text=True)
    if res.returncode != 0:
        raise RuntimeError(f"aapt2 failed:\n{res.stdout}\n{res.stderr}")
    if '"exitCode": 0' not in res.stdout and '"exitCode":0' not in res.stdout:
        raise RuntimeError(f"aapt2 pc-run error:\n{res.stdout}\n{res.stderr}")


def collect_dependency_jars() -> list[Path]:
    omni_names = [
        "activity-compose.jar",
        "androidx-activity.jar",
        "androidx-core.jar",
        "androidx-fragment.jar",
        "annotation.jar",
        "compose-animation-core.jar",
        "compose-animation.jar",
        "compose-foundation-layout.jar",
        "compose-foundation.jar",
        "compose-material3.jar",
        "compose-runtime-saveable.jar",
        "compose-runtime.jar",
        "compose-ui-geometry.jar",
        "compose-ui-graphics.jar",
        "compose-ui-text.jar",
        "compose-ui-unit.jar",
        "compose-ui.jar",
        "dagger.jar",
        "hilt-android.jar",
        "hilt-core.jar",
        "jakarta-inject.jar",
        "javax-inject.jar",
        "lifecycle-common.jar",
        "lifecycle-runtime.jar",
        "lifecycle-service.jar",
        "lifecycle-viewmodel.jar",
        "listenablefuture.jar",
        "okhttp.jar",
        "okio.jar",
        "room-common.jar",
        "room-runtime.jar",
        "savedstate.jar",
        "sqlite.jar",
    ]
    jars = [TC_DEPS / n for n in omni_names if (TC_DEPS / n).exists()]
    if EXTRA_DEPS.exists():
        jars.extend(sorted(EXTRA_DEPS.glob("*.jar")))

    # Real MapLibre Native Android SDK 13.8.1 (OpenGL ES 3.0) + its verified Maven transitive JARs
    ml_jars = [
        ML_AAR_DIR / "classes.jar",
        ML_DEPS / "android-sdk-geojson-6.0.1.jar",
        ML_DEPS / "android-sdk-turf-6.0.1.jar",
        ML_DEPS / "maplibre-android-gestures-0.0.4/classes.jar",
        ML_DEPS / "timber-5.0.1/classes.jar",
        ML_DEPS / "gson-2.11.0.jar",
        TC_KOTLIN / "kotlinx-serialization-core.jar",
        TC_KOTLIN / "kotlinx-serialization-json.jar",
    ]
    for j in ml_jars:
        if not j.exists():
            raise FileNotFoundError(f"Missing MapLibre dependency JAR: {j}")
        jars.append(j)
    return jars


def run_all_junit5_tests() -> None:
    print("[1/6] Compiling & executing JUnit 5 test suites (core-geo + offline app components)...", flush=True)
    test_dir = BUILD_DIR / "junit_out"
    if test_dir.exists():
        shutil.rmtree(test_dir)
    test_dir.mkdir(parents=True)

    compiler_cp = ":".join(
        str(TC_KOTLIN / j)
        for j in ("kotlin-compiler-embeddable.jar", "kotlin-stdlib.jar", "kotlin-reflect.jar", "kotlinx-coroutines-core.jar", "annotations.jar")
    )
    test_sources = [
        *[str(p) for p in (ANDROID_ROOT / "core-geo/src/main/kotlin").rglob("*.kt")],
        *[str(p) for p in (ANDROID_ROOT / "core-geo/src/test/kotlin").rglob("*.kt")],
        str(ANDROID_ROOT / "app/src/main/kotlin/np/org/nepaltiptotoe/data/model/NepalModels.kt"),
        str(ANDROID_ROOT / "app/src/main/kotlin/np/org/nepaltiptotoe/data/offline/StrictOfflineNetworkGuard.kt"),
        str(ANDROID_ROOT / "app/src/main/kotlin/np/org/nepaltiptotoe/data/offline/PmTilesV3Reader.kt"),
        str(ANDROID_ROOT / "app/src/main/kotlin/np/org/nepaltiptotoe/data/offline/MapLibreStyleBuilder.kt"),
        *[str(p) for p in (ANDROID_ROOT / "app/src/test/kotlin").rglob("*.kt")],
    ]
    test_jar = test_dir / "nepal-junit5-tests.jar"
    cp = ":".join([
        str(TOOLCHAIN / "android-35.jar"),
        str(TOOLCHAIN / "org-json-test.jar"),
        str(TC_KOTLIN / "kotlin-stdlib.jar"),
        str(TC_KOTLIN / "kotlinx-coroutines-core.jar"),
        str(TC_KOTLIN / "junit-console.jar"),
        str(TC_DEPS / "okhttp.jar"),
        str(TC_DEPS / "okio.jar"),
    ])
    subprocess.run(
        [
            "java", "-Xmx1536m", "-cp", compiler_cp,
            "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler",
            "-no-stdlib", "-no-reflect", "-jvm-target", "17",
            "-classpath", cp,
            "-d", str(test_jar),
            *test_sources,
        ],
        check=True,
    )
    run_cp = ":".join([
        str(test_jar),
        str(ANDROID_ROOT / "core-geo/src/main/resources"),
        str(TOOLCHAIN / "org-json-test.jar"),
        str(TC_KOTLIN / "kotlin-stdlib.jar"),
        str(TC_KOTLIN / "kotlinx-coroutines-core.jar"),
        str(TC_DEPS / "okhttp.jar"),
        str(TC_DEPS / "okio.jar"),
    ])
    subprocess.run(
        [
            "java", "-jar", str(TC_KOTLIN / "junit-console.jar"),
            "execute",
            "--class-path", run_cp,
            "--scan-class-path", str(test_jar),
        ],
        check=True,
    )


def build_apk() -> Path:
    build_apk_dir = BUILD_DIR / "apk_build"
    if build_apk_dir.exists():
        shutil.rmtree(build_apk_dir)
    build_apk_dir.mkdir(parents=True)

    dep_jars = collect_dependency_jars()
    by_pkg = collect_r_refs(dep_jars)

    # 2. Compile MapLibre AAR resources + App resources with aapt2 and link
    print(f"[2/6] Compiling & linking App + MapLibre 13.8.1 resources with aapt2 ({len(by_pkg)} R packages)...", flush=True)
    res_stage = build_apk_dir / "res_stage"
    shutil.copytree(ANDROID_ROOT / "app/src/main/res", res_stage)
    generate_nepal_icon(res_stage / "mipmap-xxxhdpi/ic_launcher.png", 192)
    generate_nepal_icon(res_stage / "mipmap-xhdpi/ic_launcher.png", 96)

    # Scan ONLY XML resources actually defined in App + MapLibre + MapLibre-Gestures res/
    existing_by_type = collect_actual_xml_res_names(res_stage)
    for res_src in (ML_AAR_DIR / "res", ML_GESTURES_DIR / "res"):
        for rtype, names in collect_actual_xml_res_names(res_src).items():
            existing_by_type.setdefault(rtype, set()).update(names)

    emit_androidx_xml_resources(by_pkg, res_stage / "values", existing_by_type)

    app_res_flat = build_apk_dir / "app_res.zip"
    ml_res_flat = build_apk_dir / "ml_res.zip"
    gestures_res_flat = build_apk_dir / "gestures_res.zip"
    run_aapt2(["compile", "--dir", str(res_stage), "-o", str(app_res_flat)])
    run_aapt2(["compile", "--dir", str(ML_AAR_DIR / "res"), "-o", str(ml_res_flat)])
    run_aapt2(["compile", "--dir", str(ML_GESTURES_DIR / "res"), "-o", str(gestures_res_flat)])

    extra_pkgs = sorted(set(by_pkg.keys()) | {"org.maplibre.android", "org.maplibre.android.gestures"})
    gen_java = build_apk_dir / "gen_java"
    gen_java.mkdir()
    res_ap = build_apk_dir / "resources.ap_"
    staged_manifest = build_apk_dir / "AndroidManifest.xml"
    manifest_xml = (ANDROID_ROOT / "app/src/main/AndroidManifest.xml").read_text(encoding="utf-8")
    if 'package="' not in manifest_xml:
        manifest_xml = manifest_xml.replace(
            "<manifest ",
            f'<manifest package="{APP_PKG}" ',
            1,
        )
    staged_manifest.write_text(manifest_xml, encoding="utf-8")
    run_aapt2([
        "link",
        "--auto-add-overlay",
        "-I", str(TOOLCHAIN / "android-35.jar"),
        "--manifest", str(staged_manifest),
        "-A", str(ANDROID_ROOT / "app/src/main/assets"),
        "--java", str(gen_java),
        "--extra-packages", ":".join(extra_pkgs),
        "--min-sdk-version", "26",
        "--target-sdk-version", "35",
        "--version-code", VERSION_CODE,
        "--version-name", VERSION_NAME,
        "-o", str(res_ap),
        str(gestures_res_flat),
        str(ml_res_flat),
        str(app_res_flat),
    ])
    fill_missing_r_java_stubs(by_pkg, gen_java)
    # Build gate: verify zero stub 0x0 values inside org.maplibre.* R.java
    for ml_r in (gen_java / "org/maplibre/android/R.java", gen_java / "org/maplibre/android/gestures/R.java"):
        txt = ml_r.read_text(encoding="utf-8")
        assert "mapbox_defaultScaleSpanSinceStartThreshold=0x" in txt, f"Gestures dimen missing in {ml_r}!"
        assert " = 0;" not in txt, f"Found 0x0 stub resource in {ml_r}!"

    # 3. Compile R.java + Kotlin 2.3.10 + Jetpack Compose sources (core-geo + app)
    print("[3/6] Compiling R.java + core-geo + Jetpack Compose App sources (Kotlin 2.3.10 K2)...", flush=True)
    r_classes = build_apk_dir / "r_classes"
    r_classes.mkdir()
    r_java_files = [str(p) for p in gen_java.rglob("*.java")]
    subprocess.run(["javac", "--release", "17", "-d", str(r_classes), *r_java_files], check=True)
    r_jar = build_apk_dir / "r_classes.jar"
    subprocess.run(["jar", "cf", str(r_jar), "-C", str(r_classes), "."], check=True)
    verify_zero_missing_r_fields(dep_jars, r_jar)

    app_jar = build_apk_dir / "nepal-app.jar"
    compiler_cp = ":".join(
        str(TC_KOTLIN / j)
        for j in ("kotlin-compiler-embeddable.jar", "kotlin-stdlib.jar", "kotlin-reflect.jar", "kotlinx-coroutines-core.jar", "annotations.jar")
    )
    app_cp = ":".join([
        str(TOOLCHAIN / "android-35.jar"),
        str(r_jar),
        str(TC_KOTLIN / "kotlin-stdlib.jar"),
        str(TC_KOTLIN / "kotlinx-coroutines-core.jar"),
        str(TC_KOTLIN / "annotations.jar"),
        *[str(j) for j in dep_jars],
    ])
    kt_files = [
        *[str(p) for p in (ANDROID_ROOT / "core-geo/src/main/kotlin").rglob("*.kt")],
        *[str(p) for p in (ANDROID_ROOT / "app/src/main/kotlin").rglob("*.kt")],
    ]
    subprocess.run(
        [
            "java", "-Xmx1536m", "-cp", compiler_cp,
            "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler",
            "-no-stdlib", "-no-reflect", "-jvm-target", "17",
            f"-Xplugin={TC_KOTLIN / 'kotlin-compose-plugin.jar'}",
            "-classpath", app_cp,
            "-d", str(app_jar),
            *kt_files,
        ],
        check=True,
    )

    # 4. Dexing with Google D8
    print("[4/6] Running Google D8 (--release, min-api 26) on App + Compose + MapLibre 13.8.1...", flush=True)
    dex_out = build_apk_dir / "dex"
    dex_out.mkdir()
    d8_inputs = [
        str(app_jar),
        str(r_jar),
        str(TC_KOTLIN / "kotlin-stdlib.jar"),
        str(TC_KOTLIN / "kotlinx-coroutines-core.jar"),
        *[str(j) for j in dep_jars],
    ]
    subprocess.run(
        [
            "java", "-Xmx2048m", "-cp", str(TOOLCHAIN / "r8.jar"),
            "com.android.tools.r8.D8",
            "--release", "--min-api", "26",
            "--lib", str(TOOLCHAIN / "android-35.jar"),
            "--output", str(dex_out),
            *d8_inputs,
        ],
        check=True,
    )
    dex_files = sorted(dex_out.glob("classes*.dex"))
    assert dex_files, "D8 produced no DEX files!"
    print(f"      Generated {len(dex_files)} DEX file(s)", flush=True)

    # 5. Package 4-byte / 16KB page-aligned unsigned APK with arm64-v8a libmaplibre.so
    print("[5/6] Packaging aligned unsigned APK with arm64-v8a libmaplibre.so + offline assets...", flush=True)
    unsigned_apk = build_apk_dir / "nepal-unsigned.apk"
    # Entry tuple: (zip_name, bytes, store_uncompressed, alignment)
    entries: list[tuple[str, bytes, bool, int]] = []
    with zipfile.ZipFile(res_ap, "r") as zin:
        for info in zin.infolist():
            data = zin.read(info.filename)
            store = (
                info.filename == "resources.arsc"
                or info.filename.endswith(".png")
                or info.filename.endswith(".db")
                or info.filename.endswith(".bin")
            )
            entries.append((info.filename, data, store, 4))

    for df in dex_files:
        entries.append((df.name, df.read_bytes(), False, 1))

    # Native MapLibre OpenGL ES 3.0 library for arm64-v8a (16KB page-aligned uncompressed for Android 15!)
    lib_ml = ML_AAR_DIR / "jni/arm64-v8a/libmaplibre.so"
    assert lib_ml.exists(), f"Missing {lib_ml}"
    entries.append(("lib/arm64-v8a/libmaplibre.so", lib_ml.read_bytes(), True, 16384))

    # Merge META-INF/services (critical for Kotlin Coroutines MainDispatcherFactory!)
    seen_services: set[str] = set()
    for ej in dep_jars:
        with zipfile.ZipFile(ej, "r") as zj:
            for name in zj.namelist():
                if name.startswith("META-INF/services/") and not name.endswith("/") and name not in seen_services:
                    seen_services.add(name)
                    entries.append((name, zj.read(name), False, 1))

    buf = bytearray()
    central = bytearray()
    for name, data, store, align in entries:
        name_b = name.encode("utf-8")
        crc = zlib.crc32(data) & 0xFFFFFFFF
        if store:
            method, comp = 0, data
            pad_len = (-(len(buf) + 30 + len(name_b))) % align
            extra = b"\x00" * pad_len
        else:
            method = 8
            co = zlib.compressobj(9, zlib.DEFLATED, -15)
            comp = co.compress(data) + co.flush()
            extra = b""
        local_off = len(buf)
        buf += struct.pack("<IHHHHHIIIHH", 0x04034B50, 20, 0, method, 0, 0, crc, len(comp), len(data), len(name_b), len(extra))
        buf += name_b + extra + comp
        central += struct.pack("<IHHHHHHIIIHHHHHII", 0x02014B50, 20, 20, 0, method, 0, 0, crc, len(comp), len(data), len(name_b), 0, 0, 0, 0, 0, local_off)
        central += name_b
    cd_off = len(buf)
    buf += central
    buf += struct.pack("<IHHHHIIH", 0x06054B50, 0, 0, len(entries), len(entries), len(central), cd_off, 0)
    unsigned_apk.write_bytes(bytes(buf))

    # 6. Sign & cryptographically verify APK (Scheme v2 + v3)
    print(f"[6/6] Signing & verifying NepalTipToToe-v{VERSION_NAME}.apk with Google apksig (v2+v3)...", flush=True)
    keystore = Path(os.environ.get("NEPAL_KEYSTORE_PATH", str(ANDROID_ROOT / "nepal-release.keystore")))
    key_alias = os.environ.get("NEPAL_KEY_ALIAS", "nepal-tip-to-toe")
    ks_pass = os.environ.get("NEPAL_KEYSTORE_PASS", "").strip()
    if not ks_pass:
        pass_file = Path.home() / ".vscodroid" / "nepal_keystore_pass"
        if pass_file.is_file():
            ks_pass = pass_file.read_text(encoding="utf-8").strip()
    if not ks_pass:
        raise RuntimeError(
            "Missing keystore password. Set NEPAL_KEYSTORE_PASS in your environment "
            "or store it locally in ~/.vscodroid/nepal_keystore_pass (chmod 600)."
        )
    if not keystore.exists():
        kt_env = os.environ.copy()
        kt_env["NEPAL_KEYSTORE_PASS"] = ks_pass
        subprocess.run(
            [
                "keytool", "-genkeypair", "-v",
                "-keystore", str(keystore),
                "-storetype", "PKCS12",
                "-alias", key_alias,
                "-keyalg", "RSA", "-keysize", "2048", "-validity", "10000",
                "-storepass:env", "NEPAL_KEYSTORE_PASS",
                "-keypass:env", "NEPAL_KEYSTORE_PASS",
                "-dname", "CN=Nepal Tip-to-Toe GIS, OU=Cartography, O=NepalTipToToe, L=Kathmandu, C=NP",
            ],
            check=True,
            env=kt_env,
            stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL,
        )

    signer_dir = build_apk_dir / "signer"
    signer_dir.mkdir(parents=True, exist_ok=True)
    subprocess.run(
        ["javac", "-cp", str(TOOLCHAIN / "apksig.jar"), "-d", str(signer_dir), str(WORKSPACE / "tools/ApkSignAndVerify.java")],
        check=True,
    )

    DIST_DIR.mkdir(parents=True, exist_ok=True)
    signed_apk = DIST_DIR / f"NepalTipToToe-v{VERSION_NAME}.apk"
    res = subprocess.run(
        [
            "java", "-cp", f"{signer_dir}:{TOOLCHAIN / 'apksig.jar'}",
            "ApkSignAndVerify",
            str(unsigned_apk), str(signed_apk), str(keystore), ks_pass, key_alias,
        ],
        check=True,
        capture_output=True,
        text=True,
    )
    print("     ", res.stdout.strip(), flush=True)

    dl_dest = Path(f"/sdcard/Download/NepalTipToToe-v{VERSION_NAME}.apk")
    if dl_dest.parent.exists():
        shutil.copy2(signed_apk, dl_dest)
        print(f"      Copied to {dl_dest}", flush=True)
    print(f"SUCCESS: Signed APK ready at {signed_apk} ({signed_apk.stat().st_size // 1024} KB)", flush=True)
    return signed_apk


if __name__ == "__main__":
    run_all_junit5_tests()
    build_apk()
