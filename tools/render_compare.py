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
        return "none" if c == "none" else color
    body = "".join('<path d="%s" fill="%s" fill-rule="%s" stroke="%s" stroke-width="%s" stroke-linejoin="round" stroke-linecap="round"/>' % (d, col(f), r, col(s) if s else "none", sw if s else "0") for d,f,s,sw,r in items)
    return '<svg width="%d" height="%d" viewBox="0 0 %s %s" xmlns="http://www.w3.org/2000/svg">%s</svg>' % (size, size, vw, vh, body)

tiles = [("ic_tesla_unlock.xml","解锁"),("ic_tesla_climate.xml","开空调"),("ic_tesla_trunk_closed.xml","开后备箱"),("ic_tesla_horn.xml","寻车")]

home = "".join('<div class="homeTile">%s</div>' % svg(f, 72) for f,l in tiles)
wid = "".join('<div class="wTile"><div>%s</div><div class="wLab">%s</div></div>' % (svg(f, 72), html.escape(l)) for f,l in tiles)

page = """<!doctype html><html><head><meta charset="utf-8"><style>
body{margin:0;background:#0B0B0C;font-family:'Microsoft YaHei';}
.wrap{padding:30px 42px;display:flex;flex-direction:column;gap:26px;}
.h{color:#6E6E73;font-size:22px;margin-bottom:8px;}
.homeRow{display:flex;gap:0;width:768px;justify-content:space-between}
.homeTile{width:192px;height:192px;display:flex;align-items:center;justify-content:center;}
.wRow{display:flex;width:666px;justify-content:space-between;align-items:center;padding:0 6px;}
.wTile{width:150px;height:156px;display:flex;flex-direction:column;align-items:center;justify-content:center;gap:8px;}
.wLab{font-size:27px;color:#8A8A90;}
</style></head><body><div class="wrap">
<div><div class="h">首页快捷行（64dp 格 / 24dp 图标 / 次级灰）</div><div class="homeRow">%s</div></div>
<div><div class="h">小组件动作行（50×52dp / 24dp 图标 / 同样的灰 + 9sp 动作名）</div><div class="wRow">%s</div></div>
</div></body></html>""" % (home, wid)

open(r"C:\Users\Administrator\Downloads\work\lp\docs\shots\icons\widget-vs-home-0.4.9.html","w",encoding="utf-8").write(page)
print("ok")
