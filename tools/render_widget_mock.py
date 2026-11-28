import re, os, html

root = r"C:\Users\Administrator\Downloads\work\lp\app\src\main\res\drawable"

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
        if not d: continue
        fill = g("fillColor", "#FFFFFFFF")
        fill = "none" if fill in ("#00000000", "#00FFFFFF") else "#" + fill[-6:]
        stroke = g("strokeColor")
        stroke = ("#" + stroke[-6:]) if stroke else None
        sw = g("strokeWidth", "0")
        ft = "evenodd" if (g("fillType") or "").lower() == "evenodd" else "nonzero"
        items.append((d, fill, stroke, sw, ft))
    return vw, vh, items

def svg(fname, size, color="#8A8A90"):
    vw, vh, items = parse(os.path.join(root, fname))
    def col(c):
        if c == "none": return "none"
        return color
    body = "".join('<path d="%s" fill="%s" fill-rule="%s" stroke="%s" stroke-width="%s" stroke-linejoin="round" stroke-linecap="round"/>' % (d, col(f), r, col(s) if s else "none", sw if s else "0") for d,f,s,sw,r in items)
    return '<svg width="%d" height="%d" viewBox="0 0 %s %s" xmlns="http://www.w3.org/2000/svg">%s</svg>' % (size, size, vw, vh, body)

# 3x scale mock: tile 50x52dp -> 150x156px, icon 22dp -> 66px, label 9sp -> 27px
tiles = [
    ("ic_tesla_unlock.xml", "解锁", "#F2F2F4"),
    ("ic_tesla_climate.xml", "开空调", "#8A8A90"),
    ("ic_tesla_trunk_closed.xml", "开后备箱", "#8A8A90"),
    ("ic_tesla_horn.xml", "寻车", "#8A8A90"),
]
row = "".join('<div class="tile"><div class="ico">%s</div><div class="lab">%s</div></div>' % (svg(f, 66, c), html.escape(l)) for f,l,c in tiles)
page = """<!doctype html><html><head><meta charset="utf-8"><style>
body{margin:0;background:#0B0B0C;}
.card{width:750px;height:444px;background:#0B0B0C;padding:12px 42px;box-sizing:border-box;display:flex;flex-direction:column;justify-content:center;gap:12px;}
.top{display:flex;justify-content:space-between;align-items:flex-start}
.km{color:#F2F2F4;font:bold 90px 'Microsoft YaHei'}
.km small{font-size:42px;color:#6E6E73;font-weight:500}
.meta{text-align:right;color:#6E6E73;font:27px 'Microsoft YaHei'}
.bar{height:9px;background:#232326;border-radius:6px}
.row{display:flex;justify-content:space-between;align-items:center;margin-top:6px}
.tile{width:150px;height:156px;display:flex;flex-direction:column;align-items:center;justify-content:center;gap:6px;}
.lab{font:27px 'Microsoft YaHei';color:#8A8A90}
</style></head><body>
<div class="card">
 <div class="top"><div class="km">502 <small>km</small></div><div class="meta">车况 13:41<br>已上锁<br>后备箱已关 · 空调关</div></div>
 <div class="bar"></div>
 <div class="row">%s</div>
</div></body></html>""" % row
out = r"C:\Users\Administrator\Downloads\work\lp\docs\shots\icons\widget-mock-0.4.8.html"
open(out, "w", encoding="utf-8").write(page)
print(out)
