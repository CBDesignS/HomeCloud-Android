"""Test device storage reporting with temporary Mobile Files storage on loopback."""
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
    registry = {"test": dict(name="Fixture", allowed=["mobile"], subfolders=["mobile"], token_hash=digest(token))}
    (config / "devices.json").write_text(json.dumps(registry))
    stats = dict(rules={}, uploads=dict(mobile=dict(files=2, size=42, since="fixture")))
    (config / "activity.json").write_text(json.dumps(dict(phones=dict(test=stats), history=[])))
    app = create_app(config, storage)
    local = make_server("127.0.0.1", 0, app, ssl_context=(cert, key), request_handler=Quiet)
    fixture = config / "test.json"
    fixture.write_text(json.dumps(dict(url=f"https://127.0.0.1:{local.server_port}", token=token, device_id="test",
        sha256=hashlib.sha256(ssl.PEM_cert_to_DER_cert(Path(cert).read_text())).hexdigest())))
    Thread(target=local.serve_forever, daemon=True).start()
    try:
        gradle = os.getenv("HC_GRADLE") or str(root / ("gradlew.bat" if os.name == "nt" else "gradlew"))
        only = os.getenv("HC_USAGE_TEST")
        subprocess.run([gradle, "--offline", ":app:testReleaseUnitTest", "--console=plain",
                        "--tests", only or "*DeviceUsageTest", ":app:assembleRelease"],
                       cwd=root, env=dict(os.environ, HC_USAGE_FIXTURE=str(fixture)), check=True)
        if list(mobile.iterdir()):
            raise AssertionError("Access check changed Mobile Files")
    finally:
        local.shutdown()
        local.server_close()
