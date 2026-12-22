#!/usr/bin/env python3
"""Verify WorkLog export archives with Python 3 and OpenSSL. Does not extract attachments."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import subprocess
import tempfile
import zipfile


def require(condition, message):
    if not condition:
        raise ValueError(message)


def verify(path, expected_key=None):
    special = {"manifest.json", "manifest.sig"}
    required = {"public.der", "worklog.json", "zeiten.csv", "nachweis.pdf"}
    with zipfile.ZipFile(path) as archive:
        files = set(archive.namelist())
        require(len(files) == len(archive.infolist()), "Doppelte Dateinamen")
        require(required | special <= files, "Unvollständiges Archiv")
        for name in files - required - special:
            require(re.fullmatch("attachments/[a-f0-9]{64}", name), "Unerwartete Datei")
        for name, limit in [("public.der", 4096), ("manifest.sig", 4096), ("manifest.json", 128 * 1024**2)]:
            require(archive.getinfo(name).file_size <= limit, "Ungewöhnlich große Metadaten")
        public = archive.read("public.der")
        manifest = archive.read("manifest.json")
        key_id = hashlib.sha256(public).hexdigest()
        if expected_key:
            require(key_id == expected_key.lower(), "Schlüssel weicht vom erwarteten Fingerabdruck ab")
        with tempfile.TemporaryDirectory() as work:
            folder = Path(work)
            (folder / "public.der").write_bytes(public)
            (folder / "manifest.sig").write_bytes(archive.read("manifest.sig"))
            result = subprocess.run(
                ["openssl", "dgst", "-sha256", "-keyform", "DER", "-verify", "public.der",
                 "-signature", "manifest.sig"],
                input=manifest, cwd=folder, capture_output=True, check=False,
            )
            require(result.returncode == 0, "Signatur ungültig")
        metadata = json.loads(manifest)
        require(metadata["schemaVersion"] == 1 and metadata["signatureAlgorithm"] == "SHA256withECDSA",
                "Unbekanntes Manifestformat")
        hashes = metadata["sha256"]
        require(set(hashes) == files - special, "Dateiliste stimmt nicht überein")
        for name, expected in hashes.items():
            digest = hashlib.sha256()
            with archive.open(name) as stream:
                while block := stream.read(65536):
                    digest.update(block)
            require(digest.hexdigest() == expected, "Prüfsumme stimmt nicht überein")
            if name.startswith("attachments/"):
                require(name == "attachments/" + expected, "Anhang falsch benannt")
        return key_id


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description="Signatur und Dateiprüfsummen eines WorkLog-Archivs prüfen.")
    parser.add_argument("archive")
    parser.add_argument("--key", help="Vertrauenswürdig übermittelter SHA-256-Fingerabdruck von public.der")
    args = parser.parse_args()
    try:
        fingerprint = verify(args.archive, args.key)
    except (ValueError, KeyError, TypeError, OSError, zipfile.BadZipFile, RuntimeError) as error:
        parser.exit(1, f"Prüfung fehlgeschlagen ({error}).\n")
    print("Signatur und Dateiprüfsummen gültig.")
    print("SHA-256 des öffentlichen Schlüssels", fingerprint)
    if not args.key:
        print("Schlüsselidentität offen. Fingerabdruck unabhängig vergleichen.")
