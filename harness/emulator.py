"""Emulator and adb control via Windows interop."""
import json
import subprocess
import time

from . import config


class Adb:
    def __init__(self, serial: str):
        self.serial = serial

    def run(self, *args, timeout=30, input_text=None):
        cmd = [config.ADB, "-s", self.serial, *args]
        return subprocess.run(cmd, capture_output=True, text=True, timeout=timeout, input=input_text)

    def shell(self, command, timeout=30, input_text=None):
        return self.run("shell", command, timeout=timeout, input_text=input_text)

    def shell_out(self, command, timeout=30):
        return self.shell(command, timeout=timeout).stdout.strip()

    def read_json(self, remote_path):
        out = self.shell_out(f"cat {remote_path}")
        if not out:
            return None
        try:
            return json.loads(out)
        except json.JSONDecodeError:
            return None

    def install(self, apk_path):
        win_path = subprocess.run(
            ["wslpath", "-w", str(apk_path)], capture_output=True, text=True
        ).stdout.strip()
        r = self.run("install", "-r", win_path, timeout=240)
        ok = r.returncode == 0 and "Success" in r.stdout
        return ok, (r.stdout + r.stderr).strip()


def start_emulator(avd_name: str, port: int) -> subprocess.Popen:
    cmd = [
        config.EMULATOR,
        "-avd", avd_name,
        "-no-window", "-no-audio", "-no-boot-anim",
        "-gpu", "swiftshader_indirect", "-no-snapshot",
        "-port", str(port),
    ]
    log = open(f"/tmp/emu-{avd_name}.log", "w")
    return subprocess.Popen(cmd, stdout=log, stderr=subprocess.STDOUT)


def wait_for_boot(adb: Adb, timeout: int = 420) -> bool:
    deadline = time.time() + timeout
    while time.time() < deadline:
        try:
            if adb.shell_out("getprop sys.boot_completed", timeout=10) == "1":
                pm_ready = False
                settings_ready = False
                storage_ready = False
                for _ in range(60):
                    if not pm_ready:
                        pm_ready = adb.shell_out("pm path android", timeout=10).startswith("package:")
                    if not settings_ready:
                        settings_ready = adb.shell_out("settings get system screen_off_timeout", timeout=10).isdigit()
                    if not storage_ready:
                        storage_ready = "emulated" in adb.shell_out("sm list-volumes", timeout=10)
                    if pm_ready and settings_ready and storage_ready:
                        time.sleep(5)
                        return True
                    time.sleep(2)
                return True
        except subprocess.TimeoutExpired:
            pass
        time.sleep(5)
    return False


def stop_emulator(adb: Adb):
    try:
        adb.run("emu", "kill", timeout=10)
    except Exception:
        pass
