#!/usr/bin/env python3
"""
EN: Builds the offline TV catalog (catalog.json.gz) for the Remote IR app from
    the TVs folder of Flipper-IRDB (CC0). Parsed signals are turned into raw
    timings with the same rules as the Flipper Zero encoders, so the remote
    sends what a Flipper would send.
IT: Genera il catalogo TV offline (catalog.json.gz) dell'app Remote IR dalla
    cartella TVs di Flipper-IRDB (CC0). I segnali "parsed" diventano tempi raw
    con le stesse regole degli encoder del Flipper Zero.

Usage / Uso:  build_catalog.py <Flipper-IRDB/TVs> <out.json.gz> [source-commit]
"""
import datetime
import gzip
import json
import os
import re
import sys

UNIT_US = 10              # the remote counts in 10 µs steps
MAX_UNITS = 32767
TRAIL_GAP_US = 40000      # space appended after the last mark
BUTTONS = ("Power", "VolumeUp", "VolumeDown", "Mute")

# ---------------------------------------------------------------- button names

def map_button(name):
    s = name.lower().replace("+", "plus").replace("-", "minus")
    s = re.sub(r"[^a-z0-9]", "", s)
    if s in ("power", "powertoggle", "pwr", "poweronoff", "onoff", "standby"):
        return "Power"
    if s in ("volup", "volumeup", "volplus", "volumeplus", "vup", "volu"):
        return "VolumeUp"
    if s in ("voldn", "voldown", "volumedown", "volminus", "volumeminus", "vdn", "vold", "voldwn"):
        return "VolumeDown"
    if s in ("mute", "mutetoggle", "muting", "sound"):
        return "Mute"
    return None

# ---------------------------------------------------------- Flipper encoders

def hexbytes(s):
    return [int(x, 16) for x in s.split()]

def le_int(bs):
    v = 0
    for i, b in enumerate(bs):
        v |= b << (8 * i)
    return v

def rev8(b):
    return int("{:08b}".format(b & 0xFF)[::-1], 2)

def bits_lsb(data, n):
    """data: little-endian integer, n bits, LSB first"""
    return [(data >> i) & 1 for i in range(n)]

def pdwm(bits, pre_mark, pre_space, b1m, b1s, b0m, b0s):
    """Pulse distance / width modulation as the Flipper common encoder."""
    out = []
    if pre_mark:
        out += [pre_mark, pre_space]
    pwm = (b1s == b0s)
    for i, v in enumerate(bits):
        out.append(b1m if v else b0m)
        if pwm and i == len(bits) - 1:
            return out               # PWM ends right after the last mark
        out.append(b1s if v else b0s)
    out.append(b1m)                  # PPM: closing mark
    return out

def manchester(bits, half, pre_mark=0, pre_space=0, double_index=None):
    """Manchester as the Flipper encoder: each bit = (logic, !logic) levels,
    the trailing space of the last bit is not sent."""
    levels = []                       # (level, duration)
    if pre_mark:
        levels += [(1, pre_mark), (0, pre_space)]
    n = len(bits)
    for i, v in enumerate(bits):
        d = half * 2 if i == double_index else half
        levels.append((v, d))
        if v and i == n - 1:
            break
        levels.append((1 - v, d))
    # merge and drop leading silence
    merged = []
    for lv, d in levels:
        if merged and merged[-1][0] == lv:
            merged[-1][1] += d
        else:
            merged.append([lv, d])
    while merged and merged[0][0] == 0:
        merged.pop(0)
    while merged and merged[-1][0] == 0:
        merged.pop()
    return [d for _, d in merged]

def encode(proto, addr, cmd):
    """Returns (frequency, [µs timings starting with a mark], repeat_frames, period_us)."""
    a, c = hexbytes(addr), hexbytes(cmd)
    A, C = le_int(a), le_int(c)
    p = proto.upper()
    nec = (9000, 4500, 560, 1690, 560, 560)
    if p == "NEC":
        d = (A & 0xFF) | ((~A & 0xFF) << 8) | ((C & 0xFF) << 16) | ((~C & 0xFF) << 24)
        return 38000, pdwm(bits_lsb(d, 32), *nec), 1, 0
    if p == "NECEXT":
        d = (A & 0xFFFF) | ((C & 0xFFFF) << 16)
        return 38000, pdwm(bits_lsb(d, 32), *nec), 1, 0
    if p == "NEC42":
        d = (A & 0x1FFF) | ((~A & 0x1FFF) << 13) | ((C & 0xFF) << 26) | ((~C & 0xFF) << 34)
        return 38000, pdwm(bits_lsb(d, 42), *nec), 1, 0
    if p == "NEC42EXT":
        d = (A & 0x3FFFFFF) | ((C & 0xFFFF) << 26)
        return 38000, pdwm(bits_lsb(d, 42), *nec), 1, 0
    if p == "SAMSUNG32":
        d = (A & 0xFF) | ((A & 0xFF) << 8) | ((C & 0xFF) << 16) | ((~C & 0xFF) << 24)
        return 38000, pdwm(bits_lsb(d, 32), 4500, 4500, 550, 1650, 550, 550), 1, 0
    if p in ("SIRC", "SIRC15", "SIRC20"):
        n, mask = {"SIRC": (12, 0x1F), "SIRC15": (15, 0xFF), "SIRC20": (20, 0x1FFF)}[p]
        d = (C & 0x7F) | ((A & mask) << 7)
        return 40000, pdwm(bits_lsb(d, n), 2400, 600, 1200, 600, 600, 600), 3, 45000
    if p == "KASEIKYO":
        vid = (A >> 8) & 0xFFFF
        b = [vid & 0xFF, vid >> 8, 0, 0, 0, 0]
        par = b[0] ^ b[1]
        par = (par & 0xF) ^ (par >> 4)
        b[2] = (par & 0xF) | (((A >> 4) & 0xF) << 4)
        b[3] = (A & 0xF) | ((C & 0xF) << 4)
        b[4] = ((((A >> 24) & 3) << 6) | (C >> 4)) & 0xFF
        b[5] = b[2] ^ b[3] ^ b[4]
        u = 432
        return 38000, pdwm(bits_lsb(le_int(b), 48), 8 * u, 4 * u, u, 3 * u, u, u), 1, 0
    if p == "RCA":
        d = (A & 0xF) | ((C & 0xFF) << 4) | ((~A & 0xF) << 12) | ((~C & 0xFF) << 16)
        return 38000, pdwm(bits_lsb(d, 24), 4000, 4000, 500, 2000, 500, 1000), 1, 0
    if p == "PIONEER":
        d = (A & 0xFF) | ((~A & 0xFF) << 8) | ((C & 0xFF) << 16) | ((~C & 0xFF) << 24)
        t = pdwm(bits_lsb(d, 33), 8500, 4225, 500, 1500, 500, 500)
        return 40000, t, 2, 0
    if p in ("RC5", "RC5X"):
        d = 0x01 | (0x02 if p == "RC5" else 0) | ((rev8(A) >> 3) << 3) | ((rev8(C) >> 2) << 8)
        d = ~d & 0xFFFF
        return 36000, manchester(bits_lsb(d, 14), 888), 1, 0
    if p == "RC6":
        d = 0x01 | (rev8(A) << 5) | (rev8(C) << 13)
        return 36000, manchester(bits_lsb(d, 21), 444, 2666, 889, double_index=4), 1, 0
    return None

