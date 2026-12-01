"""Full Android group-chat UI acceptance, with a deterministic fixture or an existing official DeepSeek account.

The source profile is read only. Real credentials remain in memory in a loopback-only
forwarder; the isolated app receives a dummy token. Only synthetic acceptance dialogues
and request metadata are retained. Build build_group_chat_host.py first.
"""
import argparse
import copy
import hashlib
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
from pathlib import Path
import subprocess
import threading
import time
import uuid
import urllib.error
import urllib.parse
import urllib.request

TARGET = "app.androidrik.rikkahub.nativeverification.debug"
TEST = "app.androidrik.rikkahub.ui.pages.chat.GroupChatDeviceAcceptanceTest"


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--serial", required=True)
    parser.add_argument("--fixture", action="store_true")
    parser.add_argument("--no-streaming", action="store_true", help="Use ADB push install for devices rejecting streamed installs")
    parser.add_argument("--source-package", default="app.androidrik.rikkahub.debug")
    parser.add_argument("--output", help="Evidence root; defaults to build/group-chat/<serial>")
    args = parser.parse_args()
    root = Path(__file__).resolve().parents[2]
    mode = "fixture" if args.fixture else "live"
    output = root / (args.output or f"build/group-chat/{args.serial}") / mode
    output.mkdir(parents=True, exist_ok=True)
    assert args.source_package != TARGET

    def adb(*words, **kwargs):
        return subprocess.run(["adb", "-s", args.serial, *words], check=True, **kwargs)

    def source():
        return adb("exec-out", "run-as", args.source_package, "cat", "files/datastore/settings.preferences_pb", capture_output=True).stdout

    original_settings = None
    if args.fixture:
        # Device/UI acceptance must also work on a fresh phone without a user profile or API key.
        provider = {"type": "openai", "id": str(uuid.uuid4()), "name": "Local group acceptance",
                    "baseUrl": "http://127.0.0.1", "apiKey": "fixture-only",
                    "models": [{"id": str(uuid.uuid4()), "modelId": "group-fixture", "abilities": ["TOOL"]}]}
    else:
        from run_workspace_deepseek_device import preference_blobs
        original_settings = source()
        provider = None
        for blob in preference_blobs(original_settings):
            try:
                entries = json.loads(blob)
            except (ValueError, UnicodeError):
                continue
            if isinstance(entries, list):
                for entry in entries:
                    if isinstance(entry, dict) and urllib.parse.urlparse(entry.get("baseUrl", "")).hostname == "api.deepseek.com":
                        if any(m.get("modelId") == "deepseek-flash" for m in entry.get("models", [])):
                            provider = entry
        assert provider is not None, "No existing official DeepSeek/deepseek-flash configuration"
    assert provider.get("type") == "openai"
    model = provider["models"][0] if args.fixture else next(m for m in provider["models"] if m.get("modelId") == "deepseek-flash")
    assert not provider.get("customHeaders") and not model.get("customHeaders"), "Custom headers require separate review"
    keys = [e["key"] for e in provider.get("apiKeys", []) if e.get("enabled", True) and e.get("key")]
    if not keys:
        keys = provider.get("apiKey", "").replace(",", " ").split()
    assert keys
    secret = keys[0]
    origin_url = urllib.parse.urlparse(provider["baseUrl"])
    origin = urllib.parse.urlunparse((origin_url.scheme, origin_url.netloc, "", "", "", ""))
    requests = []
    lock = threading.Lock()

    class Forwarder(BaseHTTPRequestHandler):
        def log_message(self, *_):
            pass

        def do_POST(self):
            body = self.rfile.read(int(self.headers.get("Content-Length", "0")))
            payload = json.loads(body)
            messages = payload.get("messages", payload.get("input", []))
            serialized = json.dumps(messages, ensure_ascii=False) + str(payload.get("instructions", ""))
            system = json.dumps([m for m in messages if m.get("role") in ("system", "developer")], ensure_ascii=False) + str(payload.get("instructions", ""))
            speaker = "A" if "ACCEPTANCE_A" in system else "B" if "ACCEPTANCE_B" in system else "UNKNOWN"
            record = {"startedAt": time.time(), "speaker": speaker, "model": payload.get("model"),
                      "stream": payload.get("stream", False), "path": urllib.parse.urlparse(self.path).path,
                      "messageCount": len(messages), "hasPrivateContext": "GROUP_PRIVATE_" in serialized,
                      "hasForeignQuote": "Quoted reply from another group participant" in serialized,
                      "hasTools": bool(payload.get("tools")), "hasSystemReminderOnForeignQuote": any(
                          "Quoted reply from another group participant" in json.dumps(m) and "<system-reminder>" in json.dumps(m) for m in messages)}
            with lock:
                requests.append(record)
            if record["hasPrivateContext"] or record["hasTools"] or speaker == "UNKNOWN":
                record["status"] = 409
                self.send_error(409, "Synthetic acceptance isolation failed before forwarding")
                return
            try:
                if args.fixture:
                    self.fixture(payload, serialized, speaker)
                    record["status"] = 200
                else:
                    assert self.path.startswith("/") and not self.path.startswith("//")
                    headers = {k: v for k, v in self.headers.items() if k.lower() not in
                               ("host", "authorization", "accept-encoding", "connection", "content-length")}
                    headers.update(Authorization="Bearer " + secret, **{"Accept-Encoding": "identity"})
                    request = urllib.request.Request(origin + self.path, data=body, headers=headers, method="POST")
                    try:
                        upstream = urllib.request.urlopen(request, timeout=120)
                    except urllib.error.HTTPError as error:
                        upstream = error
                    with upstream:
                        record["status"] = upstream.code
                        self.send_response(upstream.code)
                        self.send_header("Content-Type", upstream.headers.get("Content-Type", "application/json"))
                        self.send_header("Connection", "close")
                        self.end_headers()
                        while chunk := upstream.read1(16384):
                            self.wfile.write(chunk)
                            self.wfile.flush()
            except (OSError, TimeoutError):
                record["connectionClosed"] = True
            finally:
                record["finishedAt"] = time.time()
                self.close_connection = True

        def fixture(self, payload, serialized, speaker):
            text = "ALPHA 建议周六一起读书，每人分享一页。" if speaker == "A" else "BETA ALPHA的建议很好，可以轮流主持。"
            if speaker == "B" and "BOUNDARY_PROBE" in serialized:
                time.sleep(3)
            if payload.get("stream"):
                self.send_response(200)
                self.send_header("Content-Type", "text/event-stream")
                self.send_header("Connection", "close")
                self.end_headers()
                if "STOP_PROBE：" in serialized:
                    pieces = ["ALPHA "] + [str(i) + "\n" for i in range(1, 80)]
                else:
                    pieces = [text]
                for piece in pieces:
                    chunk = {"id": "fixture", "model": payload.get("model"), "choices": [{"index": 0, "delta": {"content": piece}}]}
                    self.wfile.write(("data: " + json.dumps(chunk) + "\n\n").encode())
                    self.wfile.flush()
                    if len(pieces) > 1:
                        time.sleep(.06)
                final = {"id": "fixture", "model": payload.get("model"), "choices": [{"index": 0, "delta": {}, "finish_reason": "stop"}]}
                self.wfile.write(("data: " + json.dumps(final) + "\n\ndata: [DONE]\n\n").encode())
                self.wfile.flush()
            else:
                result = {"id": "fixture", "model": payload.get("model"), "choices": [{"index": 0,
                          "message": {"role": "assistant", "content": text}, "finish_reason": "stop"}]}
                response = json.dumps(result).encode()
                self.send_response(200)
                self.send_header("Content-Type", "application/json")
                self.send_header("Content-Length", str(len(response)))
                self.end_headers()
                self.wfile.write(response)

    server = ThreadingHTTPServer(("127.0.0.1", 0), Forwarder)
    server.daemon_threads = True
    port = server.server_address[1]
    safe_provider = copy.deepcopy(provider)
    safe_provider.update(baseUrl=f"http://127.0.0.1:{port}" + origin_url.path, apiKey="local-acceptance-proxy", apiKeys=[], models=[model])
    if args.fixture:
        safe_provider["useResponseApi"] = False
    config = json.dumps({"provider": safe_provider, "live": not args.fixture}).encode()
    metadata = json.loads((root / "app/build/outputs/apk/debug/output-metadata.json").read_text())
    assert metadata["applicationId"] == TARGET, "Refusing a non-isolated APK"
    apk = root / "app/build/outputs/apk/debug/app-arm64-v8a-debug.apk"
    install_args = ["install"] + (["--no-streaming"] if args.no_streaming else [])
    adb(*install_args, "-r", str(apk))
    sdk = int(adb("shell", "getprop", "ro.build.version.sdk", capture_output=True, text=True).stdout.strip())
    if sdk >= 33:
        adb("shell", "pm", "grant", TARGET, "android.permission.POST_NOTIFICATIONS", capture_output=True)
    adb("reverse", f"tcp:{port}", f"tcp:{port}")
    threading.Thread(target=server.serve_forever, daemon=True).start()
    report = {"mode": mode, "serial": args.serial, "testPackage": TARGET,
              "installMode": "push" if args.no_streaming else "streamed",
              "sourcePackage": None if args.fixture else args.source_package, "sourceProfileAccessed": not args.fixture,
              "origin": "loopback fixture" if args.fixture else origin_url.hostname, "model": model["modelId"],
              "apkSha256": hashlib.sha256(apk.read_bytes()).hexdigest()}
    try:
        adb("shell", "run-as", TARGET, "sh", "-c", "'umask 077; mkdir -p files; cat > files/group-model-provider.json'", input=config, capture_output=True)
        print(json.dumps({k: v for k, v in report.items() if k != "apkSha256"}), flush=True)
        with (output / "instrumentation.log").open("wb") as log:
            adb("shell", "am", "instrument", "-w", "-r", "-e", "class", TEST + "#createPointOrderStopRetryAndExport",
                TARGET + "/androidx.test.runner.AndroidJUnitRunner", stdout=log, stderr=subprocess.STDOUT, timeout=600)
        result = (output / "instrumentation.log").read_text(encoding="utf-8", errors="replace")
        report["passed"] = "OK (" in result and "FAILURES" not in result and "Process crashed" not in result
        for name in ("events.json", "passed", "conversation.json", "ordered.png", "recreated.png", "final.png", "export.md", "export.html"):
            copied = subprocess.run(["adb", "-s", args.serial, "exec-out", "run-as", TARGET, "cat", f"files/group-chat-{mode}/{name}"], capture_output=True)
            if copied.returncode == 0:
                (output / name).write_bytes(copied.stdout)
    finally:
        adb("shell", "am", "force-stop", TARGET, capture_output=True)
        adb("shell", "run-as", TARGET, "rm", "-f", "files/group-model-provider.json", capture_output=True)
        adb("reverse", "--remove", f"tcp:{port}", capture_output=True)
        server.shutdown()
        server.server_close()
        report["sourceSettingsUnchanged"] = None if args.fixture else hashlib.sha256(source()).digest() == hashlib.sha256(original_settings).digest()
        report["requests"] = requests
        (output / "summary.json").write_text(json.dumps(report, indent=2), encoding="utf-8")
    print("PASS" if report.get("passed") else "FAIL; inspect instrumentation.log", flush=True)
    assert report.get("passed"), "Device acceptance failed"
    if not args.fixture:
        assert report["sourceSettingsUnchanged"], "Source settings changed"
    assert requests and all(not r["hasPrivateContext"] and not r["hasTools"] and not r["hasSystemReminderOnForeignQuote"] for r in requests)
    assert all(r.get("status") == 200 or r.get("connectionClosed") for r in requests)
    assert [r["speaker"] for r in requests[-2:]] == ["A", "A"], "Stop/continue must not dispatch Bob between Alice's requests"


if __name__ == "__main__":
    main()
