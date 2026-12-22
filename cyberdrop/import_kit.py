#!/usr/bin/env python3
"""Takes the icons and fonts the app draws with out of the two design-kit ZIPs and writes them as Android resources.

    python3 -I import_kit.py OUT_RES_DIR kit1.zip [kit2.zip ...]

The ZIPs come from the OPS extractor in this repository ("dropdown design kit"). They hold OnePlus's own files, so neither
they nor anything this script writes belongs in the repository. Nothing from the ZIPs is run; they are only read."""
import io, os, re, struct, sys, zipfile

A = 'http://schemas.android.com/apk/res/android'
# name in the app : name in OnePlus's SystemUI
ICONS = {
    **{f'wifi_{i}': f'op_q_stat_sys_wifi_signal_{i}_fully' for i in range(5)},
    **{f'wifi_{i}_limited': f'op_q_stat_sys_wifi_signal_{i}' for i in range(5)},
    **{f'signal_{i}': f'stat_sys_signal_{i}_fully' for i in range(5)},
    'wifi_none': 'op_q_ic_qs_wifi_disconnected', 'wifi_off': 'op_q_ic_qs_wifi_disabled',
    'data': 'ic_swap_vert', 'no_sim': 'op_ic_qs_no_sim',
    'bluetooth': 'op_ic_qs_bluetooth', 'bluetooth_connecting': 'ic_qs_bluetooth_connecting', 'bluetooth_connected': 'ic_qs_bluetooth_connected',
    'torch': 'op_ic_qs_flashlight', 'rotate': 'op_ic_qs_auto_rotate', 'saver': 'op_ic_qs_battery_saver', 'airplane': 'op_ic_qs_airplane',
    'night_light': 'op_ic_qs_night_display_on', 'location': 'op_ic_qs_location', 'sim_1': 'op_ic_qs_data_switch_1', 'sim_2': 'op_ic_qs_data_switch_2',
    'dnd': 'op_ic_qs_dnd', 'nfc': 'op_ic_qs_nfc_enabled', 'game': 'ic_qs_game_mode_on', 'reading': 'op_ic_qs_read_mode', 'dark': 'op_qs_dark_mode',
    'hotspot': 'ic_hotspot', 'power_share': 'op_qs_reverse_wireless_charge_icon', 'cast': 'op_ic_qs_cast', 'data_saver': 'op_ic_qs_data_saver',
    'vpn': 'op_ic_qs_vpn', 'invert': 'op_ic_qs_invert_colors', 'record': 'ic_screenrecord',
    'ring': 'op_ic_ring', 'vibrate': 'op_ic_vibrate', 'silence': 'op_ic_silence',
    'edit': 'op_ic_mode_edit', 'gear': 'op_ic_qs_settings',
    'sun_low': 'ic_qs_brightness_low', 'sun_medium': 'ic_qs_brightness_medium', 'sun_high': 'ic_qs_brightness_high', 'auto_on': 'ic_qs_brightness_auto_on', 'auto_off': 'ic_qs_brightness_auto_off',
    'battery': 'op_battery_mask', 'battery_bolt': 'op_battery_charging_mask', 'battery_bolt_edge': 'op_battery_charging_outline', 'expand': 'ic_expand_button',
    'st_airplane': 'stat_sys_airplane_mode', 'st_nfc': 'stat_sys_nfc', 'st_hotspot': 'ic_hotspot', 'st_vibrate': 'stat_sys_ringer_vibrate', 'st_silent': 'stat_sys_ringer_silent', 'st_alarm': 'ic_alarm',
    'st_dnd': 'ic_no_disturb', 'st_vpn': 'stat_sys_vpn_ic', 'st_bluetooth': 'ic_bluetooth_connected', 'st_location': 'ic_location',
    'st_headset': 'ic_headset', 'st_no_sim': 'stat_sys_no_sims', 'st_data_saver': 'stat_sys_data_saver',
    'power': 'ic_power_settings_new_gm2_24px', 'screenshot': 'ic_global_action_screenshot', 'lock': 'ic_lock_24dp', 'plus': 'ic_qs_plus', 'minus': 'ic_qs_minus',
    'media_play': 'ic_play_arrow_white', 'media_pause': 'ic_pause_white', 'media_next': 'ic_skip_next_white', 'media_previous': 'ic_skip_previous_white',
}
FONTS = {'ops_light': 'OnePlusSansText-45Lt.ttf', 'ops_regular': 'OnePlusSansText-55Rg.ttf', 'ops_medium': 'OnePlusSansText-65Md.ttf'}
FOLDERS = ['drawable', 'drawable-anydpi-v21', 'drawable-anydpi-v24', 'drawable-anydpi-v26', 'drawable-v21', 'drawable-v23', 'drawable-v26', 'drawable-nodpi-v4']
ENUM = {'fillType': ['nonZero', 'evenOdd'], 'strokeLineCap': ['butt', 'round', 'square'], 'strokeLineJoin': ['miter', 'round', 'bevel']}
KEEP = {'vector': {'viewportWidth', 'viewportHeight', 'alpha'},
        'group': {'name', 'pivotX', 'pivotY', 'scaleX', 'scaleY', 'rotation', 'translateX', 'translateY'},
        'path': {'pathData', 'fillAlpha', 'strokeAlpha', 'strokeWidth', 'fillType', 'strokeLineCap', 'strokeLineJoin', 'strokeMiterLimit', 'trimPathStart', 'trimPathEnd', 'trimPathOffset'},
        'clip-path': {'pathData', 'fillType'}}


