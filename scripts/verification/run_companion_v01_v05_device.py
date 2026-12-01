"""Real-device runner for design-companion-next-steps.md verification items V01-V05.

- Target package is strictly `app.androidrik.rikkahub.nativeverification.debug`.
- Source profile (`app.androidrik.rikkahub.debug`) is read-only for V01/V03 live runs;
  real API keys stay in memory inside the loopback-only host forwarder and are never
  written to the isolated app. Source settings SHA256 is verified unchanged after runs.
"""
import argparse
import copy
import hashlib
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
from pathlib import Path
import subprocess
import sys
import threading
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid

TARGET = "app.androidrik.rikkahub.nativeverification.debug"
TEST = "app.androidrik.rikkahub.ui.pages.chat.CompanionNextStepsVerificationTest"
RUNNER = f"{TARGET}/androidx.test.runner.AndroidJUnitRunner"


def adb_run(serial, *words, check=True, **kwargs):
    return subprocess.run(["adb", "-s", serial, *words], check=check, **kwargs)


def read_source_settings(serial, source_package):
    return adb_run(
        serial, "exec-out", "run-as", source_package,
        "cat", "files/datastore/settings.preferences_pb",
        capture_output=True,
    ).stdout


def load_providers_from_settings(raw_bytes):
    sys.path.insert(0, str(Path(__file__).resolve().parent))
    from run_workspace_deepseek_device import preference_blobs
    providers = []
    for blob in preference_blobs(raw_bytes):
        if not isinstance(blob, (bytes, bytearray)) or not blob.startswith(b"["):
            continue
        try:
            entries = json.loads(blob)
        except (ValueError, UnicodeError):
            continue
        if isinstance(entries, list):
            for entry in entries:
                if isinstance(entry, dict) and "models" in entry:
                    providers.append(entry)
    return providers


def extract_key(provider):
    keys = [e["key"] for e in provider.get("apiKeys", []) if e.get("enabled", True) and e.get("key")]
    if not keys:
        keys = provider.get("apiKey", "").replace(",", " ").split()
    return keys[0] if keys else None


def find_provider_and_models(providers, hostname, wanted_models):
    for p in providers:
        if not p.get("enabled", True) or p.get("type") != "openai":
            continue
        if urllib.parse.urlparse(p.get("baseUrl", "")).hostname != hostname:
            continue
        if p.get("customHeaders"):
            continue
        key = extract_key(p)
        if not key:
            continue
        picked = []
        for mid in wanted_models:
            m = next((x for x in p.get("models", []) if x.get("modelId") == mid and not x.get("customHeaders")), None)
            if m is not None:
                picked.append(copy.deepcopy(m))
        if picked:
            return copy.deepcopy(p), key, picked
    return None, None, []


def install_isolated_apk(root, serial, no_streaming):
    metadata = json.loads((root / "app/build/outputs/apk/debug/output-metadata.json").read_text(encoding="utf-8"))
    assert metadata["applicationId"] == TARGET, f"Refusing non-isolated APK: {metadata['applicationId']}"
    apk = root / "app/build/outputs/apk/debug/app-arm64-v8a-debug.apk"
    install_args = ["install"] + (["--no-streaming"] if no_streaming else []) + ["-r", str(apk)]
    adb_run(serial, *install_args)
    sdk = int(adb_run(serial, "shell", "getprop", "ro.build.version.sdk", capture_output=True, text=True).stdout.strip())
    if sdk >= 33:
        adb_run(serial, "shell", "pm", "grant", TARGET, "android.permission.POST_NOTIFICATIONS", check=False, capture_output=True)
    return hashlib.sha256(apk.read_bytes()).hexdigest()


def run_instrument(serial, method, log_path, timeout=600, extra_args=None):
    cmd = ["shell", "am", "instrument", "-w", "-r", "-e", "class", f"{TEST}#{method}"]
    if extra_args:
        for k, v in extra_args.items():
            cmd.extend(["-e", k, str(v)])
    cmd.append(RUNNER)
    with log_path.open("wb") as log:
        adb_run(serial, *cmd, stdout=log, stderr=subprocess.STDOUT, timeout=timeout)
    text = log_path.read_text(encoding="utf-8", errors="replace")
    ok = "OK (" in text and "FAILURES" not in text and "Process crashed" not in text
    return ok, text


