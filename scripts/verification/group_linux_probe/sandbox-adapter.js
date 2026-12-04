"use strict";
// Verification adapter only. No DOM, filesystem, fetch, sockets, Worker or Android object access.
globalThis.module = {exports: {}};
globalThis.__serial = "";
globalThis.__ready = false;
globalThis.__error = null;
const __timers = new Map();
let __timerId = 0;
globalThis.setTimeout = (fn, ms = 0, ...args) => {
    if (__timers.size >= 4096) throw new Error("Timer limit");
    const id = ++__timerId;
    __timers.set(id, {fn, args, due: Date.now() + Math.max(0, ms)});
    return id;
};
globalThis.clearTimeout = id => __timers.delete(id);
globalThis.performance = {now: () => Date.now()};
if (typeof queueMicrotask === "undefined") globalThis.queueMicrotask = fn => Promise.resolve().then(fn);
if (typeof console === "undefined") globalThis.console = {log() {}, warn() {}, error() {}, assert(value) {if (!value) throw new Error("v86 assertion");}};
if (typeof TextEncoder === "undefined") globalThis.TextEncoder = class {
    encode(text) {return Uint8Array.from(unescape(encodeURIComponent(text)), c => c.charCodeAt(0));}
};
if (typeof TextDecoder === "undefined") globalThis.TextDecoder = class {
    decode(buffer) {
        const bytes = new Uint8Array(buffer.buffer || buffer, buffer.byteOffset || 0, buffer.byteLength);
        let text = "";
        for (let i = 0; i < bytes.length; i += 4096) text += String.fromCharCode(...bytes.subarray(i, i + 4096));
        return decodeURIComponent(escape(text));
    }
};
globalThis.startGuest = async () => {
    const names = ["v86.wasm", "seabios.bin", "vgabios.bin", "bzimage.bin", "initrd.bin", "entropy.bin"];
    const buffers = await Promise.all(names.map(name => android.consumeNamedDataAsArrayBuffer(name)));
    const assets = Object.fromEntries(names.map((name, i) => [name, buffers[i]]));
    const entropy = new Uint8Array(assets["entropy.bin"]);
    let entropyOffset = 0;
    globalThis.crypto = {getRandomValues(view) {
        if (view.byteLength > 65536 || entropyOffset + view.byteLength > entropy.length) throw new Error("Entropy budget exhausted");
        new Uint8Array(view.buffer, view.byteOffset, view.byteLength).set(entropy.subarray(entropyOffset, entropyOffset + view.byteLength));
        entropyOffset += view.byteLength;
        return view;
    }};
    return assets;
};
globalThis.bootGuest = assets => {
    const V86 = module.exports.V86;
    globalThis.emulator = new V86({
        wasm_fn: async imports => {
            try {return (await WebAssembly.instantiate(assets["v86.wasm"], imports)).instance.exports;}
            catch (error) {__error = String(error.stack || error); throw error;}
        },
        memory_size: 256 * 1024 * 1024, vga_memory_size: 1024 * 1024,
        bios: {buffer: assets["seabios.bin"]}, vga_bios: {buffer: assets["vgabios.bin"]},
        bzimage: {buffer: assets["bzimage.bin"]}, initrd: {buffer: assets["initrd.bin"]},
        cmdline: "console=ttyS0,115200 rdinit=/init init=/init tsc=reliable random.trust_cpu=on",
        disable_keyboard: true, disable_mouse: true, disable_speaker: true, autostart: true,
    });
    emulator.add_listener("serial0-output-byte", value => {
        if (value !== 13) __serial += String.fromCharCode(value);
        if (__serial.length > 131072) throw new Error("Serial buffer limit");
        if (__serial.includes("LOCAL_LINUX_READY")) __ready = true;
    });
};
globalThis.pumpAndDrain = () => {
    try {
        const deadline = Date.now() + 25;
        for (let count = 0; count < 64 && Date.now() < deadline; count++) {
            const next = [...__timers].find(([, timer]) => timer.due <= Date.now());
            if (!next) break;
            __timers.delete(next[0]);
            next[1].fn(...next[1].args);
        }
    } catch (error) {__error = String(error.stack || error);}
    const serial = __serial;
    __serial = "";
    return JSON.stringify({ready: __ready, error: __error, serial});
};