# ------------------------------------------------------------------- parsing

def to_units(us_list):
    return [max(1, min(MAX_UNITS, (int(v) + UNIT_US // 2) // UNIT_US)) for v in us_list]

def finish(timings, frames=1, period=0, gap=TRAIL_GAP_US):
    """Repeat frames, end with a space so marks/spaces stay paired."""
    out = []
    for i in range(frames):
        t = list(timings)
        if len(t) % 2 == 0:
            t = t[:-1]
        if i < frames - 1:
            space = max(period - sum(t), 10000) if period else 26000
            out += t + [space]
        else:
            out += t + [gap]
    return out

def parse_ir(text):
    found = {}
    for blk in re.split(r"(?m)^#.*$", text):
        f = {}
        for line in blk.splitlines():
            if ":" in line:
                k, v = line.split(":", 1)
                f[k.strip().lower()] = v.strip()
        name = f.get("name")
        btn = map_button(name) if name else None
        if not btn or btn in found:
            continue
        try:
            if f.get("type") == "parsed":
                enc = encode(f["protocol"], f["address"], f["command"])
                if not enc:
                    continue
                freq, us, frames, period = enc
                duty = 33
                tim = finish(us, frames, period)
                src = f["protocol"]
            elif f.get("type") == "raw":
                us = [int(x) for x in f.get("data", "").split()]
                if len(us) < 4 or min(us) <= 0:
                    continue
                freq = int(f.get("frequency", "38000"))
                if not 20000 <= freq <= 60000:
                    continue
                duty = round(float(f.get("duty_cycle", "0.33")) * 100)
                duty = duty if 1 <= duty <= 90 else 33
                tim = finish(us)
                src = "raw"
            else:
                continue
        except (KeyError, ValueError):
            continue
        u = to_units(tim)
        if len(u) > 1000:
            continue
        found[btn] = [freq, duty, u, src]
    return found

def main(tvs_dir, out_path, commit=""):
    brands = {}
    stats = {"files": 0, "profiles": 0}
    for root, _, files in os.walk(tvs_dir):
        for fn in sorted(files):
            if not fn.lower().endswith(".ir"):
                continue
            stats["files"] += 1
            path = os.path.join(root, fn)
            rel = os.path.relpath(path, tvs_dir)
            brand = rel.split(os.sep)[0] if os.sep in rel else "Other"
            found = parse_ir(open(path, encoding="utf-8", errors="replace").read())
            core = [b for b in BUTTONS if b in found]
            if len(core) < 2 or not ({"Power", "VolumeUp"} & set(core)):
                continue
            protos = sorted({found[b][3] for b in core})
            model = os.path.splitext(os.path.relpath(path, os.path.join(tvs_dir, brand)))[0]
            brands.setdefault(brand, []).append({
                "n": model.replace(os.sep, " / ").replace("_", " "),
                "s": "+".join(protos),
                "b": {b: found[b][:3] for b in core},
            })
            stats["profiles"] += 1
    out = {
        "format": 1,
        "generated": datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%MZ"),
        "source": {"repo": "Lucaslhm/Flipper-IRDB", "license": "CC0-1.0", "commit": commit},
        "count": stats["profiles"],
        "brands": [{"n": k, "p": sorted(v, key=lambda p: p["n"].lower())}
                   for k, v in sorted(brands.items(), key=lambda kv: kv[0].lower())],
    }
    data = json.dumps(out, separators=(",", ":")).encode()
    with gzip.open(out_path, "wb", 9) as fh:
        fh.write(data)
    print(f"{stats['files']} files -> {stats['profiles']} profiles in {len(brands)} brands, "
          f"{len(data)} B json, {os.path.getsize(out_path)} B gz")

if __name__ == "__main__":
    if len(sys.argv) < 3:
        sys.exit(__doc__)
    main(sys.argv[1], sys.argv[2], sys.argv[3] if len(sys.argv) > 3 else "")