def pull_dir_files(serial, remote_dir, local_dir, filenames):
    local_dir.mkdir(parents=True, exist_ok=True)
    pulled = []
    for name in filenames:
        res = adb_run(serial, "exec-out", "run-as", TARGET, "cat", f"files/{remote_dir}/{name}", check=False, capture_output=True)
        if res.returncode == 0 and res.stdout and not res.stdout.startswith(b"cat: "):
            (local_dir / name).write_bytes(res.stdout)
            pulled.append(name)
    return pulled


def push_file(serial, remote_rel, data_bytes):
    adb_run(serial, "shell", "run-as", TARGET, "sh", "-c", f"'umask 077; mkdir -p files; cat > files/{remote_rel}'",
            input=data_bytes, capture_output=True)


def run_v02(serial, out_root):
    out = out_root / "v02"
    out.mkdir(parents=True, exist_ok=True)
    print("[V02] Running PNG export, JSON/ZIP archive, Backup restore, and LAN sync...", flush=True)
    ok, _ = run_instrument(serial, "verifyV02GroupPngArchiveBackupAndLanSync", out / "instrumentation.log", timeout=360)
    pulled = pull_dir_files(serial, "v02", out, ["v02-export-p1.png", "events.json", "report.json", "passed"])
    print(f"[V02] {'PASS' if ok else 'FAIL'} pulled={pulled}", flush=True)
    return {"passed": ok, "pulled": pulled}