class Bad(Exception):
    pass


def read_axml(b):
    """Binary XML -> list of ('open', tag, {name: (type, data, text)}) / ('close', tag)."""
    if len(b) < 8 or struct.unpack_from('<H', b)[0] != 3:
        raise Bad('not binary XML')
    end, o, strings, out = min(len(b), struct.unpack_from('<I', b, 4)[0]), 8, [], []
    while o + 8 <= end:
        kind, head, size = struct.unpack_from('<HHI', b, o)
        if size < 8 or o + size > len(b):
            raise Bad('broken chunk')
        if kind == 1:
            count, _, flags, start, _ = struct.unpack_from('<5I', b, o + 8)
            for i in range(count):
                p = o + start + struct.unpack_from('<I', b, o + head + 4 * i)[0]
                if flags & 256:
                    p += 2 if b[p] & 128 else 1
                    n = b[p]; p += 1
                    if n & 128:
                        n = (n & 127) << 8 | b[p]; p += 1
                    strings.append(b[p:p + n].decode('utf-8', 'replace'))
                else:
                    n = struct.unpack_from('<H', b, p)[0]; p += 2
                    if n & 32768:
                        n = (n & 32767) << 16 | struct.unpack_from('<H', b, p)[0]; p += 2
                    strings.append(b[p:p + 2 * n].decode('utf-16-le', 'replace'))
        elif kind == 0x102:
            tag = strings[struct.unpack_from('<I', b, o + 20)[0]]
            st, sz, count = struct.unpack_from('<3H', b, o + 24)
            attrs = {}
            for i in range(count):
                _, name, _, _, ty, data = struct.unpack_from('<3IHxBI', b, o + 16 + st + i * sz)
                attrs[strings[name]] = (ty, data, strings[data] if ty == 3 else None)
            out.append(('open', tag, attrs))
        elif kind == 0x103:
            out.append(('close', strings[struct.unpack_from('<I', b, o + 20)[0]], None))
        o += size
    return out


def number(v):
    ty, d, _ = v
    if ty == 4:
        x = struct.unpack('<f', struct.pack('<I', d))[0]
    elif ty == 5:
        x = ((d & 0xffffff00) - (1 << 32 if d & 0x80000000 else 0)) * [1 / 256, 1 / 32768, 1 / 8388608, 1 / 2147483648][d >> 4 & 3]
    else:
        x = d - (1 << 32) if d & 0x80000000 else d
    return ('%.5f' % x).rstrip('0').rstrip('.') or '0'


