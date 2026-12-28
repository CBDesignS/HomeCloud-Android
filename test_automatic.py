"""Test two automatic rules with temporary Mobile Files storage on loopback."""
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
        gradle = str(root / ("gradlew.bat" if os.name == "nt" else "gradlew"))
        subprocess.run([gradle, ":app:testReleaseUnitTest", "--rerun", "--console=plain", "--tests", "*MobileFilesTest"],
                       cwd=root, env=dict(os.environ, HC_MOBILE_FIXTURE=str(fixture)), check=True)
        for endpoint in ("device", "destinations"):
            if calls.count("/api/v1/" + endpoint) != 1:
                raise RuntimeError("Expected a single lookup for " + endpoint)
        for name, length in [("photos.bin", 4096), ("videos.bin", 131073)]:
            if (mobile / name).read_bytes() != bytes(i % 251 for i in range(length)):
                raise RuntimeError("Unexpected bytes for " + name)
        print("Mobile Files: 2 rules, 1 history request, 1 destinations request, 135169 bytes matched.")
    finally:
        local.shutdown()
        local.server_close()