def run_v04(serial, out_root, doze_delay=35, grant_exact_alarm=False):
    out = out_root / "v04"
    out.mkdir(parents=True, exist_ok=True)
    print(f"[V04] Starting loopback fixture server (grant_exact_alarm={grant_exact_alarm})...", flush=True)
    if grant_exact_alarm:
        adb_run(serial, "shell", "cmd", "appops", "set", TARGET, "SCHEDULE_EXACT_ALARM", "allow", check=False, capture_output=True)
    adb_run(serial, "logcat", "-c", check=False, capture_output=True)
    requests_log = []
    lock = threading.Lock()

    class FixtureHandler(BaseHTTPRequestHandler):
        def log_message(self, *_):
            pass

        def do_POST(self):
            body = self.rfile.read(int(self.headers.get("Content-Length", "0")))
            received_at = int(time.time() * 1000)
            payload = json.loads(body)
            serialized = json.dumps(payload, ensure_ascii=False)
            with lock:
                requests_log.append({
                    "receivedAtMs": received_at,
                    "path": self.path,
                    "model": payload.get("model"),
                    "messageCount": len(payload.get("messages", [])),
                    "isCurrentDozeTask": "V04熄屏Doze跟进事项" in serialized,
                })
            result = {
                "id": f"v04-{len(requests_log)}",
                "object": "chat.completion",
                "created": int(time.time()),
                "model": payload.get("model", "v04-fixture"),
                "choices": [{
                    "index": 0,
                    "message": {"role": "assistant", "content": "熄屏唤醒跟进测试：这项待办进展如何？"},
                    "finish_reason": "stop",
                }],
                "usage": {"prompt_tokens": 50, "completion_tokens": 15, "total_tokens": 65},
            }
            raw = json.dumps(result).encode("utf-8")
            self.send_response(200)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(raw)))
            self.send_header("Connection", "close")
            self.end_headers()
            self.wfile.write(raw)

    server = ThreadingHTTPServer(("127.0.0.1", 0), FixtureHandler)
    server.daemon_threads = True
    port = server.server_address[1]
    threading.Thread(target=server.serve_forever, daemon=True).start()
    adb_run(serial, "reverse", f"tcp:{port}", f"tcp:{port}")
    try:
        provider = {
            "type": "openai",
            "id": str(uuid.uuid4()),
            "name": "V04 Doze Fixture",
            "baseUrl": f"http://127.0.0.1:{port}/v1",
            "apiKey": "v04-local",
            "useResponseApi": False,
            "models": [{"id": str(uuid.uuid4()), "modelId": "v04-fixture", "abilities": ["TOOL"]}],
        }
        push_file(serial, "v04-provider.json", json.dumps({"provider": provider, "dozeDelaySeconds": doze_delay}).encode("utf-8"))

        # Part 1: setup + expiry + quiet hours + concurrent dedup + arm Doze alarm
        ok1, _ = run_instrument(serial, "verifyV04SetupExpiryQuietAndDedup", out / "part1-instrumentation.log", timeout=180)
        pull_dir_files(serial, "v04", out, ["state.json", "setup-passed"])
        if not ok1:
            print("[V04] Part 1 FAILED", flush=True)
            return {"passed": False, "stage": "part1"}
        state = json.loads((out / "state.json").read_text(encoding="utf-8"))
        doze_scheduled_at = state["dozeScheduledAt"]
        with lock:
            requests_log.clear()

        # `am instrument` force-stops the target package on exit, which cancels/blocks alarms.
        # Launch the app once so RikkaHubApp.reconcileScheduledTasks() arms live alarms, then background it.
        adb_run(serial, "shell", "am", "start", "-W", "-n", f"{TARGET}/app.androidrik.rikkahub.RouteActivity", check=False, capture_output=True)
        time.sleep(3.5)
        adb_run(serial, "shell", "input", "keyevent", "KEYCODE_HOME", check=False, capture_output=True)
        time.sleep(1.5)

        # Dump alarms before Doze to verify quiet task is NOT scheduled 5s away
        alarms_before = adb_run(serial, "shell", "dumpsys", "alarm", capture_output=True, text=True, check=False).stdout
        (out / "alarms-before-doze.txt").write_text(
            "\n".join(line for line in alarms_before.splitlines() if TARGET in line or "SCHEDULED_TASK_ALARM" in line),
            encoding="utf-8",
        )

        # Put device to sleep & force Deep Doze!
        print(f"[V04] Entering screen-off Deep Doze; waiting for alarm (scheduled in ~{doze_delay}s)...", flush=True)
        adb_run(serial, "shell", "dumpsys", "battery", "unplug", check=False, capture_output=True)
        adb_run(serial, "shell", "input", "keyevent", "KEYCODE_SLEEP", check=False, capture_output=True)
        time.sleep(1.5)
        doze_out = adb_run(serial, "shell", "dumpsys", "deviceidle", "force-idle", capture_output=True, text=True, check=False).stdout
        idle_state = adb_run(serial, "shell", "dumpsys", "deviceidle", "get", "deep", capture_output=True, text=True, check=False).stdout.strip()
        print(f"[V04] deviceidle deep state={idle_state}", flush=True)

        # Wait up to doze_delay + 75s for Doze-woken HTTP request for the current doze task
        deadline = time.time() + doze_delay + 75
        woke_in_doze = False
        while time.time() < deadline:
            with lock:
                if any(r.get("isCurrentDozeTask") for r in requests_log):
                    woke_in_doze = True
                    break
            time.sleep(1.0)
        # Allow generation + Room save to finish before force-stop
        time.sleep(5.0)
        idle_state_after = adb_run(serial, "shell", "dumpsys", "deviceidle", "get", "deep", capture_output=True, text=True, check=False).stdout.strip()

        # Restore device power/Doze/screen state cleanly
        adb_run(serial, "shell", "dumpsys", "deviceidle", "unforce", check=False, capture_output=True)
        adb_run(serial, "shell", "dumpsys", "battery", "reset", check=False, capture_output=True)
        adb_run(serial, "shell", "input", "keyevent", "KEYCODE_WAKEUP", check=False, capture_output=True)
        adb_run(serial, "shell", "wm", "dismiss-keyguard", check=False, capture_output=True)

        # Real process kill (cold restart test)
        print(f"[V04] wokeInDoze={woke_in_doze} requests={len(requests_log)}; running force-stop for cold restart check...", flush=True)
        adb_run(serial, "shell", "am", "force-stop", TARGET, capture_output=True)
        time.sleep(1.5)

        ok2, _ = run_instrument(serial, "verifyV04VerifyAfterDozeAndColdRestart", out / "part2-instrumentation.log", timeout=180)
        pull_dir_files(serial, "v04", out, ["result.json", "passed"])
        logcat_out = adb_run(
            serial, "logcat", "-d", "-s", "ScheduledTaskAlarm", "ScheduledTaskExec", "ScheduledTaskRunner", "ScheduledTaskKeeper",
            capture_output=True, text=True, check=False,
        ).stdout
        (out / "logcat.txt").write_text(logcat_out, encoding="utf-8")

        summary = {
            "passed": ok1 and ok2 and woke_in_doze and len(requests_log) == 1,
            "grantExactAlarm": grant_exact_alarm,
            "part1Passed": ok1,
            "part2Passed": ok2,
            "wokeInDoze": woke_in_doze,
            "deviceIdleBefore": idle_state,
            "deviceIdleAfter": idle_state_after,
            "dozeScheduledAtMs": doze_scheduled_at,
            "requests": requests_log,
            "httpLatencyMs": (requests_log[0]["receivedAtMs"] - doze_scheduled_at) if requests_log else None,
        }
        (out / "summary.json").write_text(json.dumps(summary, indent=2, ensure_ascii=False), encoding="utf-8")
        print(f"[V04] {'PASS' if summary['passed'] else 'FAIL'} wokeInDoze={woke_in_doze} latencyMs={summary['httpLatencyMs']}", flush=True)
        return summary
    finally:
        if grant_exact_alarm:
            adb_run(serial, "shell", "cmd", "appops", "set", TARGET, "SCHEDULE_EXACT_ALARM", "default", check=False, capture_output=True)
        adb_run(serial, "shell", "dumpsys", "deviceidle", "unforce", check=False, capture_output=True)
        adb_run(serial, "shell", "dumpsys", "battery", "reset", check=False, capture_output=True)
        adb_run(serial, "shell", "run-as", TARGET, "rm", "-f", "files/v04-provider.json", check=False, capture_output=True)
        adb_run(serial, "reverse", "--remove", f"tcp:{port}", check=False, capture_output=True)
        server.shutdown()
        server.server_close()


