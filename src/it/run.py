"""Run PocketMobs probes in new throwaway servers. See README.md for prerequisites."""

import argparse
import hashlib
import json
import os
import queue
import re
import shutil
import socket
import subprocess
import sys
import tempfile
import threading
import time
import zipfile
from pathlib import Path

from client import LocalPlayer
from verify_jar import verify

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
LOOPBACK = "127.0.0.1"
FLAGS = getattr(subprocess, "CREATE_NO_WINDOW", 0)


def digest(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def executable(home, name):
    filename = name + (".exe" if os.name == "nt" else "")
    return str(Path(home) / "bin" / filename) if home else filename


def build_probes(output, args):
    cp = args.classpath.read_text(encoding="utf-8").strip()
    plugin = output / "PocketMobs.jar"
    shutil.copyfile(ROOT / "target/PocketMobs.jar", plugin)
    for name, folder, resources in (("PocketMobsProbe", "java", "resources"), ("Vault", "vault", "vault")):
        if name == "Vault" and args.mode == "entities":
            continue
        classes = output / name
        classes.mkdir()
        sources = sorted((HERE / folder).rglob("*.java"))
        subprocess.run([executable(args.jdk21, "javac"), "-J-XX:ActiveProcessorCount=2", "-J-XX:TieredStopAtLevel=1",
                        "-J-Xmx160m", "-J-XX:+UseSerialGC",
                        "--release", "21", "-encoding", "UTF-8", "-proc:none", "-cp", cp + os.pathsep + str(plugin),
                        "-d", classes, *sources], check=True, creationflags=FLAGS)
        archive = output / (name + ".jar")
        if name == "Vault":
            # Only the isolated test server sees this test double and the Vault API.
            api = next(Path(p) for p in cp.split(os.pathsep) if Path(p).name.startswith("VaultAPI-"))
            shutil.copyfile(api, archive)
        with zipfile.ZipFile(archive, "a", zipfile.ZIP_DEFLATED) as jar:
            for path in classes.rglob("*.class"):
                jar.write(path, path.relative_to(classes).as_posix())
            jar.write(HERE / resources / "plugin.yml", "plugin.yml")
    return verify(plugin)


def prepare(output, args, server):
    with zipfile.ZipFile(server) as archive:
        version = json.loads(archive.read("version.json"))
        expected, _, vanilla = archive.read("META-INF/download-context").decode().strip().split("\t")
    if Path(vanilla).name != vanilla or not vanilla.endswith(".jar"):
        raise ValueError("Invalid vanilla cache filename")
    wd = Path(tempfile.mkdtemp(prefix="server-", dir=output))
    if args.cache:
        source = args.cache / vanilla
        if digest(source) != expected:
            raise ValueError(f"Wrong vanilla checksum for {vanilla}")
        (wd / "cache").mkdir()
        shutil.copyfile(source, wd / "cache" / vanilla)
    (wd / "plugins").mkdir()
    for name in ("PocketMobs.jar", "PocketMobsProbe.jar"):
        shutil.copyfile(output / name, wd / "plugins" / name)
    shutil.copyfile(args.eula, wd / "eula.txt")
    for sample in (output / "fixtures").glob("*.bin"):
        shutil.copyfile(sample, wd / sample.name)
    allowed = [{"uuid": "34dbb568-4b0d-3be5-b46b-98888642c84d", "name": "PocketProbe"}]
    (wd / "whitelist.json").write_text(json.dumps(allowed), encoding="utf-8")
    (wd / "bukkit.yml").write_text("settings:\n  allow-end: false\n", encoding="utf-8")
    return wd, version


def configure(wd):
    with socket.socket() as sock:
        sock.bind((LOOPBACK, 0))
        port = sock.getsockname()[1]
    properties = {
        "server-ip": LOOPBACK, "server-port": port, "network-compression-threshold": -1,
        "online-mode": "false", "white-list": "true", "enforce-secure-profile": "false",
        "enable-rcon": "false", "enable-query": "false", "allow-flight": "true",
        "spawn-protection": 0, "view-distance": 2, "simulation-distance": 2, "max-players": 3,
        "level-seed": 1879, "level-type": "minecraft:flat", "generate-structures": "false",
        "pause-when-empty-seconds": -1, "allow-nether": "false", "max-tick-time": 120000,
        "generator-settings": json.dumps({"biome": "minecraft:plains", "layers": [
            {"block": "minecraft:bedrock", "height": 1}, {"block": "minecraft:dirt", "height": 2},
            {"block": "minecraft:grass_block", "height": 1}]}),
    }
    (wd / "server.properties").write_text("".join(f"{k}={v}\n" for k, v in properties.items()), encoding="utf-8")
    return port


def validate(log, version, phase, wd, extended=False):
    data = log.read_text(encoding="utf-8", errors="replace")
    if "PM_PROBE_FAIL" in data:
        detail = data.partition("PM_PROBE_FAIL")[2].splitlines()[:2]
        raise RuntimeError(f"Probe failed {' '.join(detail)} in {log}")
    failure = re.search(r"(?m)^.*?\b(?:ERROR|FATAL)\].*$", data)
    if failure:
        raise RuntimeError(f"{failure[0][:180]} in {log}")
    required = ["Done (", "Enabling PocketMobs v", "PM_CONFIG_OK", "PM_PROBE_PASS", "Stopping server", "Disabling PocketMobs v"]
    if phase == "entities":
        required.extend(["PM_LEGACY_OK", "PM_REMOTE_OK", "PM_CATALOG_OK", "PM_METADATA removedMob retained=0 other=1",
                         "PM_STORAGE_DISPENSER_OK", "PM_STORAGE_OK"])
        if extended:
            required.append("PM_SIZES samples=")
        if version["id"] != "1.21.5":
            required.append("PM_MIGRATION_OK")
    elif phase == "players":
        uses, launches = (26, 23) if extended else (18, 15)
        required.extend(["PM_PLAYER_READY", "PM_PET_OK", "PM_STORAGE_PLAYER_OK",
                         f"throws={launches}", "PM_ECONOMY depositPlayer balance=90.0"])
        if extended:
            required.append("PM_GROUND_OK")
        if data.count("PM_USE_ITEM") != uses or data.count("PM_LAUNCH ") != launches:
            raise RuntimeError(f"Unexpected player action count in {log}")
    else:
        required.append("PM_RETURNS_" + phase.upper())
        if (wd / "plugins/PocketMobs/pending-returns.yml").exists() != (phase == "seed"):
            raise RuntimeError(f"Unexpected pending return state after {phase}")
    missing = [token for token in required if token not in data]
    if missing:
        raise RuntimeError(f"Missing {missing} in {log}")
    if phase == "entities":
        sizes = re.findall(r"PM_STORAGE_OK payload=(\d+) item=(\d+) server=(\d+) checks=(\d+)", data)
        if len(sizes) != 1:
            raise RuntimeError(f"Expected one server-storage result in {log}")
        payload, item, server, checks = map(int, sizes[0])
        if not (payload == 12288 < item and 0 < 4 * server < item and checks >= 30):
            raise RuntimeError(f"Invalid server-storage result {sizes[0]} in {log}")
    if phase in ("seed", "recover", "verify"):
        # Each phase is a fresh JVM. Compare the actual reference across all completed restarts.
        references = set()
        for part in ("seed", "recover", "verify"):
            previous = (wd / (part + ".log")).read_text(encoding="utf-8", errors="replace")
            ids = re.findall(r"PM_RETURNS_" + part.upper() + r" reference=([a-f0-9-]{36})\b", previous)
            if len(ids) != 1:
                raise RuntimeError(f"Expected one reference in {part}.log in {wd}")
            references.add(ids[0])
            if part == phase:
                break
        if len(references) != 1:
            raise RuntimeError(f"Returned reference changed after restart in {wd}")
    if re.search(r"\b(ERROR|FATAL)\]|PM_PROBE_FAIL|kicked for floating|Could not pass event|Exception in thread", data):
        raise RuntimeError(f"Unexpected errors in {log}")
    if re.search(r"PocketProbe[^\r\n]*lost connection:", data.partition("PM_PROBE_PASS")[0]):
        raise RuntimeError(f"Premature player disconnect in {log}")
    check = re.search(r"PM_PROBE_PASS [^\r\n]*?checks=(\d+)", data)
    if not check:
        raise RuntimeError(f"No check count in {log}")
    return int(check.group(1))


def launch(wd, server, version, phase, args):
    port = configure(wd)
    player = None
    java = executable(args.jdk25 if version["java_version"] >= 25 else args.jdk21, "java")
    options = [java, "-Xms128m", "-Xmx832m", "-XX:+UseSerialGC", "-XX:TieredStopAtLevel=1",
               "-XX:ActiveProcessorCount=3", "-Dfile.encoding=UTF-8", "-Dstdout.encoding=UTF-8",
               "-Dstderr.encoding=UTF-8", "-Dterminal.ansi=false",
               "-Dterminal.jline=false", "-Dpocketmobs.integration=true"]
    if args.extended and phase in ("entities", "players"):
        options.append("-Dpocketmobs.extended=true")
    if phase != "entities":
        shutil.copyfile(wd.parent / "Vault.jar", wd / "plugins/Vault.jar")
        options.append("-Dpocketmobs.player=true")
        if phase != "players":
            options.append("-Dpocketmobs.restart=" + phase)
        player = LocalPlayer(port, version["protocol_version"], args.check_wire and phase == "players")

    log = wd / (phase + ".log")
    print(f"{server.name}  {phase}  {log}", flush=True)
    proc = subprocess.Popen([*options, "-jar", server, "--nogui"], cwd=wd, stdout=subprocess.PIPE,
                            stderr=subprocess.STDOUT, stdin=subprocess.PIPE, creationflags=FLAGS)
    lines = queue.Queue()

    def capture():
        with log.open("wb") as stream:
            for raw in proc.stdout:
                stream.write(raw)
                stream.flush()
                lines.put(raw.decode("utf-8", "replace"))
        lines.put(None)

    def command(text):
        proc.stdin.write((text + "\n").encode())
        proc.stdin.flush()

    reader = threading.Thread(target=capture, daemon=True)
    reader.start()
    try:
        deadline = time.monotonic() + args.timeout
        while time.monotonic() < deadline:
            if player and player.error:
                raise player.error
            try:
                line = lines.get(timeout=1)
            except queue.Empty:
                continue
            if line is None or "PM_PROBE_FAIL" in line or "ERROR]" in line:
                break
            if player:
                if "PM_PLAYER_READY" in line:
                    player.start()
                elif "PM_USE_ITEM" in line:
                    player.throw()
                elif "PM_GIVE_ITEM" in line:
                    command("pocketmob give PocketProbe farm_ball 64")
            if "PM_PROBE_PASS" in line:
                break
        else:
            raise TimeoutError(f"Deadline exceeded for {log}")
    finally:
        if player:
            player.stopping = True
        if proc.poll() is None:
            try:
                command("stop")
                proc.wait(timeout=90)
            except (subprocess.TimeoutExpired, BrokenPipeError):
                # Only the process created above is eligible for cleanup.
                if proc.poll() is None:
                    proc.kill()
                proc.wait(timeout=30)
        reader.join(timeout=15)
    if proc.returncode or reader.is_alive():
        raise RuntimeError(f"Unclean server shutdown, code {proc.returncode}. See {log}")
    count = validate(log, version, phase, wd, args.extended)
    if player and player.check_wire:
        ids = re.findall(r'PM_STORAGE_PLAYER_OK reference=([a-f0-9-]{36})\b', log.read_text(encoding="utf-8", errors="replace"))
        if len(ids) != 1 or ids[0] not in player.references:
            raise RuntimeError("The player's received item did not include the expected record UUID")
        print(f"PM_WIRE_OK {server.name} references={len(player.references)}", flush=True)
    return count


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--server", type=Path, action="append", required=True, help="Local Paperclip JAR, repeatable")
    parser.add_argument("--eula", type=Path, required=True, help="Existing accepted test-server eula.txt")
    parser.add_argument("--cache", type=Path, help="Folder containing pre-downloaded mojang_<version>.jar files")
    parser.add_argument("--classpath", type=Path, default=ROOT / "target/it-classpath.txt")
    parser.add_argument("--jdk21", default=os.getenv("JAVA21_HOME", os.getenv("JAVA_HOME")))
    parser.add_argument("--jdk25", default=os.getenv("JAVA25_HOME"))
    parser.add_argument("--timeout", type=int, default=360, help="Deadline per process in seconds")
    parser.add_argument("--mode", choices=["entities", "players", "restart", "both", "all"], default="both")
    parser.add_argument("--upgrade-from", type=Path, help="In restart mode, create the pending ball on this older server")
    parser.add_argument("--check-wire", action="store_true", help="Check the UUID tag in client packets in the players phase")
    parser.add_argument("--extended", action="store_true", help="Also measure payloads and test ground drops and timeouts")
    args = parser.parse_args()
    if args.upgrade_from and args.mode != "restart":
        parser.error("--upgrade-from requires --mode restart")
    if args.check_wire and args.mode not in ("players", "both", "all"):
        parser.error("--check-wire requires a players phase")
    if not re.search(r"(?im)^\s*eula\s*=\s*true\s*$", args.eula.read_text(encoding="utf-8")):
        parser.error("An accepted test-server eula.txt is required")
    phases = {"entities": ["entities"], "players": ["players"], "restart": ["seed", "recover", "verify"],
              "both": ["entities", "players"], "all": ["entities", "players", "seed", "recover", "verify"]}
    (ROOT / "run").mkdir(exist_ok=True)
    output = Path(tempfile.mkdtemp(prefix="pocketmobs-", dir=ROOT / "run"))
    print("Output", output, flush=True)
    # Pin a single copy per batch. Updating a fixture during a long matrix run must not mix samples.
    samples = output / "fixtures"
    shutil.copytree(HERE / "fixtures", samples)
    results = {"plugin_sha256": build_probes(output, args), "mode": args.mode, "extended": args.extended,
               "check_wire": args.check_wire,
               "fixtures": {f.name: digest(f) for f in sorted(samples.glob("*.bin"))}, "targets": []}
    for server in args.server:
        server = server.resolve(strict=True)
        entry = {"server": server.name, "sha256": digest(server), "phases": {}}
        results["targets"].append(entry)
        try:
            wd, version = prepare(output, args, server)
            entry.update(version=version["id"], java=version["java_version"], folder=wd.name)
            for phase in phases[args.mode]:
                if phase == "seed" and args.upgrade_from:
                    source = args.upgrade_from.resolve(strict=True)
                    old, old_version = prepare(output, args, source)
                    entry["upgrade_from"] = dict(server=source.name, sha256=digest(source),
                                                 version=old_version["id"], folder=old.name)
                    count = launch(old, source, old_version, phase, args)
                    # Use a fresh target world. Only the pending item and its mob record cross versions.
                    before, after = (path / "plugins/PocketMobs" for path in (old, wd))
                    after.mkdir(exist_ok=True)
                    records = list((before / "mobs").rglob("*.mob"))
                    if len(records) != 1:
                        raise RuntimeError(f"Expected one mob record after seed in {old}")
                    shutil.copytree(before / "mobs", after / "mobs")
                    shutil.copyfile(before / "pending-returns.yml", after / "pending-returns.yml")
                    shutil.copyfile(old / "seed.log", wd / "seed.log")
                else:
                    count = launch(wd, server, version, phase, args)
                if phase == "verify" and args.upgrade_from:
                    if any(p.is_file() for p in (wd / "plugins/PocketMobs/mobs").rglob("*")):
                        raise RuntimeError(f"Upgraded reference was not consumed in {wd}")
                entry["phases"][phase] = count
                actual = source if phase == "seed" and args.upgrade_from else server
                print(f"PASS {actual.name} {phase} checks={count}", flush=True)
        except Exception as error:
            entry["error"] = str(error)
            print(f"FAIL {server.name} {error}", file=sys.stderr, flush=True)
        (output / "results.json").write_text(json.dumps(results, indent=2), encoding="utf-8")
    return int(any("error" in target for target in results["targets"]))


if __name__ == "__main__":
    sys.exit(main())
