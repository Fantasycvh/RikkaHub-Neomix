"use strict";
// Trusted host adapter. Guest bytes never become JavaScript source, host paths, URLs or native calls.
globalThis.module = {exports: {}};
let rkSerial = "", rkError = null, rkTimerId = 0;
const rkTimers = new Map();
globalThis.setTimeout = (fn, ms = 0, ...args) => {
    if (rkTimers.size >= 4096) throw new Error("Timer limit");
    const id = ++rkTimerId;
    rkTimers.set(id, {fn, args, due: Date.now() + Math.max(0, ms)});
    return id;
};
globalThis.clearTimeout = id => rkTimers.delete(id);
const rkEpoch = Date.now();
globalThis.performance = {now: () => Date.now() - rkEpoch};
if (typeof queueMicrotask === "undefined") globalThis.queueMicrotask = fn => Promise.resolve().then(fn);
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
globalThis.rkLoad = async () => {
    const names = ["v86.wasm", "seabios.bin", "vgabios.bin", "bzimage.bin", "initrd.bin", "entropy.bin"];
    const buffers = await Promise.all(names.map(name => android.consumeNamedDataAsArrayBuffer(name)));
    globalThis.rkAssets = Object.fromEntries(names.map((name, i) => [name, buffers[i]]));
    const entropy = new Uint8Array(rkAssets["entropy.bin"]);
    let offset = 0;
    globalThis.crypto = {getRandomValues(view) {
        if (view.byteLength > 65536 || offset + view.byteLength > entropy.length) throw new Error("Entropy budget exhausted");
        new Uint8Array(view.buffer, view.byteOffset, view.byteLength).set(entropy.subarray(offset, offset + view.byteLength));
        offset += view.byteLength;
        return view;
    }};
    return "loaded";
};
globalThis.rkBoot = () => {
    globalThis.rkEmulator = new module.exports.V86({
        wasm_fn: async imports => {
            try {return (await WebAssembly.instantiate(rkAssets["v86.wasm"], imports)).instance.exports;}
            catch (error) {rkError = String(error); throw error;}
        },
        memory_size: 256 * 1024 * 1024, vga_memory_size: 1024 * 1024,
        bios: {buffer: rkAssets["seabios.bin"]}, vga_bios: {buffer: rkAssets["vgabios.bin"]},
        bzimage: {buffer: rkAssets["bzimage.bin"]}, initrd: {buffer: rkAssets["initrd.bin"]},
        cmdline: "console=ttyS0,115200 rdinit=/init init=/init tsc=reliable random.trust_cpu=on",
        disable_keyboard: true, disable_mouse: true, disable_speaker: true, autostart: true,
    });
    rkEmulator.add_listener("serial0-output-byte", value => {
        if (value !== 13) rkSerial += String.fromCharCode(value);
        if (rkSerial.length > 262144) throw new Error("Serial buffer limit");
    });
    return "booting";
};
globalThis.rkSend = async () => {
    const bytes = new Uint8Array(await android.consumeNamedDataAsArrayBuffer("request.json"));
    if (bytes.length > 400000) throw new Error("Request limit");
    // serial0_send accepts byte characters, not UTF-16: preserve UTF-8 command/stdin JSON exactly.
    for (let i = 0; i < bytes.length; i += 4096) rkEmulator.serial0_send(String.fromCharCode(...bytes.subarray(i, i + 4096)));
    rkEmulator.serial0_send("\n");
    return "sent";
};
globalThis.rkPump = () => {
    try {
        const deadline = Date.now() + 25;
        for (let count = 0; count < 64 && Date.now() < deadline; count++) {
            const next = [...rkTimers].find(([, timer]) => timer.due <= Date.now());
            if (!next) break;
            rkTimers.delete(next[0]); next[1].fn(...next[1].args);
        }
    } catch (error) {rkError = String(error);}
    const serial = rkSerial.slice(0, 16384);
    rkSerial = rkSerial.slice(serial.length);
    return JSON.stringify({serial, error: rkError});
};
