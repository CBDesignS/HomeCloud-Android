"""Test gallery and duplicate detection with temporary Mobile Files storage on loopback."""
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
    from PIL import Image
    from PIL.TiffImagePlugin import IFDRational as R
    exif = Image.Exif()
    exif[34853] = {1: "N", 2: (R(51), R(30), R(0)), 3: "W", 4: (R(1), R(15), R(0))}
    exif[272] = "Demo camera"
    sample = mobile / "Original.jpg"
    Image.new("RGB", (40, 30), "blue").save(sample, exif=exif)
    original = sample.read_bytes()
    (mobile / "Same.jpg").write_bytes(original)
    (mobile / "Different.jpg").write_bytes(original[:-1] + b"X")
    (mobile / "Unique.mp4").write_bytes(b"123")
    cert, key = certificate(config)
    settings = dict(name="Fixture", user="test", password_hash="disabled",
                    destinations=[dict(id="mobile", label="Mobile Files", path=mobile.name)])
    (config / "settings.json").write_text(json.dumps(settings))
    token = secrets.token_urlsafe(32)
    registry = {"test": dict(name="Fixture", allowed=["mobile"], manage=["mobile"], purge=["mobile"], subfolders=["mobile"], token_hash=digest(token))}
    (config / "devices.json").write_text(json.dumps(registry))
    app = create_app(config, storage)
    local = make_server("127.0.0.1", 0, app, ssl_context=(cert, key), request_handler=Quiet)
    fixture = config / "test.json"
    fixture.write_text(json.dumps(dict(url=f"https://127.0.0.1:{local.server_port}", token=token, device_id="test",
        sha256=hashlib.sha256(ssl.PEM_cert_to_DER_cert(Path(cert).read_text())).hexdigest())))
    Thread(target=local.serve_forever, daemon=True).start()
    try:
        gradle = os.getenv("HC_GRADLE") or str(root / ("gradlew.bat" if os.name == "nt" else "gradlew"))
        only = os.getenv("HC_GALLERY_TEST")
        subprocess.run([gradle, "--offline", ":app:testReleaseUnitTest", "--console=plain",
                        "--tests", only or "*GalleryTest", ":app:assembleRelease"],
                       cwd=root, env=dict(os.environ, HC_GALLERY_FIXTURE=str(fixture)), check=True)
        if sample.read_bytes() != original:
            raise AssertionError("Original changed")
    finally:
        local.shutdown()
        local.server_close()
