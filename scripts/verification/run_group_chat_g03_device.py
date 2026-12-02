"""G03 isolated device acceptance. Real provider secrets stay in host memory only."""
import argparse
import hashlib
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
from pathlib import Path
import re
import subprocess
import threading
import urllib.request
import urllib.error
import urllib.parse
import uuid
from run_companion_v01_v05_device import (TARGET, RUNNER, adb_run, read_source_settings,
    load_providers_from_settings, find_provider_and_models, install_isolated_apk, push_file, pull_dir_files)

TEST = "app.androidrik.rikkahub.ui.pages.chat.GroupChatCompressionDeviceTest"

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--serial", required=True)
    parser.add_argument("--live", action="store_true")
    parser.add_argument("--skip-install", action="store_true")
    args = parser.parse_args()
    root = Path(__file__).resolve().parents[2]
    mode = "live" if args.live else "fixture"
    output = root / "build/group-chat-g03" / mode
    output.mkdir(parents=True, exist_ok=True)
    original = read_source_settings(args.serial, "app.androidrik.rikkahub.debug")
    routes = {}
    if args.live:
        sources = load_providers_from_settings(original)
        first = find_provider_and_models(sources, "api.deepseek.com", ["deepseek-flash"])
        second = find_provider_and_models(sources, "api.siliconflow.cn", ["zai-org/GLM-5.3-Flash", "deepseek-ai/DeepSeek-V4.1-Flash", "Pro/deepseek-ai/DeepSeek-V3.2"])
        assert first[0] and second[0], "Two existing compatible providers required"
        for tag, (provider, secret, models) in zip(("a", "b"), (first, second)):
            parsed = urllib.parse.urlparse(provider["baseUrl"])
            routes[tag] = {"origin": urllib.parse.urlunparse((parsed.scheme, parsed.netloc, "", "", "", "")),
                "path": parsed.path, "secret": secret, "model": models[0]["modelId"]}
    records = []
    state = {"mode": "normal"}
    release = threading.Event()
    lock = threading.Lock()

    class Handler(BaseHTTPRequestHandler):
        def log_message(self, *_): pass
        def do_GET(self):
            command = self.path.rsplit("/", 1)[-1]
            if command == "release":
                release.set()
                state["mode"] = "normal"
            else:
                state["mode"] = command
                if command == "hold": release.clear()
            self.send_response(200); self.end_headers(); self.wfile.write(b"ok")
        def do_POST(self):
            body = self.rfile.read(int(self.headers.get("Content-Length", "0")))
            payload = json.loads(body)
            messages = payload.get("messages", [])
            text = json.dumps(messages, ensure_ascii=False)
            systems = json.dumps([m for m in messages if m.get("role") in ("system", "developer")], ensure_ascii=False)
            compression = "GROUP PUBLIC SUMMARY v1" in text
            speaker = "A" if "G03_PERSONA_A" in systems else "B" if "G03_PERSONA_B" in systems else "SUMMARY"
            record = {"model": payload.get("model"), "compression": compression, "speaker": speaker,
                "hasTools": bool(payload.get("tools")), "hasPrivate": "G03_SECRET" in text,
                "summaryInSystem": "rikka.group-summary.v1" in systems,
                "hasSummary": "rikka.group-summary.v1" in text,
                "between": "G03_BETWEEN" in text, "mode": state["mode"]}
            with lock: records.append(record)
            try:
                if record["hasPrivate"] and compression: raise AssertionError("Private content in compression input")
                if record["hasTools"] or record["summaryInSystem"]: raise AssertionError("Group request isolation failed")
                if args.live:
                    tag = self.path.split("/")[1]
                    route = routes[tag]
                    request = urllib.request.Request(route["origin"] + self.path[len(tag)+1:], data=body,
                        headers={"Authorization": "Bearer " + route["secret"], "Content-Type": "application/json", "Accept-Encoding": "identity"}, method="POST")
                    try: upstream = urllib.request.urlopen(request, timeout=120)
                    except urllib.error.HTTPError as error: upstream = error
                    with upstream:
                        record["status"] = upstream.code
                        self.send_response(upstream.code)
                        self.send_header("Content-Type", upstream.headers.get("Content-Type", "application/json"))
                        self.end_headers(); self.wfile.write(upstream.read())
                else:
                    if compression and state["mode"] == "hold": release.wait(45)
                    if compression:
                        identities = sorted(set(re.findall(r"[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}", text)))
                        content = "" if record["mode"] == "fail" else "User requests: compare red and blue. Participant positions: " + " ".join(identities) + " 甲 prefers red; 乙 prefers blue. Agreements: compare. Disagreements: color. Unresolved: choose next step."
                    else:
                        content = "public long response " * 2500 if record["between"] and speaker == "A" else "Public reply " + speaker
                    response = json.dumps({"id": "g03-"+str(uuid.uuid4()), "object": "chat.completion", "model": payload["model"],
                        "choices": [{"index": 0, "message": {"role": "assistant", "content": content}, "finish_reason": "stop"}],
                        "usage": {"prompt_tokens": 20, "completion_tokens": 10, "total_tokens": 30}}).encode()
                    record["status"] = 200
                    self.send_response(200); self.send_header("Content-Type", "application/json")
                    self.send_header("Content-Length", str(len(response))); self.end_headers(); self.wfile.write(response)
            except (OSError, TimeoutError): record["closed"] = True
            except AssertionError as error:
                record["violation"] = str(error); self.send_error(409)
            finally:
                self.close_connection = True
                (output / "requests-in-progress.json").write_text(json.dumps(records, ensure_ascii=False, indent=2), encoding="utf-8")

    server = ThreadingHTTPServer(("127.0.0.1", 0), Handler)
    server.daemon_threads = True
    port = server.server_port
    threading.Thread(target=server.serve_forever, daemon=True).start()
    providers=[]
    for i,tag in enumerate(("a","b")):
        route=routes.get(tag,{})
        model={"id":str(uuid.uuid4()),"modelId":route.get("model","g03-"+tag),"displayName":"G03模型"+tag,
            "type":"CHAT","contextLength":32000 if i==0 else 4096}
        providers.append({"type":"openai","id":str(uuid.uuid4()),"name":"G03提供商"+tag,"baseUrl":f"http://127.0.0.1:{port}/{tag}"+route.get("path","/v1"),"apiKey":"g03-proxy-only","models":[model]})
    try:
        if not args.skip_install: install_isolated_apk(root,args.serial,False)
        adb_run(args.serial,"reverse",f"tcp:{port}",f"tcp:{port}")
        push_file(args.serial,"g03-config.json",json.dumps({"live":args.live,"providers":providers,"controlUrl":f"http://127.0.0.1:{port}/control"}).encode())
        for method in ("verifyPublicSummaryAutomaticRoundAndFailureBoundaries","verifyColdStartSummaryAndWindow"):
            if method.startswith("verifyCold"): adb_run(args.serial,"shell","am","force-stop",TARGET)
            log=output/(method+".log")
            with log.open("wb") as destination:
                adb_run(args.serial,"shell","am","instrument","-w","-r","-e","class",TEST+"#"+method,RUNNER,stdout=destination,stderr=subprocess.STDOUT,timeout=600)
            content=log.read_text(encoding="utf-8",errors="replace")
            for route in routes.values(): content=content.replace(route["secret"],"[REDACTED]")
            log.write_text(content,encoding="utf-8")
            assert "OK (1 test)" in content, f"G03 device failure: {log}"
        assert any(r["compression"] and r.get("status")==200 for r in records)
        assert any(not r["compression"] and r["hasSummary"] and r["speaker"]=="B" and r.get("status")==200 for r in records)
        assert not any(r.get("violation") or r["summaryInSystem"] for r in records)
        if not args.live: assert not any(r["between"] and r["speaker"]=="B" for r in records)
        assert read_source_settings(args.serial,"app.androidrik.rikkahub.debug")==original
        print(f"PASS G03 {mode}: {len(records)} requests; source settings unchanged",flush=True)
    finally:
        release.set(); server.shutdown()
        pull_dir_files(args.serial,"group-g03-"+mode,output,["events.json","passed","restart-passed","conversation.json","manual-preview.png"])
        (output/"requests.json").write_text(json.dumps(records,ensure_ascii=False,indent=2),encoding="utf-8")
        (output/"source-profile.json").write_text(json.dumps({"beforeSha256":hashlib.sha256(original).hexdigest(),"afterSha256":hashlib.sha256(read_source_settings(args.serial,"app.androidrik.rikkahub.debug")).hexdigest()}),encoding="utf-8")
        adb_run(args.serial,"shell","run-as",TARGET,"rm","-f","files/g03-config.json",check=False,capture_output=True)
        adb_run(args.serial,"reverse","--remove",f"tcp:{port}",check=False,capture_output=True)

if __name__=="__main__": main()