def run_v05(serial, out_root):
    out = out_root / "v05"
    out.mkdir(parents=True, exist_ok=True)
    print("[V05] Running Star Map 360-node scale, gfxinfo, large font (1.5x/2.0x) and a11y checks...", flush=True)
    # Check TalkBack availability on device
    tb_pkgs = adb_run(serial, "shell", "pm", "list", "packages", "talkback", capture_output=True, text=True, check=False).stdout.strip()
    tb_suite = adb_run(serial, "shell", "pm", "list", "packages", "accessibility", capture_output=True, text=True, check=False).stdout.strip()
    enabled_a11y = adb_run(serial, "shell", "settings", "get", "secure", "enabled_accessibility_services", capture_output=True, text=True, check=False).stdout.strip()

    ok, _ = run_instrument(serial, "verifyV05StarMapA11yLargeFontAndScale", out / "instrumentation.log", timeout=360)
    pulled = pull_dir_files(serial, "v05", out, [
        "v05-scale-360.png", "v05-scale-filtered.png", "v05-font-1.5x.png", "v05-font-2.0x.png",
        "gfxinfo.txt", "metrics.json", "passed",
    ])
    summary = {
        "passed": ok,
        "pulled": pulled,
        "talkbackPackages": tb_pkgs,
        "accessibilityPackages": tb_suite,
        "enabledAccessibilityServices": enabled_a11y,
    }
    (out / "summary.json").write_text(json.dumps(summary, indent=2, ensure_ascii=False), encoding="utf-8")
    print(f"[V05] {'PASS' if ok else 'FAIL'} pulled={pulled}", flush=True)
    return summary


