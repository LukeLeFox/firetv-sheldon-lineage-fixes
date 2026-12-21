#!/usr/bin/env python3
"""
EN: Turns off Bluetooth LE privacy (resolvable private address) in the
    Bluetooth stack of lineage-18.1-20220925-UNOFFICIAL-sheldon
    (/system/lib/libbluetooth.so), so the Amazon remote can reconnect.
IT: Disattiva la privacy Bluetooth LE (indirizzo privato risolvibile) nello
    stack Bluetooth di lineage-18.1-20220925-UNOFFICIAL-sheldon
    (/system/lib/libbluetooth.so), così il telecomando Amazon si riconnette.

Patch 1 - BTM_BleConfigPrivacy (system/bt/stack/btm/btm_ble_privacy.cc):
    1d88a0  cbz r4, 0x1d88ee   ->  b 0x1d88ee
    always the "privacy off" branch / sempre il ramo "privacy disattivata"

Patch 2 - btm_ble_start_auto_conn (background connections / connessioni in background):
    1d727e  orr.w r0, r8, #2   ->  mov.w r0, r8
    own address type stays PUBLIC / il tipo di indirizzo resta PUBLIC

Usage / Uso: patch_privacy.py <original libbluetooth.so> <output>
"""
import hashlib
import sys

ORIG_SHA256 = "35f1c9e865236a488575929dae4f2f3236ab17e51c4a8f392619e662b656f0d5"
PATCHED_SHA256 = "6dcb1779d6dc3bfbc2d193984063b443281e23489bfee783e7cc19ace3f8fd27"

# .text: vaddr 0xcf3c0 -> file offset 0xce3c0 (vaddr - 0x1000)
PATCHES = [
    (0x1D88A0 - 0x1000, bytes.fromhex("2cb3"), bytes.fromhex("25e0")),          # cbz r4 -> b
    (0x1D727E - 0x1000, bytes.fromhex("48f00200"), bytes.fromhex("4fea0800")),  # orr.w -> mov.w
]


def main(src, dst):
    data = bytearray(open(src, "rb").read())
    h = hashlib.sha256(data).hexdigest()
    if h == PATCHED_SHA256:
        sys.exit("Already patched / Già patchata.")
    if h != ORIG_SHA256:
        sys.exit(f"Unexpected SHA-256 / SHA-256 inatteso ({h}): not patching / non patcho.")
    for off, old, new in PATCHES:
        if data[off:off + len(old)] != old:
            sys.exit(f"Unexpected bytes at / Byte inattesi a 0x{off:x}: not patching / non patcho.")
        data[off:off + len(old)] = new
    if hashlib.sha256(data).hexdigest() != PATCHED_SHA256:
        sys.exit("Patched SHA-256 mismatch / SHA-256 patchata errato.")
    open(dst, "wb").write(data)
    print(f"OK: {dst}\nsha256 {PATCHED_SHA256}")


if __name__ == "__main__":
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    main(sys.argv[1], sys.argv[2])
