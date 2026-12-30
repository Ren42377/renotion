"""Run only against the disposable Renotion test app in the Android UI workflow."""

import json
import math
import os
from pathlib import Path
import re
from statistics import median
import subprocess
import sys
import tempfile
import time
from xml.etree import ElementTree as ET


def adb(*args, data=None, timeout=60):
    return subprocess.run(["adb", *args], input=data, check=True, stdout=subprocess.PIPE, timeout=timeout).stdout


def project(media):
    scene = ET.Element("scene", title="Renotion Performance", width="1920", height="1080",
                       fps="30", totalTime="12000", bgcolor="#ff252033")
    video, audio = media + "bars.mp4", media + "tone.wav"
    ET.SubElement(scene, "media", uri=video, filename="bars.mp4", type="video/mp4",
                  width="1920", height="1080", fps="30", duration="12000000")
    ET.SubElement(scene, "media", uri=audio, filename="tone.wav", type="audio/wav", duration="12000000")

    def layer(kind, number, **attributes):
        return ET.SubElement(scene, kind, id=str(number), startTime="0", endTime="11999", **attributes)

    def position(node, x, y):
        transform = ET.SubElement(node, "transform")
        ET.SubElement(transform, "location", value=f"{x},{y},0")
        ET.SubElement(transform, "scale", value="1,1")
        return transform

    backdrop = layer("shape", 1, s=".rect", fillType="media", fillVideo=video, outTime="12000")
    position(backdrop, 960, 540)
    ET.SubElement(backdrop, "property", name="size", type="vec2", value="1920,1080")
    layer("audio", 2, src=audio, outTime="12000")
    title = layer("text", 3, size="54", fillType="color")
    ET.SubElement(title, "content").text = "Renotion 1080p"
    ET.SubElement(title, "fillColor", value="#ffffffff")
    position(title, 960, 80)
    for i in range(12):
        shape = layer("shape", i + 4, s=".rect", fillType="color", label=f"Tile {i}")
        transform = position(shape, 300 + i % 4 * 440, 250 + i // 4 * 320)
        rotation = ET.SubElement(transform, "rotation")
        for key in range(181):
            angle = 70 * math.sin(key / 10 + i)
            ET.SubElement(rotation, "kf", t=f"{key / 180:.6f}", v=f"{angle:.4f}")
        ET.SubElement(shape, "fillColor", value="#ecc0a6ff" if i % 2 else "#ed6032b6")
        ET.SubElement(shape, "property", name="size", type="vec2", value="210,110")
        if i in (2, 7):
            effect = ET.SubElement(shape, "effect", id="absent.blur", owner=str(i + 4))
            ET.SubElement(effect, "property", name="strength", type="float", value="4")
    return ET.tostring(scene)


def install_fixture(pkg):
    def put(name, data):
        adb("shell", "-T", f"run-as {pkg} sh -c 'cat > files/{name}'", data=data)

    print("Preparing generated test video, PCM and 15 layers")
    adb("shell", "run-as", pkg, "mkdir", "-p", "files/media/test-benchmark")
    with tempfile.TemporaryDirectory() as directory:
        for name, source, flags in (
            ("bars.mp4", "testsrc2=size=1920x1080:rate=30", ["-c:v", "libx264", "-preset", "veryfast",
                                                          "-pix_fmt", "yuv420p", "-g", "30", "-threads", "2"]),
            ("tone.wav", "sine=frequency=440:sample_rate=48000", ["-c:a", "pcm_s16le"]),
        ):
            target = Path(directory, name)
            subprocess.run(["ffmpeg", "-nostdin", "-loglevel", "error", "-f", "lavfi", "-i", source,
                            "-t", "12", *flags, str(target)], check=True, timeout=90)
            put("media/test-benchmark/" + name, target.read_bytes())
    put("benchmark.xml", project(f"file:///data/user/0/{pkg}/files/media/test-benchmark/"))


def trial(pkg, report, number):
    print(f"Starting trial {number}")
    adb("shell", "am", "force-stop", pkg)
    adb("logcat", "-c")
    start = adb("shell", "am", "start", "-W", "-n", f"{pkg}/app.absentmotion.MainActivity",
                "--es", "onboarding", "done", "--ez", "gl", "true", "--ei", "bench", "4",
                "--ez", "benchselect", "true", "--ez", "benchseeks", "true", "--es", "xml",
                f"/data/user/0/{pkg}/files/benchmark.xml").decode()
    (report / f"bench-{number}-start.txt").write_text(start)
    deadline = time.monotonic() + 240
    while time.monotonic() < deadline:
        time.sleep(2)
        log = adb("logcat", "-d", "-v", "raw", "AMBench:I", "AMVideo:W", "AMEngine:E",
                  "AndroidRuntime:E", "*:S").decode(errors="replace")
        if "done" in log.splitlines():
            break
        if "FATAL EXCEPTION" in log:
            raise RuntimeError(log[-3000:])
    else:
        raise TimeoutError(log[-3000:])
    (report / f"bench-{number}.log").write_text(log)
    if re.search(r"Cannot decode|preview rendering failed|FATAL EXCEPTION", log):
        raise RuntimeError(log[-3000:])
    memory = adb("shell", "dumpsys", "meminfo", pkg).decode()
    (report / f"bench-{number}-memory.txt").write_text(memory)
    phases = [json.loads(line) for line in log.splitlines() if line.startswith('{"phase":')]
    if {p["phase"] for p in phases} != {"play", "scrub", "drag", "seek"}:
        raise RuntimeError(f"Incomplete measurements: {phases}")
    result = {"editorStartMs": int(re.search(r"TotalTime:\s*(\d+)", start)[1]),
              "postRunPssKiB": int(re.search(r"TOTAL PSS:\s*(\d+)", memory)[1])}
    for p in phases:
        key = p["phase"]
        if key == "seek":
            result.update(seekP95=p["seekP95"], seekTimeouts=p["timeouts"])
            continue
        if min(p["uiFrames"], p["renders"], p["advanced"]) <= 0:
            raise RuntimeError(f"Empty phase: {p}")
        result[key + ".slowUiPct"] = p["uiSlow"] * 100 / p["uiFrames"]
        for field in ("uiP95", "renderP95", "previewFps"):
            result[key + "." + field] = p[field]
    print(result)
    return result


if __name__ == "__main__":
    folder, package = Path(sys.argv[1]), sys.argv[2]
    if package != "com.ren42377.renotion.test":
        raise ValueError("The benchmark requires the disposable test package")
    install_fixture(package)
    trials = [trial(package, folder, index) for index in range(1, 4)]
    medians = {key: round(median(row[key] for row in trials), 3) for key in trials[0]}
    (folder / "benchmark.json").write_text(json.dumps({"trials": trials, "median": medians}, indent=2))
    print(medians)
    with open(os.environ["GITHUB_STEP_SUMMARY"], "a") as summary:
        print("### 1080p30 · 15 layers · emulator, Full preview, 3 runs\n", file=summary)
        print("| Metric | Median |\n|---|---:|", file=summary)
        for name, value in medians.items():
            print(f"| {name} | {value} |", file=summary)
    if any(row["seekTimeouts"] for row in trials):
        raise RuntimeError("A seek failed to reach the requested frame in 2 seconds")