def run_v01(serial, out_root, source_package):
    out = out_root / "v01"
    out.mkdir(parents=True, exist_ok=True)
    print("[V01] Reading enabled real providers (read-only) for cross-provider & fallback verification...", flush=True)
    original_settings = read_source_settings(serial, source_package)
    providers = load_providers_from_settings(original_settings)

    prov_a, key_a, models_a = find_provider_and_models(providers, "api.deepseek.com", ["deepseek-flash"])
    assert prov_a is not None and models_a, "DeepSeek deepseek-flash provider not found on source package"

    prov_b, key_b, models_b = find_provider_and_models(
        providers, "api.siliconflow.cn",
        ["zai-org/GLM-5.3-Flash", "deepseek-ai/DeepSeek-V4.1-Flash", "Pro/deepseek-ai/DeepSeek-V3.2"],
    )
    if prov_b is None:
        prov_b, key_b, models_b = find_provider_and_models(providers, "api.rinko.ai", ["gemini-3.7-flash", "deepseek-v4.1-flash"])
    assert prov_b is not None and models_b, "Second real provider (SiliconFlow/Rinko) not found on source package"

    url_a = urllib.parse.urlparse(prov_a["baseUrl"])
    url_b = urllib.parse.urlparse(prov_b["baseUrl"])
    origin_a = urllib.parse.urlunparse((url_a.scheme, url_a.netloc, "", "", "", ""))
    origin_b = urllib.parse.urlunparse((url_b.scheme, url_b.netloc, "", "", "", ""))

    requests_log = []
    captured_reasoning = []
    lock = threading.Lock()

    class MultiUpstreamForwarder(BaseHTTPRequestHandler):
        def log_message(self, *_):
            pass

        def do_POST(self):
            body = self.rfile.read(int(self.headers.get("Content-Length", "0")))
            payload = json.loads(body)
            messages = payload.get("messages", payload.get("input", []))
            serialized = json.dumps(messages, ensure_ascii=False) + str(payload.get("instructions", ""))
            system = json.dumps([m for m in messages if m.get("role") in ("system", "developer")], ensure_ascii=False)
            speaker = "A" if "V01_SPEAKER_A" in system else "B" if "V01_SPEAKER_B" in system else "UNKNOWN"

            if self.path.startswith("/fail-primary/"):
                route = "fail-primary"
                upstream_origin, upstream_path, secret = None, None, None
            elif self.path.startswith("/provA/"):
                route = f"provA:{url_a.hostname}"
                upstream_origin = origin_a
                upstream_path = self.path[len("/provA"):]
                secret = key_a
            elif self.path.startswith("/provB/"):
                route = f"provB:{url_b.hostname}"
                upstream_origin = origin_b
                upstream_path = self.path[len("/provB"):]
                secret = key_b
            else:
                self.send_error(404, "Unknown route")
                return

            with lock:
                reasoning_leaked = any(
                    len(r) >= 12 and r[:24] in serialized
                    for r in captured_reasoning
                    if speaker == "B"
                )
            record = {
                "startedAt": time.time(),
                "route": route,
                "speaker": speaker,
                "model": payload.get("model"),
                "stream": payload.get("stream", False),
                "messageCount": len(messages),
                "hasPrivateCanary": "V01_PRIVATE_CANARY_" in serialized,
                "hasTools": bool(payload.get("tools")),
                "hasForeignQuote": "Quoted reply from another group participant" in serialized,
                "hasSystemReminderOnForeignQuote": any(
                    "Quoted reply from another group participant" in json.dumps(m) and "<system-reminder>" in json.dumps(m)
                    for m in messages
                ),
                "hasForeignReasoningLeak": reasoning_leaked,
                "hasReasoningContentFieldOnForeignUser": any(
                    m.get("role") == "user" and "reasoning_content" in m for m in messages
                ),
            }
            with lock:
                requests_log.append(record)

            if record["hasPrivateCanary"] or record["hasTools"] or record["hasForeignReasoningLeak"] or speaker == "UNKNOWN":
                record["status"] = 409
                self.send_error(409, "V01 isolation invariant failed before forwarding")
                return

            if route == "fail-primary":
                record["status"] = 503
                err_body = json.dumps({"error": {"message": "Injected V01 primary failure for fallback test", "type": "server_error"}}).encode("utf-8")
                self.send_response(503)
                self.send_header("Content-Type", "application/json")
                self.send_header("Content-Length", str(len(err_body)))
                self.send_header("Connection", "close")
                self.end_headers()
                self.wfile.write(err_body)
                record["finishedAt"] = time.time()
                return

            headers = {k: v for k, v in self.headers.items() if k.lower() not in
                       ("host", "authorization", "accept-encoding", "connection", "content-length")}
            headers.update(Authorization="Bearer " + secret, **{"Accept-Encoding": "identity"})
            req = urllib.request.Request(upstream_origin + upstream_path, data=body, headers=headers, method="POST")
            collected = bytearray()
            try:
                try:
                    upstream = urllib.request.urlopen(req, timeout=120)
                except urllib.error.HTTPError as err:
                    upstream = err
                with upstream:
                    record["status"] = upstream.code
                    self.send_response(upstream.code)
                    self.send_header("Content-Type", upstream.headers.get("Content-Type", "application/json"))
                    self.send_header("Connection", "close")
                    self.end_headers()
                    while chunk := upstream.read1(16384):
                        if len(collected) < 262144:
                            collected.extend(chunk)
                        self.wfile.write(chunk)
                        self.wfile.flush()
            except (OSError, TimeoutError):
                record["connectionClosed"] = True
            finally:
                record["finishedAt"] = time.time()
                self.close_connection = True
                if record.get("status", 200) >= 400 and collected:
                    record["errorSnippet"] = collected.decode("utf-8", errors="ignore")[:300]
                # Capture any reasoning_content emitted by A so later B requests are checked for leaks
                if speaker == "A" and collected:
                    txt = collected.decode("utf-8", errors="ignore")
                    pieces = []
                    for line in txt.splitlines():
                        if line.startswith("data: ") and line != "data: [DONE]":
                            try:
                                obj = json.loads(line[6:])
                                choices = obj.get("choices") or []
                                delta = choices[0].get("delta", {}) if choices else {}
                                rc = delta.get("reasoning_content")
                                if rc:
                                    pieces.append(rc)
                            except ValueError:
                                pass
                    if not pieces:
                        try:
                            obj = json.loads(txt)
                            rc = obj.get("choices", [{}])[0].get("message", {}).get("reasoning_content")
                            if rc:
                                pieces.append(rc)
                        except ValueError:
                            pass
                    joined = "".join(pieces).strip()
                    if joined:
                        record["capturedReasoningChars"] = len(joined)
                        with lock:
                            captured_reasoning.append(joined)

    server = ThreadingHTTPServer(("127.0.0.1", 0), MultiUpstreamForwarder)
    server.daemon_threads = True
    port = server.server_address[1]
    threading.Thread(target=server.serve_forever, daemon=True).start()
    adb_run(serial, "reverse", f"tcp:{port}", f"tcp:{port}")

    safe_a = copy.deepcopy(prov_a)
    safe_a.update(baseUrl=f"http://127.0.0.1:{port}/provA" + url_a.path, apiKey="v01-proxy-a", apiKeys=[], models=models_a)
    safe_b = copy.deepcopy(prov_b)
    safe_b.update(baseUrl=f"http://127.0.0.1:{port}/provB" + url_b.path, apiKey="v01-proxy-b", apiKeys=[], models=[models_b[0]])
    failing = {
        "type": "openai",
        "id": str(uuid.uuid4()),
        "name": "V01 Failing Primary",
        "baseUrl": f"http://127.0.0.1:{port}/fail-primary/v1",
        "apiKey": "v01-fail",
        "useResponseApi": False,
        "models": [{"id": str(uuid.uuid4()), "modelId": "v01-failing-primary"}],
    }
    try:
        push_file(serial, "v01-config.json", json.dumps({
            "providerA": safe_a, "providerB": safe_b, "failingProvider": failing,
        }).encode("utf-8"))
        ok, _ = run_instrument(serial, "verifyV01CrossProviderFallbackAndModelSwitch", out / "instrumentation.log", timeout=480)
        pulled = pull_dir_files(serial, "v01", out, ["events.json", "conversation.json", "passed"])
    finally:
        adb_run(serial, "shell", "am", "force-stop", TARGET, check=False, capture_output=True)
        adb_run(serial, "shell", "run-as", TARGET, "rm", "-f", "files/v01-config.json", check=False, capture_output=True)
        adb_run(serial, "reverse", "--remove", f"tcp:{port}", check=False, capture_output=True)
        server.shutdown()
        server.server_close()

    settings_unchanged = hashlib.sha256(read_source_settings(serial, source_package)).digest() == hashlib.sha256(original_settings).digest()
    invariants_ok = (
        bool(requests_log)
        and all(not r["hasPrivateCanary"] and not r["hasTools"] and not r["hasForeignReasoningLeak"] and not r["hasSystemReminderOnForeignQuote"] for r in requests_log)
        and any(r["route"] == "fail-primary" and r.get("status") == 503 for r in requests_log)
        and any(r["route"].startswith("provA:") and r.get("status") == 200 for r in requests_log)
        and any(r["route"].startswith("provB:") and r.get("status") == 200 for r in requests_log)
    )
    summary = {
        "passed": ok and settings_unchanged and invariants_ok,
        "instrumentPassed": ok,
        "settingsUnchanged": settings_unchanged,
        "invariantsOk": invariants_ok,
        "providerA": {"host": url_a.hostname, "models": [m["modelId"] for m in models_a]},
        "providerB": {"host": url_b.hostname, "models": [models_b[0]["modelId"]]},
        "pulled": pulled,
        "requests": requests_log,
    }
    (out / "summary.json").write_text(json.dumps(summary, indent=2, ensure_ascii=False), encoding="utf-8")
    print(f"[V01] {'PASS' if summary['passed'] else 'FAIL'} requests={len(requests_log)} invariants={invariants_ok}", flush=True)
    return summary


