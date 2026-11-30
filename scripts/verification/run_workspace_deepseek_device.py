"""Real-model workspace/subagent acceptance using an existing device DeepSeek provider.

Only reads the source profile. Credentials stay in this host process: a loopback-only
forwarder injects authorization, and the isolated target receives a dummy proxy token.
No request/response bodies, authorization values or source preferences are saved.
Build build_workspace_isolation_host.py first.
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
import urllib.error
import urllib.parse
import urllib.request

TARGET = "app.androidrik.rikkahub.nativeverification.debug"
TEST = "app.androidrik.rikkahub.ui.pages.extensions.workspace.WorkspaceIsolationDeepSeekDeviceTest"


def preference_blobs(data, depth=0):
    if depth > 5:
        return

    def varint(index):
        value = shift = 0
        while True:
            byte = data[index]
            index += 1
            value |= (byte & 127) << shift
            if byte < 128:
                return value, index
            shift += 7
            if shift > 64:
                raise ValueError("invalid protobuf")

    index = 0
    try:
        while index < len(data):
            tag, index = varint(index)
            wire = tag & 7
            if wire == 2:
                length, index = varint(index)
                blob = data[index:index + length]
                index += length
                if len(blob) != length:
                    return
                yield blob
                yield from preference_blobs(blob, depth + 1)
            elif wire == 0:
                _, index = varint(index)
            elif wire in (1, 5):
                index += 8 if wire == 1 else 4
            else:
                return
    except (IndexError, ValueError):
        return


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--serial", required=True)
    parser.add_argument("--source-package", default="app.androidrik.rikkahub.debug")
    parser.add_argument("--model", default="deepseek-flash")
    parser.add_argument("--method")
    parser.add_argument("--output", default="build/workspace-deepseek-device")
    args = parser.parse_args()
    root = Path(__file__).resolve().parents[2]
    output = root / args.output
    output.mkdir(parents=True, exist_ok=True)
    assert args.source_package != TARGET

    def adb(*words, **kwargs):
        return subprocess.run(["adb", "-s", args.serial, *words], check=True, **kwargs)

    def selected_provider():
        source = adb("exec-out", "run-as", args.source_package, "cat", "files/datastore/settings.preferences_pb", capture_output=True).stdout
        for blob in preference_blobs(source):
            try:
                entries = json.loads(blob)
            except (ValueError, UnicodeError):
                continue
            if not isinstance(entries, list):
                continue
            for entry in entries:
                if not isinstance(entry, dict) or "baseUrl" not in entry or "models" not in entry:
                    continue
                if urllib.parse.urlparse(entry["baseUrl"]).hostname == "api.deepseek.com":
                    if any(model.get("modelId") == args.model for model in entry["models"]):
                        return entry
        raise RuntimeError("No official DeepSeek configuration with the requested model in the source profile")

    provider = selected_provider()
    assert provider.get("type") == "openai", "This harness preserves the configured OpenAI-compatible protocol"
    model = next(entry for entry in provider["models"] if entry.get("modelId") == args.model)
    keys = [entry["key"] for entry in provider.get("apiKeys", []) if entry.get("enabled", True) and entry.get("key")]
    if not keys:
        keys = provider.get("apiKey", "").replace(",", " ").split()
    assert keys, "Configured provider has no enabled credential"
    secret = keys[0]
    original_url = urllib.parse.urlparse(provider["baseUrl"])
    origin = urllib.parse.urlunparse((original_url.scheme, original_url.netloc, "", "", "", ""))
    requests = []
    lock = threading.Lock()

    class Forwarder(BaseHTTPRequestHandler):
        def log_message(self, *_):
            pass

        def do_POST(self):
            started = time.time()
            body = self.rfile.read(int(self.headers.get("Content-Length", "0")))
            payload = json.loads(body)
            record = {"startedAt": started, "model": payload.get("model"), "stream": payload.get("stream"),
                      "path": urllib.parse.urlparse(self.path).path, "messageCount": len(payload.get("messages", [])),
                      "hasParentPrivateContext": "PARENT_PRIVATE_" in json.dumps(payload.get("messages", [])),
                      "tools": [entry.get("function", {}).get("name", entry.get("name", entry.get("type")))
                                for entry in payload.get("tools", [])]}
            with lock:
                requests.append(record)
            # Forward to the configured origin only; never let a client choose a credential destination.
            assert self.path.startswith("/") and not self.path.startswith("//")
            headers = {key: value for key, value in self.headers.items()
                       if key.lower() not in ("host", "authorization", "accept-encoding", "connection", "content-length")}
            headers["Authorization"] = "Bearer " + secret
            headers["Accept-Encoding"] = "identity"
            request = urllib.request.Request(origin + self.path, data=body, headers=headers, method="POST")
            try:
                try:
                    upstream = urllib.request.urlopen(request, timeout=180)
                except urllib.error.HTTPError as error:
                    upstream = error
                with upstream:
                    record["status"] = upstream.code
                    self.send_response(upstream.code)
                    self.send_header("Content-Type", upstream.headers.get("Content-Type", "application/json"))
                    self.send_header("Connection", "close")
                    self.end_headers()
                    while chunk := upstream.read1(65536):
                        self.wfile.write(chunk)
                        self.wfile.flush()
            except (OSError, TimeoutError):
                record["transportError"] = True
            finally:
                record["finishedAt"] = time.time()
                self.close_connection = True

    server = ThreadingHTTPServer(("127.0.0.1", 0), Forwarder)
    port = server.server_address[1]
    safe_provider = copy.deepcopy(provider)
    safe_provider.update(baseUrl=f"http://127.0.0.1:{port}" + original_url.path, apiKey="local-acceptance-proxy", apiKeys=[], models=[model])
    # Official configuration should not carry extra secret-bearing customizations into a fixture.
    assert not provider.get("customHeaders") and not model.get("customHeaders"), "Review custom headers before forwarding"
    config = json.dumps({"provider": safe_provider, "modelId": model["id"]}).encode()
    metadata = json.loads((root / "app/build/outputs/apk/debug/output-metadata.json").read_text())
    assert metadata["applicationId"] == TARGET, "Refusing to install a non-isolated APK"
    apk = root / "app/build/outputs/apk/debug/app-arm64-v8a-debug.apk"
    adb("install", "-r", str(apk))
    adb("reverse", f"tcp:{port}", f"tcp:{port}")
    threading.Thread(target=server.serve_forever, daemon=True).start()
    report = {"sourcePackage": args.source_package, "testPackage": TARGET,
              "provider": "DeepSeek", "origin": original_url.hostname, "model": model["modelId"],
              "protocol": "responses" if provider.get("useResponseApi") else "chat-completions",
              "apk_sha256": hashlib.sha256(apk.read_bytes()).hexdigest()}
    try:
        adb("shell", "run-as", TARGET, "sh", "-c",
            "'umask 077; cat > files/isolation-model-provider.json'", input=config, capture_output=True)
        selector = TEST + ("#" + args.method if args.method else "")
        print(json.dumps({key: value for key, value in report.items() if key != "apk_sha256"}), flush=True)
        with (output / "instrumentation.log").open("wb") as log:
            adb("shell", "am", "instrument", "-w", "-r", "-e", "class", selector,
                TARGET + "/androidx.test.runner.AndroidJUnitRunner", stdout=log, stderr=subprocess.STDOUT, timeout=660)
        result = (output / "instrumentation.log").read_text(encoding="utf-8", errors="replace")
        report["passed"] = "OK (" in result and "FAILURES" not in result and "Process crashed" not in result
        for name in ("deepseek-isolation-blocking.json", "deepseek-isolation-background.json",
                     "deepseek-isolation-blocking-trace.json", "deepseek-isolation-background-trace.json"):
            copy_result = subprocess.run(["adb", "-s", args.serial, "exec-out", "run-as", TARGET, "cat", "files/" + name], capture_output=True)
            if copy_result.returncode == 0:
                (output / name).write_bytes(copy_result.stdout)
        print("PASS" if report["passed"] else "FAIL; inspect instrumentation.log", flush=True)
    finally:
        adb("shell", "am", "force-stop", TARGET, capture_output=True)
        adb("shell", "run-as", TARGET, "rm", "-f", "files/isolation-model-provider.json", capture_output=True)
        adb("reverse", "--remove", f"tcp:{port}", capture_output=True)
        server.shutdown()
        server.server_close()
        report["sourceProviderUnchanged"] = selected_provider() == provider
        report["requests"] = requests
        child_requests = [entry for entry in requests if set(entry["tools"]) == {"workspace_read_file", "workspace_shell"}]
        report["childRequestCount"] = len(child_requests)
        report["childContextIsolated"] = bool(child_requests) and all(not entry["hasParentPrivateContext"] for entry in child_requests)
        (output / "summary.json").write_text(json.dumps(report, indent=2), encoding="utf-8")
    assert report.get("passed"), "Real-model device acceptance failed"
    assert report["sourceProviderUnchanged"], "Source provider changed during acceptance"
    assert report["childContextIsolated"], "Parent-only context appeared in a child request"


if __name__ == "__main__":
    main()
