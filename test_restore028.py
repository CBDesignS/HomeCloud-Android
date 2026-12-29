"""Test selective restores and retry with temporary Mobile Files storage on loopback."""
import hashlib
import json
import os
from pathlib import Path
import secrets
import ssl
import subprocess
import sys
import tempfile
from threading import Thread

root = Path(__file__).resolve().parent
sys.path.insert(0, str(root.parent / "HomeCloud-Docker"))
from simulate_phone import certificate, Quiet, make_server, create_app
from devices import digest
from flask import request

with tempfile.TemporaryDirectory() as tmp:
    config = Path(tmp)
    storage = config / "storage"
    mobile = storage / "Mobile Files"
    mobile.mkdir(parents=True)
    cert, key = certificate(config)
    settings = dict(name="Fixture", user="test", password_hash="disabled",
                    destinations=[dict(id="mobile", label="Mobile Files", path=mobile.name)])
    (config / "settings.json").write_text(json.dumps(settings))
    token = secrets.token_urlsafe(32)
    registry = {"test": dict(name="Fixture", allowed=["mobile"], token_hash=digest(token))}
    (config / "devices.json").write_text(json.dumps(registry))
    app = create_app(config, storage)
    for i in range(101):
        (mobile / f"item-{i}.txt").write_bytes(b"x")
    for i in range(1, 6):
        song = mobile / f"Track 0{i}.mp3"
        song.write_bytes(str(i).encode() * (4194305 if i == 1 else 1234))
        os.utime(song, (1600000000, 1600000000))
    reads = []

    @app.before_request
    def interrupt_one_file():
        if request.path.endswith("/files/original"):
            name = request.args["name"]
            reads.append(name)
            if name == "Track 03.mp3" and reads.count(name) == 1:
                return "", 404

    local = make_server("127.0.0.1", 0, app, ssl_context=(cert, key), request_handler=Quiet)
    fixture = config / "test.json"
    fixture.write_text(json.dumps(dict(url=f"https://127.0.0.1:{local.server_port}", token=token, device_id="test",
        sha256=hashlib.sha256(ssl.PEM_cert_to_DER_cert(Path(cert).read_text())).hexdigest())))
    Thread(target=local.serve_forever, daemon=True).start()
    try:
        gradle = os.getenv("HC_GRADLE") or str(root / ("gradlew.bat" if os.name == "nt" else "gradlew"))
        subprocess.run([gradle, "--offline", ":app:testReleaseUnitTest", "--console=plain",
                        "--tests", "*RestoreBatchTest", ":app:assembleRelease"],
                       cwd=root, env=dict(os.environ, HC_RESTORE_FIXTURE=str(fixture)), check=True)
        if reads != ["Track 01.mp3", "Track 01.mp3", "Track 03.mp3", "Track 04.mp3", "Track 03.mp3"]:
            raise RuntimeError(f"Unexpected range requests {reads}")
        print("Mobile Files: two pages, selection exclusions, 4 MiB boundary, existing file skipped, only failed file retried.")
    finally:
        local.shutdown()
        local.server_close()
