"""Exercise Android file browsing with an isolated Mobile Files destination."""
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
    for i in range(102):
        (mobile / f"item-{i}.txt").write_bytes(b"x")
    target = mobile / "Holiday.MP4"
    target.write_bytes(bytes(1000))
    os.utime(target, (1600000000, 1600000000))
    (mobile / ".ignore").write_bytes(b"x")
    (mobile / "subfolder").mkdir()
    cert, key = certificate(config)
    settings = dict(name="Fixture", user="test", password_hash="disabled",
                    destinations=[dict(id="mobile", label="Mobile Files", path=mobile.name)])
    (config / "settings.json").write_text(json.dumps(settings))
    token = secrets.token_urlsafe(32)
    registry = {"test": dict(name="Fixture", allowed=["mobile"], token_hash=digest(token))}
    (config / "devices.json").write_text(json.dumps(registry))
    app = create_app(config, storage)
    calls = []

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
                        "--tests", "*FileOverviewTest", ":app:assembleRelease"],
                       cwd=root, env=dict(os.environ, HC_BROWSER_FIXTURE=str(fixture)), check=True)
        if calls != ["/api/v1/files", "/api/v1/files"]:
            raise RuntimeError("Expected exactly two read-only page requests")
        print("Mobile Files: 103 entries, two HTTPS metadata requests, no file contents requested.")
    finally:
        local.shutdown()
        local.server_close()
