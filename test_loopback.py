"""Run the Android transfer engine against a disposable sibling HomeCloud-Docker checkout."""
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


def run():
    with tempfile.TemporaryDirectory() as tmp:
        config = Path(tmp)
        storage = config / "files"
        storage.mkdir()
        for index in range(501):
            (storage / f"equal-{index}.jpg").write_bytes(b"x")
        cert, key = certificate(config)
        settings = dict(name="Fixture", user="test", password_hash="disabled",
                        destinations=[dict(id="camera", label="Camera", path=".")])
        (config / "settings.json").write_text(json.dumps(settings))
        token = secrets.token_urlsafe(32)
        registry = {"test": dict(name="Fixture", allowed=["camera"], token_hash=digest(token))}
        (config / "devices.json").write_text(json.dumps(registry))
        app = create_app(config, storage)
        seen = []
        faults = set()
        reads = []

        @app.before_request
        def transient_check():
            from flask import request
            if request.path == "/api/v1/files/check" and "check" not in faults:
                faults.add("check")
                return {"error": "try again"}, 503

        @app.after_request
        def checkpoints(response):
            from flask import request
            if request.path == "/api/v1/backup/complete" and response.status_code == 200:
                seen.append(response.get_json()["through_ms"])
                if "completion" not in faults:
                    # Commit succeeded, but the client never saw the acknowledgement.
                    faults.add("completion")
                    return app.response_class(status=502)
            if request.path == "/api/v1/files/original" and response.status_code == 206:
                start = request.range.ranges[0][0]
                reads.append(start)
                if start > 0 and "range" not in faults:
                    faults.add("range")
                    return app.response_class(status=503)
            if request.path == "/api/v1/files/upload" and request.args.get("name") == "Retry.bin" and response.status_code == 201:
                if "upload" not in faults:
                    faults.add("upload")
                    return app.response_class(status=502)
            return response

        local = make_server("127.0.0.1", 0, app, ssl_context=(cert, key), request_handler=Quiet)
        fixture = config / "test.json"
        fixture.write_text(json.dumps(dict(url=f"https://127.0.0.1:{local.server_port}", token=token, device_id="test",
            sha256=hashlib.sha256(ssl.PEM_cert_to_DER_cert(Path(cert).read_text())).hexdigest())))
        Thread(target=local.serve_forever, daemon=True).start()
        try:
            gradle = sys.argv[1] if len(sys.argv) > 1 else str(root / ("gradlew.bat" if os.name == "nt" else "gradlew"))
            subprocess.run([gradle, ":app:testReleaseUnitTest", "--rerun", "--console=plain", "--tests", "*TransferTest"],
                           cwd=root, env=dict(os.environ, HOMECLOUD_TEST_FIXTURE=str(fixture)), check=True)
            if seen[:6] != [1100, 1200, 1400, 1999, 2100, 2200] or len(seen) != 12:
                raise RuntimeError(f"Unexpected checkpoints: {seen}")
            if faults != {"check", "completion", "range", "upload"} or reads[:3] != [0, 4194304, 4194304]:
                raise RuntimeError(f"Recovery scenario incomplete: {faults}, {reads}")
            for name in ["Camera + 01 & café.jpg", "Retry.bin"]:
                if (storage / name).read_bytes() != bytes(i % 251 for i in range(4194321)):
                    raise RuntimeError("File contents changed")
            print("Verified lost upload and completion replies, range retry, transfer diagnostics, bytes, duplicates and split timestamps")
        finally:
            local.shutdown()
            local.server_close()


if __name__ == "__main__":
    run()
