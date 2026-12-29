"""Test confirmed transfer history with temporary Mobile Files storage on loopback."""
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
    (mobile / "Track 02.mp3").write_bytes(b"new")
    (mobile / "Mix.mp3").write_bytes(b"old")
    calls = []

    @app.after_request
    def lost_reply(response):
        if request.path.endswith("/backup/complete") and response.status_code == 200:
            response.status_code = 503
        return response

    @app.before_request
    def count():
        calls.append(request.path)

    local = make_server("127.0.0.1", 0, app, ssl_context=(cert, key), request_handler=Quiet)
    fixture = config / "test.json"
    fixture.write_text(json.dumps(dict(url=f"https://127.0.0.1:{local.server_port}", token=token, device_id="test",
        sha256=hashlib.sha256(ssl.PEM_cert_to_DER_cert(Path(cert).read_text())).hexdigest())))
    Thread(target=local.serve_forever, daemon=True).start()
    try:
        gradle = os.getenv("HC_GRADLE") or str(root / ("gradlew.bat" if os.name == "nt" else "gradlew"))
        subprocess.run([gradle, "--offline", ":app:testReleaseUnitTest", "--console=plain",
                        "--tests", "*TransferHistoryTest", ":app:assembleRelease"],
                       cwd=root, env=dict(os.environ, HC_HISTORY_FIXTURE=str(fixture)), check=True)
        if calls.count("/api/v1/files/upload") != 3 or calls.count("/api/v1/backup/complete") != 1:
            raise RuntimeError("Transfer repeated after lost completion reply")
        if (mobile / "Mix.mp3").read_bytes() != b"old" or len(list(mobile.glob("Mix (HomeCloud *).mp3"))) != 1:
            raise RuntimeError("Conflict report did not match Mobile Files")
        print("Mobile Files history: 3 uploaded, 1 identical, 1 conflict, no double counting after lost reply.")
    finally:
        local.shutdown()
        local.server_close()
