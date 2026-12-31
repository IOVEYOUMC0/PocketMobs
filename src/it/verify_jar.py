"""Check the deployable artifact, including the relocated NBT reader."""

import hashlib
import re
import sys
import xml.etree.ElementTree as ET
import zipfile
from pathlib import Path


ROOT = Path(__file__).resolve().parents[2]
BASE = "dev/lone/pocketmobs/"


def verify(path):
    version = ET.parse(ROOT / "pom.xml").findtext("{*}version")
    required = {"plugin.yml", "balls.yml", "config.yml", "lang/zh.yml", "lang/en.yml",
                "META-INF/LICENSE-adventure.txt", "META-INF/LICENSE-examination.txt",
                BASE + "Main.class", BASE + "storage/MobStore.class", BASE + "internal/nbt/BinaryTagIO.class",
                BASE + "internal/examination/Examinable.class"}
    with zipfile.ZipFile(path) as jar:
        names = jar.namelist()
        if len(names) != len(set(names)) or jar.testzip() is not None:
            raise ValueError("JAR contains duplicate or unreadable entries")
        missing = required.difference(names)
        if missing:
            raise ValueError(f"Missing release entries {sorted(missing)}")
        metadata = jar.read("plugin.yml").decode("utf-8")
        expected = {"main": "dev.lone.pocketmobs.Main", "version": version,
                    "api-version": "1.21.5", "folia-supported": "true"}
        for key, value in expected.items():
            match = re.search(rf"(?m)^{re.escape(key)}:\s*([^\r\n]+)", metadata)
            if not match or match[1].strip().strip("'\"") != value:
                raise ValueError(f"Wrong plugin metadata for {key}")
        for name in names:
            if not name.endswith(".class"):
                continue
            if not name.startswith(BASE) or name.startswith(BASE + "qa/") or name.endswith("Test.class"):
                raise ValueError(f"Unexpected bundled class {name}")
            major = int.from_bytes(jar.read(name)[6:8], "big")
            if major > 65 or (not name.startswith(BASE + "internal/") and major != 65):
                raise ValueError(f"Unexpected class version {major} for {name}")
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


if __name__ == "__main__":
    artifact = Path(sys.argv[1]) if len(sys.argv) > 1 else ROOT / "target/PocketMobs.jar"
    print(f"PASS {artifact.name} sha256={verify(artifact)}")
