"""Runs the model on this computer for an emulator that is too small for it. For development with the invented family only.

pip install litert-lm; python tools/model_bridge.py gemma-4-E2B-it.litertlm
adb reverse tcp:8765 tcp:8765
adb shell am broadcast -a io.github.arnavdugad.healthvault.TOOLS -p io.github.arnavdugad.healthvault.debug --es do bridge
It listens on 127.0.0.1 and keeps nothing.
"""
import base64, json, pathlib, socketserver, sys, threading, time
import litert_lm as L

model = pathlib.Path(sys.argv[1]).resolve(); sees = "--text-only" not in sys.argv
engine = L.Engine(str(model), backend=L.Backend.CPU(), vision_backend=L.Backend.CPU() if sees else None, max_num_tokens=8192, max_num_images=4 if sees else None, cache_dir=str(model.parent))
lock = threading.Lock(); chat = {"id": None, "c": None}

class Handler(socketserver.StreamRequestHandler):
    def send(self, **m): self.wfile.write((json.dumps(m) + "\n").encode()); self.wfile.flush()
    def handle(self):
        q = json.loads(self.rfile.readline()); t = time.time(); n = 0
        with lock:
            try:
                if chat["id"] != q["id"]:
                    if chat["c"]: chat["c"].__exit__(None, None, None); chat["c"] = None
                    w = q["warmth"]
                    chat["c"] = engine.create_conversation(system_message=q["system"], sampler_config=L.SamplerConfig(top_k=1 if w == 0 else 24, top_p=0.92, temperature=w), thinking_config=L.ThinkingConfig(True, 500) if q["think"] else None, max_output_tokens=q["max"]).__enter__(); chat["id"] = q["id"]
                body = L.Contents.of(*[L.Content.ImageBytes(base64.b64decode(p)) for p in q["pictures"]], L.Content.Text(q["text"]))
                for m in chat["c"].send_message_async(body):
                    s = "".join(x.get("text", "") for x in m.get("content", []))
                    if s: n += len(s); self.send(t=s)
                    else: self.send(thinking=True)
                self.send(end=True)
            except (BrokenPipeError, ConnectionError): chat["c"] and chat["c"].cancel_process()
            except Exception as e: self.send(error=repr(e))
        print(f"{len(q['text'])} characters and {len(q['pictures'])} pictures in, {n} out, {time.time() - t:.1f} s", flush=True)

socketserver.ThreadingTCPServer.allow_reuse_address = True
print("ready", flush=True); socketserver.ThreadingTCPServer(("127.0.0.1", 8765), Handler).serve_forever()
