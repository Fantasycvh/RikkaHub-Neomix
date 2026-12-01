"""G02 full-app device acceptance with fixture IO or two existing real providers.

Credentials stay in the host forwarder's memory. The disposable app receives fresh
provider objects with dummy tokens; source profile is read-only and hash checked.
"""
import argparse
import hashlib
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
from pathlib import Path
import re
import subprocess
import threading
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid

from run_companion_v01_v05_device import (
    TARGET, RUNNER, adb_run, read_source_settings, load_providers_from_settings,
    find_provider_and_models, install_isolated_apk, push_file, pull_dir_files,
)

TEST = "app.androidrik.rikkahub.ui.pages.chat.GroupChatParametersDeviceTest"


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--serial", required=True)
    parser.add_argument("--live", action="store_true")
    parser.add_argument("--skip-install", action="store_true")
    parser.add_argument("--source-package", default="app.androidrik.rikkahub.debug")
    args = parser.parse_args()
    assert args.source_package != TARGET
    root = Path(__file__).resolve().parents[2]
    mode = "live" if args.live else "fixture"
    output = root / "build/group-chat-g02" / mode
    output.mkdir(parents=True, exist_ok=True)
    original = read_source_settings(args.serial, args.source_package)
    routes = {}
    if args.live:
        sources = load_providers_from_settings(original)
        first = find_provider_and_models(sources, "api.deepseek.com", ["deepseek-flash"])
        second = find_provider_and_models(sources, "api.siliconflow.cn", ["zai-org/GLM-5.3-Flash", "deepseek-ai/DeepSeek-V4.1-Flash", "Pro/deepseek-ai/DeepSeek-V3.2"])
        if second[0] is None:
            second = find_provider_and_models(sources, "api.rinko.ai", ["gemini-3.7-flash", "deepseek-v4.1-flash"])
        assert first[0] and second[0], "Two compatible source providers not available"
        for tag, (provider, secret, models) in zip(("a", "b"), (first, second)):
            parsed = urllib.parse.urlparse(provider["baseUrl"])
            routes[tag] = {"origin": urllib.parse.urlunparse((parsed.scheme, parsed.netloc, "", "", "", "")),
                           "path": parsed.path, "secret": secret, "model": models[0]["modelId"], "host": parsed.hostname}
    records = []
    lock = threading.Lock()
    release = threading.Event()

    class Forwarder(BaseHTTPRequestHandler):
        def log_message(self, *_):
            pass

        def do_GET(self):
            if self.path == "/control/release":
                release.set()
                self.send_response(200)
                self.end_headers()
                self.wfile.write(b"ok")
            else:
                self.send_error(404)

        def do_POST(self):
            body = self.rfile.read(int(self.headers.get("Content-Length", "0")))
            payload = json.loads(body)
            messages = payload.get("messages", [])
            system = json.dumps([m for m in messages if m.get("role") in ("system", "developer")], ensure_ascii=False)
            serialized = json.dumps(messages, ensure_ascii=False)
            is_group = "shared group chat" in system
            user_text = "\n".join(json.dumps(m.get("content", ""), ensure_ascii=False) for m in messages if m.get("role") == "user")
            markers = re.findall(r"G02_[A-Z_]+", user_text)
            marker = markers[-1] if markers else "NONE"
            speaker = "A" if "G02_PERSONA_A" in system else "B" if "G02_PERSONA_B" in system else "UNKNOWN"
            record = {"model": payload.get("model"), "stream": bool(payload.get("stream")), "marker": marker,
                      "speaker": speaker, "group": is_group, "hasTools": bool(payload.get("tools")),
                      "hasPrivateCanary": "G02_PRIVATE_CANARY" in serialized,
                      "reasoningEffort": payload.get("reasoning_effort"), "thinking": payload.get("thinking")}
            with lock:
                records.append(record)
            try:
                if is_group and (record["hasTools"] or record["hasPrivateCanary"] or speaker == "UNKNOWN"):
                    record["status"] = 409
                    self.send_error(409, "G02 isolation invariant failed")
                    return
                tag = self.path.split("/")[1]
                if tag == "fail":
                    record["status"] = 503
                    self.send_error(503, "Injected G02 primary failure")
                elif args.live:
                    route = routes[tag]
                    request = urllib.request.Request(route["origin"] + self.path[len(tag) + 1:], data=body,
                        headers={"Authorization": "Bearer " + route["secret"], "Content-Type": "application/json", "Accept-Encoding": "identity"}, method="POST")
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
                else:
                    record["status"] = 200
                    text = ("ALPHA" if speaker == "A" else "BETA") + (" queued-done" if marker == "G02_QUEUED" else " done")
                    if payload.get("stream"):
                        self.send_response(200)
                        self.send_header("Content-Type", "text/event-stream")
                        self.send_header("Connection", "close")
                        self.end_headers()
                        response_id = "g02-" + str(uuid.uuid4())

                        def chunk(delta, finish=None):
                            event = {"id": response_id, "object": "chat.completion.chunk", "model": payload["model"],
                                     "choices": [{"index": 0, "delta": delta, "finish_reason": finish}]}
                            self.wfile.write(("data: " + json.dumps(event) + "\n\n").encode())
                            self.wfile.flush()
                        if marker == "G02_HOLD":
                            release.clear()
                            chunk({"role": "assistant", "content": "ALPHA holding"})
                            release.wait(30)
                        chunk({"role": "assistant", "content": text})
                        chunk({}, "stop")
                        self.wfile.write(b"data: [DONE]\n\n")
                        self.wfile.flush()
                    else:
                        response = json.dumps({"id": "g02-" + str(uuid.uuid4()), "object": "chat.completion", "model": payload["model"],
                            "choices": [{"index": 0, "message": {"role": "assistant", "content": text}, "finish_reason": "stop"}],
                            "usage": {"prompt_tokens": 20, "completion_tokens": 5, "total_tokens": 25}}).encode()
                        self.send_response(200)
                        self.send_header("Content-Type", "application/json")
                        self.send_header("Content-Length", str(len(response)))
                        self.end_headers()
                        self.wfile.write(response)
            except (OSError, TimeoutError):
                record["connectionClosed"] = True
            finally:
                self.close_connection = True
                with lock:
                    progress = [dict(item) for item in records]
                (output / "requests-in-progress.json").write_text(json.dumps(progress, ensure_ascii=False, indent=2), encoding="utf-8")

    server = ThreadingHTTPServer(("127.0.0.1", 0), Forwarder)
    server.daemon_threads = True
    port = server.server_port
    threading.Thread(target=server.serve_forever, daemon=True).start()
    providers = []
    for index, tag in enumerate(("a", "b", "fail")):
        route = routes.get(tag, {})
        model = {"id": str(uuid.uuid4()), "modelId": route.get("model", f"g02-{tag}"), "displayName": f"G02模型{tag.upper()}",
                 "type": "CHAT", "abilities": ["REASONING"], "contextLength": 32000 * (index + 1)}
        if not args.live and tag == "a":
            model["reasoningOverride"] = {"presets": [{"id": "g02-focus", "name": "G02专注", "level": "high", "effort": "g02-focus-effort", "budgetTokens": 3210}]}
        providers.append({"type": "openai", "id": str(uuid.uuid4()), "name": f"G02提供商{tag.upper()}",
                          "baseUrl": f"http://127.0.0.1:{port}/{tag}" + route.get("path", "/v1"), "apiKey": "g02-proxy-only", "models": [model]})
    try:
        if not args.skip_install:
            install_isolated_apk(root, args.serial, False)
        adb_run(args.serial, "reverse", f"tcp:{port}", f"tcp:{port}")
        push_file(args.serial, "g02-config.json", json.dumps({"live": args.live, "providers": providers, "controlUrl": f"http://127.0.0.1:{port}/control"}).encode())
        for method in ("verifyOverridesUiRequestsQueueAndRetry", "coldRestartPreservesScopedConfiguration"):
            if method.startswith("cold"):
                adb_run(args.serial, "shell", "am", "force-stop", TARGET)
            log = output / f"{method}.log"
            with log.open("wb") as destination:
                adb_run(args.serial, "shell", "am", "instrument", "-w", "-r", "-e", "class", f"{TEST}#{method}", RUNNER,
                        stdout=destination, stderr=subprocess.STDOUT, timeout=400)
            content = log.read_text(encoding="utf-8", errors="replace")
            for route in routes.values():
                content = content.replace(route["secret"], "[REDACTED]")
            log.write_text(content, encoding="utf-8")
            assert "OK (1 test)" in content, f"G02 {method} failed; inspect {log}"
        pull_dir_files(args.serial, f"group-g02-{mode}", output, ["events.json", "conversation.json", "passed", "restart-passed", "parameter-editor.png", "cold-restart.png"])
        expected_b = providers[1]["models"][0]["modelId"]
        expected_a = providers[0]["models"][0]["modelId"]
        assert any(r["marker"] == "G02_GLOBAL_CHECK" and r["model"] == expected_b and r.get("status") == 200 for r in records)
        assert any(r["marker"] == "G02_INHERIT_CHECK" and r["model"] == expected_a and r.get("status") == 200 for r in records)
        assert any(r["speaker"] == "B" and not r["stream"] and r["model"] == expected_b and r.get("status") == 200 for r in records)
        assert all(not r["hasTools"] and not r["hasPrivateCanary"] and r["speaker"] != "UNKNOWN" for r in records if r["group"])
        if not args.live:
            assert any(r["marker"] == "G02_PRESET_CHECK" and r["reasoningEffort"] == "g02-focus-effort" for r in records)
            assert any(r["marker"] == "G02_PRIVATE_CHECK" and not r["group"] and r["model"] == expected_a for r in records)
            queued = [r for r in records if r["marker"] == "G02_QUEUED"]
            assert any(r["model"] == expected_a and r["reasoningEffort"] == "high" for r in queued)
            assert any(r["model"] == expected_b and r["reasoningEffort"] == "low" for r in queued)
            assert any(r.get("status") == 503 for r in records)
            assert not any(r["marker"] == "G02_MISSING_MODEL" for r in records)
        assert read_source_settings(args.serial, args.source_package) == original, "Source settings changed during verification"
        print(f"PASS G02 {mode}: {len(records)} captured requests; source profile unchanged", flush=True)
    finally:
        release.set()
        server.shutdown()
        pull_dir_files(args.serial, f"group-g02-{mode}", output, ["events.json", "passed", "failure.png", "failure-conversation.json", "parameter-editor.png", "cold-restart.png"])
        (output / "requests.json").write_text(json.dumps(records, ensure_ascii=False, indent=2), encoding="utf-8")
        (output / "source-profile.json").write_text(json.dumps({"beforeSha256": hashlib.sha256(original).hexdigest(),
            "afterSha256": hashlib.sha256(read_source_settings(args.serial, args.source_package)).hexdigest()}), encoding="utf-8")
        adb_run(args.serial, "shell", "run-as", TARGET, "rm", "-f", "files/g02-config.json", check=False, capture_output=True)
        adb_run(args.serial, "reverse", "--remove", f"tcp:{port}", check=False, capture_output=True)


if __name__ == "__main__":
    main()
