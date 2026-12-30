"""Turns Tabler SVG icons (MIT) into Android vector drawables.
Usage: python tools/icons.py <path to @tabler/icons/package/icons>
A name is `icon`, or `alias=icon`; a trailing `*` also takes the filled style as ic_<alias>_f."""
import re, sys, os
import xml.etree.ElementTree as ET
ICONS = """home=home-2* records=folders* health=activity-heartbeat family=users-group more=dots scan=scan camera photo file-pdf=file-type-pdf upload=file-import
plus x check chevron-right chevron-down chevron-left arrow-left arrow-right arrow-up arrow-down arrow-up-right search filter=adjustments-horizontal
pill stethoscope vaccine heartbeat heart lungs bone brain dental flask test-pipe droplet microscope virus report=report-medical emergency=first-aid-kit
ambulance nurse calendar=calendar-event calendar-plus calendar-due clock history=timeline-event bell bell-off alarm-snooze=zzz rupee=currency-rupee receipt=receipt-2 wallet umbrella
shield=shield-check shield-lock shield-half lock lock-open fingerprint key eye eye-off settings info=info-circle alert=alert-triangle help=help-circle star star-f=star*
trash edit=pencil share=share-2 download copy external=external-link refresh qrcode id=id-badge-2 file=file-text files folder tag note=notes note-add=note building=building-hospital
phone mail map-pin user user-plus baby=baby-carriage old weight=scale height=ruler-2 blood-pressure=gauge thermometer=temperature lungs-o2=wind moon=moon* sun sunrise sunset
chart=chart-line chart-bar compare=arrows-left-right spark=sparkles send bolt cpu database cloud-off=cloud-off printer list checklist question=message-question message layout-grid
rotate=rotate-clockwise crop=crop wand=wand bulb=bulb bulb-f=bulb* undo=arrow-back-up drag=grip-vertical link unlink language palette device=device-mobile kidney=ripple liver=leaf thyroid=butterfly vitamins=sun-high urine=vaccine-bottle run body=body-scan
wheat=salad mic=microphone hand=hand-finger backspace minus circle-check circle-x circle-dashed clipboard=clipboard-text json=braces csv=table
sync=transfer phones=devices-2 wifi volume volume-off stop=player-stop* pause=player-pause* play=player-play* trending-up trending-down slides=carousel-horizontal keyboard droplets""".split()
NS = '{http://www.w3.org/2000/svg}'
def num(v): return float(v or 0)
def f(v): return ('%.3f' % v).rstrip('0').rstrip('.')
def path(e):
    t = e.tag.replace(NS, '')
    if t == 'path': return e.get('d')
    if t == 'circle':
        x, y, r = num(e.get('cx')), num(e.get('cy')), num(e.get('r'))
        return f'M{f(x-r)} {f(y)}a{f(r)} {f(r)} 0 1 0 {f(2*r)} 0a{f(r)} {f(r)} 0 1 0 {f(-2*r)} 0'
    if t == 'line': return f"M{e.get('x1')} {e.get('y1')}L{e.get('x2')} {e.get('y2')}"
    if t == 'polyline': return 'M' + 'L'.join(e.get('points').split())
    if t == 'rect':
        x, y, w, h, r = (num(e.get(k)) for k in ('x', 'y', 'width', 'height', 'rx'))
        return f'M{f(x+r)} {f(y)}h{f(w-2*r)}a{f(r)} {f(r)} 0 0 1 {f(r)} {f(r)}v{f(h-2*r)}a{f(r)} {f(r)} 0 0 1 {f(-r)} {f(r)}h{f(-(w-2*r))}a{f(r)} {f(r)} 0 0 1 {f(-r)} {f(-r)}v{f(-(h-2*r))}a{f(r)} {f(r)} 0 0 1 {f(r)} {f(-r)}z'
    raise ValueError(t)
def write(src, dst, filled):
    out = []
    for e in ET.parse(src).getroot().iter():
        if e.tag in (NS + 'svg', NS + 'g') or (e.get('stroke') == 'none' and e.get('fill') == 'none'): continue
        d = path(e)
        out.append(f'    <path android:pathData="{d}" android:fillColor="#FF000000"/>' if filled else
                   f'    <path android:pathData="{d}" android:strokeColor="#FF000000" android:strokeWidth="1.75" android:strokeLineCap="round" android:strokeLineJoin="round"/>')
    auto = ' android:autoMirrored="true"' if re.search(r'arrow_(left|right)|chevron_(left|right)|send|undo', dst) else ''
    open(dst, 'w', encoding='utf-8', newline='\n').write('<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="24dp" android:height="24dp" android:viewportWidth="24" android:viewportHeight="24"%s>\n%s\n</vector>\n' % (auto, '\n'.join(out)))
root, dest = sys.argv[1], os.path.join(os.path.dirname(__file__), '../app/src/main/res/drawable')
missing = []
for spec in ICONS:
    fill = spec.endswith('*'); spec = spec.rstrip('*')
    alias, _, icon = spec.partition('='); icon = icon or alias
    for style, on, suffix in (('outline', True, ''), ('filled', fill, '_f')):
        if not on: continue
        src = os.path.join(root, style, icon + '.svg')
        if not os.path.exists(src): missing.append(f'{style}/{icon}'); continue
        write(src, os.path.join(dest, f"ic_{alias.replace('-', '_')}{suffix}.xml"), style == 'filled')
print('missing:', missing)
