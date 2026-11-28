import re, glob, os, html, subprocess, json

root = r"C:\Users\Administrator\Downloads\work\lp\app\src\main\res\drawable"
icons = [
    ("ic_tesla_lock.xml", "锁车 Lock"),
    ("ic_tesla_unlock.xml", "解锁 Unlock"),
    ("ic_tesla_climate.xml", "空调 Climate"),
    ("ic_tesla_horn.xml", "寻车 Horn"),
    ("ic_tesla_trunk_closed.xml", "后备箱-关 TrunkClosed"),
    ("ic_tesla_trunk_open.xml", "后备箱-开 TrunkOpen"),
]

def parse(path):
    txt = open(path, encoding="utf-8").read()
    vw = re.search(r'android:viewportWidth="([\d.]+)"', txt).group(1)
    vh = re.search(r'android:viewportHeight="([\d.]+)"', txt).group(1)
    items = []
    for m in re.finditer(r"<path\b(.*?)/>", txt, re.S):
        a = m.group(1)
        def g(name, default=None):
            mm = re.search(r'android:%s="([^"]*)"' % name, a)
            return mm.group(1) if mm else default
        d = g("pathData")
        if not d:
            continue
        fill = g("fillColor", "#FFFFFFFF")
        if fill in ("#00000000", "#00FFFFFF"):
            fill = "none"
        else:
            fill = "#" + fill[-6:] if fill.startswith("#") and len(fill) == 9 else fill
        stroke = g("strokeColor")
        if stroke:
            stroke = "#" + stroke[-6:]
        sw = g("strokeWidth", "0")
        ft = "evenodd" if (g("fillType") or "").lower() == "evenodd" else "nonzero"
        items.append(dict(d=d, fill=fill, stroke=stroke, sw=sw, rule=ft))
    return vw, vh, items

cells = []
for fname, label in icons:
    vw, vh, items = parse(os.path.join(root, fname))
    def svg(size):
        body = "".join(
            '<path d="%s" fill="%s" fill-rule="%s" stroke="%s" stroke-width="%s" stroke-linejoin="round" stroke-linecap="round"/>' % (
                it["d"], it["fill"], it["rule"], it["stroke"] or "none", it["sw"] if it["stroke"] else "0")
            for it in items)
        return ('<svg width="%d" height="%d" viewBox="0 0 %s %s" xmlns="http://www.w3.org/2000/svg">%s</svg>'
                % (size, size, vw, vh, body))
    cells.append('<div class="cell"><div class="big">%s</div><div class="row">%s%s</div><div class="lab">%s</div></div>'
                 % (svg(132), svg(44), svg(66), html.escape(label)))

page = """<!doctype html><html><head><meta charset="utf-8"><style>
body{margin:0;background:#0B0B0C;font-family:'Microsoft YaHei',sans-serif;}
.grid{display:grid;grid-template-columns:repeat(3,1fr);gap:18px;padding:24px;}
.cell{background:#151517;border-radius:18px;padding:14px;display:flex;flex-direction:column;align-items:center;gap:10px;}
.big{line-height:0;}
.row{display:flex;gap:14px;align-items:center;line-height:0;}
.lab{color:#8A8A90;font-size:13px;margin-top:2px;}
</style></head><body><div class="grid">%s</div></body></html>""" % "".join(cells)

out = r"C:\Users\Administrator\Downloads\work\lp\docs\shots\icons\widget-icons-0.4.8.html"
os.makedirs(os.path.dirname(out), exist_ok=True)
open(out, "w", encoding="utf-8").write(page)
print(out)
