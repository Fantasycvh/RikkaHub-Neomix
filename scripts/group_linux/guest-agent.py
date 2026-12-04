"""One-command, bounded stdio protocol for a disposable guest. Never mounts host files."""
import base64
import json
import os
import re
import signal
import subprocess
import sys
import threading


def execute(req):
    request_id = req["id"]
    command = req["command"]
    seconds = req["timeoutSeconds"]
    data = base64.b64decode(req["stdinBase64"], validate=True)
    assert re.fullmatch(r"[a-f0-9]{32}", request_id)
    assert isinstance(command, str) and 0 < len(command.encode()) <= 8192 and "\0" not in command
    assert isinstance(seconds, int) and 1 <= seconds <= 120 and len(data) <= 256 * 1024
    env = {"PATH": "/usr/sbin:/usr/bin:/sbin:/bin", "HOME": "/workspace", "TMPDIR": "/tmp", "LANG": "C.UTF-8"}
    process = subprocess.Popen(["/bin/sh", "-c", command], cwd="/workspace", env=env,
                               stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.PIPE, start_new_session=True)
    truncated = [False]
    buffers = [bytearray(), bytearray()]

    def collect(stream, index, limit):
        while True:
            chunk = stream.read(4096)
            if not chunk:
                break
            accepted = chunk[:max(0, limit - len(buffers[index]))]
            buffers[index].extend(accepted)
            if len(accepted) != len(chunk):
                truncated[0] = True

    def write_stdin():
        try:
            process.stdin.write(data)
            process.stdin.close()
        except (BrokenPipeError, OSError):
            pass

    workers = [threading.Thread(target=collect, args=(process.stdout, 0, 65536), daemon=True),
               threading.Thread(target=collect, args=(process.stderr, 1, 16384), daemon=True),
               threading.Thread(target=write_stdin, daemon=True)]
    for worker in workers:
        worker.start()
    timed_out = False
    try:
        process.wait(timeout=seconds)
    except subprocess.TimeoutExpired:
        timed_out = True
    finally:
        try:
            os.killpg(process.pid, signal.SIGKILL)
        except ProcessLookupError:
            pass
    for worker in workers:
        worker.join(0.5)
    if any(worker.is_alive() for worker in workers[:2]):
        truncated[0] = True
    return {"id": request_id, "exitCode": -1 if timed_out else process.returncode,
            "stdoutBase64": base64.b64encode(buffers[0]).decode("ascii"),
            "stderrBase64": base64.b64encode(buffers[1]).decode("ascii"),
            "truncated": truncated[0], "timedOut": timed_out}


print("RKLX_READY_1", flush=True)
line = sys.stdin.buffer.readline(400_001)
try:
    assert len(line) <= 400_000 and line.endswith(b"\n")
    result = execute(json.loads(line))
    print("RKLX_RESULT_1:" + json.dumps(result, separators=(",", ":"), ensure_ascii=True), flush=True)
except Exception as error:
    print("RKLX_ERROR_1:" + type(error).__name__, flush=True)
# Do not accept a second command in the same guest; the host destroys this sandbox after its result.
threading.Event().wait()
