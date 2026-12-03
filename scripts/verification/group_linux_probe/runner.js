"use strict";
// WISP packets use a native capability channel, never a general WebSocket endpoint.
window.WebSocket = class {
    constructor(url) {
        if(url !== "ws://local-proxy.invalid/") throw new Error("Unapproved proxy");
        window.guestSocket = this; this.readyState=1;
        queueMicrotask(() => this.onmessage && this.onmessage({data:new Uint8Array([3,0,0,0,0,4,0,0,0]).buffer}));
    }
    send(data) { const bytes=new Uint8Array(data); if(bytes.length>16384) throw new Error("Frame limit"); Native.networkFrame(btoa(String.fromCharCode(...bytes))); }
    close() { this.readyState=3; }
};
window.guestPacket = encoded => {
    const bytes=Uint8Array.from(atob(encoded),x=>x.charCodeAt(0));
    const socket=window.guestSocket;
    if(socket && socket.readyState===1 && socket.onmessage) socket.onmessage({data:bytes.buffer});
};
let serial = "";
window.addEventListener("error", e => Native.event("error", String(e.message)));
window.addEventListener("unhandledrejection", e => Native.event("error", String(e.reason && e.reason.stack || e.reason)));
window.emulator = new V86({
    wasm_path: "v86.wasm", memory_size: 256 * 1024 * 1024,
    vga_memory_size: 1024 * 1024,
    bios: {url:"seabios.bin"}, vga_bios: {url:"vgabios.bin"},
    bzimage: {url:"bzimage.bin", async:false}, initrd: {url:"initrd.bin", async:false},
    cmdline: "console=ttyS0,115200 rdinit=/init init=/init tsc=reliable mitigations=off random.trust_cpu=on",
    net_device: {type:"virtio",relay_url:"wisp://local-proxy.invalid/"},
    disable_keyboard: true, disable_mouse: true, disable_speaker: true, autostart: true,
});
emulator.add_listener("serial0-output-byte", value => { if(value !== 13) serial += String.fromCharCode(value); });
setInterval(() => { if(serial) { const data=serial;serial="";Native.event("serial",data.slice(-16384)); } }, 100);
window.sendCommand = command => emulator.serial0_send(JSON.stringify({command}) + "\n");
window.stopGuest = async () => { await emulator.destroy();Native.event("stopped", "yes"); };
Native.event("started", "v86 created");
