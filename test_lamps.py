"""Run inside the production image with external networking disabled."""
import json
import os
from pathlib import Path
import subprocess
import tempfile
import time
from urllib.request import Request, urlopen

import tinytuya  # Verify the runtime dependency before substituting the fake.

BASE = "http://127.0.0.1:18081"


def request(path, method="GET"):
    with urlopen(Request(BASE + path, method=method), timeout=5) as response:
        return response.read()


with tempfile.TemporaryDirectory() as folder:
    root = Path(folder)
    (root / "tinytuya.py").write_text("""
import json
from pathlib import Path

class Device:
    def __init__(self, device, ip, key, version):
        self.path = Path(__file__).parent / device

    def set_socketPersistent(self, enabled): pass
    def close(self): pass

    def status(self):
        if self.path.exists():
            return {"dps": json.loads(self.path.read_text())}
        return {"dps": {"20": False, "21": "white", "22": 500, "24": "000003e803e8"}}

    def set_multiple_values(self, data):
        state = self.status()["dps"]
        state.update({str(k): v for k, v in data.items()})
        self.path.write_text(json.dumps(state))
        return {}
""")
    env = dict(os.environ, PYTHONPATH=folder, PORT="18081", LISTEN_ADDRESS="127.0.0.1")
    for lamp in ("1", "2"):
        for field in ("ID", "KEY", "IP", "VERSION"):
            env[f"LAMP_{lamp}_{field}"] = lamp
    server = subprocess.Popen(["java", "Lamps"], env=env)
    try:
        for attempt in range(50):
            try:
                assert json.loads(request("/health")) == {"message": "ok"}
                break
            except OSError:
                if server.poll() is not None or attempt == 49:
                    raise
                time.sleep(0.1)
        assert b"Lamp controls" in request("/")
        for command in ["power/on", "rgb/0/255/0", "brightness/40", "saturation/75"]:
            request("/lamps/1/" + command, "PUT")
        assert json.loads(request("/lamps/1/status")) == {
            "lamp": 1, "on": True, "hue": 120, "brightness": 40, "saturation": 75}
        assert json.loads(request("/lamps/2/status"))["on"] is False
        request("/lamps/1/power/off", "PUT")
        assert json.loads(request("/lamps/1/status"))["on"] is False
        print("Image integration checks passed")
    finally:
        server.terminate()
        server.wait(timeout=10)