def run_v03(serial, out_root, source_package):
    out = out_root / "v03"
    out.mkdir(parents=True, exist_ok=True)
    print("[V03] Reading official DeepSeek provider (read-only) for real follow-up language loop...", flush=True)
    original_settings = read_source_settings(serial, source_package)
    providers = load_providers_from_settings(original_settings)
    prov, key, models = find_provider_and_models(providers, "api.deepseek.com", ["deepseek-flash"])
    assert prov is not None and models, "Official DeepSeek deepseek-flash not found"
    model = models[0]
    if "TOOL" not in model.get("abilities", []):
        model.setdefault("abilities", []).append("TOOL")
    url = urllib.parse.urlparse(prov["baseUrl"])
    origin = urllib.parse.urlunparse((url.scheme, url.netloc, "", "", "", ""))

    requests_log = []
    lock = threading.Lock()

    class V03Forwarder(BaseHTTPRequestHandler):
        def log_message(self, *_):
            pass

        def do_POST(self):
            body = self.rfile.read(int(self.headers.get("Content-Length", "0")))
            payload = json.loads(body)
            rec = {
                "startedAt": time.time(),
                "model": payload.get("model"),
                "messageCount": len(payload.get("messages", [])),
                "toolNames": [t.get("function", {}).get("name") for t in payload.get("tools", [])],
            }
            with lock:
                requests_log.append(rec)
            headers = {k: v for k, v in self.headers.items() if k.lower() not in
                       ("host", "authorization", "accept-encoding", "connection", "content-length")}
            headers.update(Authorization="Bearer " + key, **{"Accept-Encoding": "identity"})
            req = urllib.request.Request(origin + self.path, data=body, headers=headers, method="POST")
            collected = bytearray()
            try:
                try:
                    upstream = urllib.request.urlopen(req, timeout=120)
                except urllib.error.HTTPError as err:
                    upstream = err
                with upstream:
                    rec["status"] = upstream.code
                    self.send_response(upstream.code)
                    self.send_header("Content-Type", upstream.headers.get("Content-Type", "application/json"))
                    self.send_header("Connection", "close")
                    self.end_headers()
                    while chunk := upstream.read1(16384):
                        if len(collected) < 262144:
                            collected.extend(chunk)
                        self.wfile.write(chunk)
                        self.wfile.flush()
            except (OSError, TimeoutError):
                rec["connectionClosed"] = True
            finally:
                rec["finishedAt"] = time.time()
                self.close_connection = True
                try:
                    resp = json.loads(collected.decode("utf-8", errors="ignore"))
                    msg = resp.get("choices", [{}])[0].get("message", {})
                    tcs = msg.get("tool_calls") or []
                    rec["responseToolCalls"] = [
                        {"name": tc.get("function", {}).get("name"), "arguments": tc.get("function", {}).get("arguments")}
                        for tc in tcs
                    ]
                    rec["responseFinishReason"] = resp.get("choices", [{}])[0].get("finish_reason")
                except ValueError:
                    pass

    server = ThreadingHTTPServer(("127.0.0.1", 0), V03Forwarder)
    server.daemon_threads = True
    port = server.server_address[1]
    threading.Thread(target=server.serve_forever, daemon=True).start()
    adb_run(serial, "reverse", f"tcp:{port}", f"tcp:{port}")

    safe_prov = copy.deepcopy(prov)
    safe_prov.update(baseUrl=f"http://127.0.0.1:{port}" + url.path, apiKey="v03-proxy", apiKeys=[], models=[model])
    try:
        push_file(serial, "v03-provider.json", json.dumps({"provider": safe_prov}).encode("utf-8"))
        ok, _ = run_instrument(serial, "verifyV03FollowUpRealLanguageLoop", out / "instrumentation.log", timeout=480)
        pulled = pull_dir_files(serial, "v03", out, ["events.json", "conv1.json", "conv2.json", "passed"])
    finally:
        adb_run(serial, "shell", "am", "force-stop", TARGET, check=False, capture_output=True)
        adb_run(serial, "shell", "run-as", TARGET, "rm", "-f", "files/v03-provider.json", check=False, capture_output=True)
        adb_run(serial, "reverse", "--remove", f"tcp:{port}", check=False, capture_output=True)
        server.shutdown()
        server.server_close()

    settings_unchanged = hashlib.sha256(read_source_settings(serial, source_package)).digest() == hashlib.sha256(original_settings).digest()
    summary = {
        "passed": ok and settings_unchanged and all(r.get("status") == 200 for r in requests_log),
        "instrumentPassed": ok,
        "settingsUnchanged": settings_unchanged,
        "origin": url.hostname,
        "model": model["modelId"],
        "pulled": pulled,
        "requests": requests_log,
    }
    (out / "summary.json").write_text(json.dumps(summary, indent=2, ensure_ascii=False), encoding="utf-8")
    print(f"[V03] {'PASS' if summary['passed'] else 'FAIL'} requests={len(requests_log)}", flush=True)
    return summary


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--serial", required=True)
    parser.add_argument("--only", default="all", help="Comma-separated subset of v01,v02,v03,v04,v05 or all")
    parser.add_argument("--skip-install", action="store_true")
    parser.add_argument("--no-streaming", action="store_true")
    parser.add_argument("--source-package", default="app.androidrik.rikkahub.debug")
    parser.add_argument("--doze-delay", type=int, default=35)
    parser.add_argument("--grant-exact-alarm", action="store_true", help="Grant SCHEDULE_EXACT_ALARM to isolated target during V04")
    args = parser.parse_args()

    root = Path(__file__).resolve().parents[2]
    out_root = root / f"build/companion-v01-v05/{args.serial}"
    out_root.mkdir(parents=True, exist_ok=True)

    selected = ["v02", "v04", "v05", "v01", "v03"] if args.only == "all" else [x.strip().lower() for x in args.only.split(",")]
    apk_sha = None
    if not args.skip_install:
        apk_sha = install_isolated_apk(root, args.serial, args.no_streaming)
        print(f"Installed isolated APK sha256={apk_sha[:16]}...", flush=True)

    results = {"serial": args.serial, "apkSha256": apk_sha, "items": {}}
    for item in selected:
        if item == "v02":
            results["items"]["v02"] = run_v02(args.serial, out_root)
        elif item == "v04":
            results["items"]["v04"] = run_v04(args.serial, out_root, doze_delay=args.doze_delay, grant_exact_alarm=args.grant_exact_alarm)
        elif item == "v05":
            results["items"]["v05"] = run_v05(args.serial, out_root)
        elif item == "v01":
            results["items"]["v01"] = run_v01(args.serial, out_root, args.source_package)
        elif item == "v03":
            results["items"]["v03"] = run_v03(args.serial, out_root, args.source_package)
        else:
            raise SystemExit(f"Unknown item: {item}")

    (out_root / "run-summary.json").write_text(json.dumps(results, indent=2, ensure_ascii=False), encoding="utf-8")
    all_passed = all(v.get("passed") for v in results["items"].values())
    print("OVERALL:", "PASS" if all_passed else "FAIL", flush=True)
    if not all_passed:
        sys.exit(1)


if __name__ == "__main__":
    main()