def paint(v):
    """Every icon has one colour; the app tints it. Only the opacity of a literal colour is kept."""
    ty, d, _ = v
    if ty in (0x1c, 0x1d, 0x1e, 0x1f):
        a = d >> 24 if ty in (0x1c, 0x1e) else 255
        return None if a == 0 else '#%02xffffff' % a
    return '#ffffffff'


def vector_xml(events, tall):
    out, skip = ['<?xml version="1.0" encoding="utf-8"?>'], 0
    if events and events[0][1] == 'inset':          # some status icons are a vector inside an inset
        events = events[1:-1]
    if not events or events[0][1] != 'vector':
        raise Bad('not a plain vector')
    vw, vh = float(number(events[0][2]['viewportWidth'])), float(number(events[0][2]['viewportHeight']))
    for what, tag, at in events:
        if tag not in KEEP or skip:
            skip += 1 if what == 'open' else -1
            continue
        if what == 'close':
            out.append(f'</{tag}>'); continue
        a = []
        if tag == 'vector':
            a += [f'xmlns:android="{A}"', f'android:width="{tall * vw / vh:.3f}dp"', f'android:height="{tall}dp"']
        for k, v in at.items():
            if k in ('fillColor', 'strokeColor') and tag == 'path':
                c = paint(v)
                if c: a.append(f'android:{k}="{c}"')
            elif k in KEEP[tag]:
                if k in ('pathData', 'name'):
                    s = v[2] or ''
                    if k == 'pathData' and not re.fullmatch(r'[-+0-9.,eE\sMmLlHhVvCcSsQqTtAaZz]*', s): raise Bad('odd path data')
                    if k == 'name': s = re.sub(r'\W', '_', s)
                else:
                    s = ENUM[k][v[1]] if k in ENUM else number(v)
                a.append(f'android:{k}="{s}"')
        out.append(f'<{tag} ' + ' '.join(a) + '>')
    if out.count('</vector>') != 1:
        raise Bad('odd structure')
    return '\n'.join(out) + '\n'


def main(argv):
    if len(argv) < 2:
        print(__doc__); return 2
    res, zips = argv[0], [zipfile.ZipFile(z) for z in argv[1:]]
    files = {}
    for z in zips:
        for i in z.infolist():
            if not i.is_dir() and i.file_size < 8 << 20: files.setdefault(i.filename, (z, i))
    read = lambda n: files[n][0].read(files[n][1])
    os.makedirs(f'{res}/drawable', exist_ok=True); os.makedirs(f'{res}/font', exist_ok=True)
    missing = []
    for app, op in ICONS.items():
        for folder in FOLDERS:
            n = f'OPSystemUI/res/{folder}/{op}.xml'
            if n not in files: continue
            try:
                xml = vector_xml(read_axml(read(n)), 24)
            except (Bad, KeyError, IndexError, struct.error) as e:
                missing.append(f'{op}: {e}'); break
            with open(f'{res}/drawable/k_{app}.xml', 'w', encoding='utf-8') as f: f.write(xml)
            break
        else:
            missing.append(f'{op}: not in the kit')
    for app, name in FONTS.items():
        n = next((x for x in files if x.endswith('/fonts/' + name)), None)
        if not n or read(n)[:4] not in (b'\0\1\0\0', b'OTTO', b'true'):
            missing.append(name); continue
        with open(f'{res}/font/{app}.ttf', 'wb') as f: f.write(read(n))
    print(f'{len(ICONS) + len(FONTS) - len(missing)} of {len(ICONS) + len(FONTS)} icons and fonts written to {res}')
    for m in missing: print('  missing', m)
    return 1 if missing else 0


if __name__ == '__main__':
    sys.exit(main(sys.argv[1:]))
