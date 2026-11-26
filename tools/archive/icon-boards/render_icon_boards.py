from PIL import Image, ImageDraw, ImageFilter, ImageFont
import numpy as np
import math, os

OUT = os.path.abspath(os.path.join(os.path.dirname(__file__), '..', '..', 'docs', 'shots', 'icons'))
os.makedirs(OUT, exist_ok=True)

BASE_W, BASE_H = 1800, 1100
SCALE = 2
W, H = BASE_W * SCALE, BASE_H * SCALE
GLYPH_RATIO = 0.53

FONT_CN_MED = r'C:\Windows\Fonts\Noto Sans SC Medium (TrueType).otf'
FONT_CN_BOLD = r'C:\Windows\Fonts\Noto Sans SC Bold (TrueType).otf'
FONT_EN = r'C:\Windows\Fonts\segoeui.ttf'
FONT_EN_BOLD = r'C:\Windows\Fonts\segoeuib.ttf'

def f(size, bold=False, cn=False):
    if cn:
        return ImageFont.truetype(FONT_CN_BOLD if bold else FONT_CN_MED, int(size*SCALE))
    return ImageFont.truetype(FONT_EN_BOLD if bold else FONT_EN, int(size*SCALE))

def rgba(hexs, a=255):
    h = hexs.lstrip('#')
    return (int(h[0:2],16), int(h[2:4],16), int(h[4:6],16), a)

def lerp(a,b,t):
    return tuple(int(a[i]+(b[i]-a[i])*t) for i in range(4))

def linear_gradient(size, top, bottom):
    w,h = size
    arr = np.zeros((h,w,4), dtype=np.uint8)
    for y in range(h):
        t = y/(h-1) if h>1 else 0
        arr[y,:,:] = lerp(top,bottom,t)
    return Image.fromarray(arr, 'RGBA')

def bg_image():
    y,x = np.mgrid[0:H,0:W]
    top = np.array([8,8,11], dtype=float)
    bottom = np.array([1,1,2], dtype=float)
    t = (y/(H-1))[:,:,None]
    arr = top[None,None,:]*(1-t) + bottom[None,None,:]*t
    cx, cy = W*0.78, H*0.10
    d = np.sqrt(((x-cx)/(W*0.8))**2 + ((y-cy)/(H*0.8))**2)
    glow = np.clip(1-d, 0, 1)[:,:,None] * np.array([14,22,38])
    arr = np.clip(arr + glow,0,255).astype(np.uint8)
    img = Image.fromarray(arr, 'RGB').convert('RGBA')
    rng = np.random.default_rng(7)
    noise = rng.normal(0, 0.7, (H, W, 1))
    a = np.array(img, dtype=float)
    a[:,:,:3] = np.clip(a[:,:,:3] + noise, 0, 255)
    return Image.fromarray(a.astype(np.uint8), 'RGBA')

def shape_mask(size, shape='circle', radius=0.46):
    mask = Image.new('L', (size,size), 0)
    d = ImageDraw.Draw(mask)
    if shape == 'circle':
        d.ellipse((0,0,size-1,size-1), fill=255)
    else:
        r = int(size*radius)
        d.rounded_rectangle((0,0,size-1,size-1), radius=r, fill=255)
    return mask

def glyph_mask(kind, gsize, stroke, filled=False):
    S = gsize
    m = Image.new('L', (S,S), 0)
    d = ImageDraw.Draw(m)
    lw = max(2, int(stroke))
    def P(x,y): return (x*S, y*S)
    def line(x1,y1,x2,y2, width=lw, cut=False):
        d.line([P(x1,y1),P(x2,y2)], fill=0 if cut else 255, width=width)
        r = width/2
        for x,y in [(x1,y1),(x2,y2)]:
            d.ellipse((x*S-r, y*S-r, x*S+r, y*S+r), fill=0 if cut else 255)
    def rect(x,y,w,h,r=0.10, width=lw, fill=False, cut=False):
        d.rounded_rectangle((x*S,y*S,(x+w)*S,(y+h)*S), radius=r*S, fill=(0 if cut else 255) if fill else None, outline=None if fill else (0 if cut else 255), width=width)
    def circle(cx,cy,r,width=lw, fill=False, cut=False):
        d.ellipse(((cx-r)*S,(cy-r)*S,(cx+r)*S,(cy+r)*S), outline=(0 if cut else 255) if not fill else None, fill=(0 if cut else 255) if fill else None, width=width)
    def arc(x,y,w,h,start,end,width=lw):
        d.arc((x*S,y*S,(x+w)*S,(y+h)*S), start=start, end=end, fill=255, width=width)
    def poly(points, fill=False, width=lw, cut=False, r=0.0):
        pts=[P(x,y) for x,y in points]
        if fill:
            d.polygon(pts, fill=0 if cut else 255)
            if r > 0:
                for x,y in points:
                    d.ellipse(((x-r)*S,(y-r)*S,((x+r)*S,(y+r)*S)), fill=0 if cut else 255)
        else:
            d.line(pts+[pts[0]], fill=0 if cut else 255, width=width, joint='curve')
            rad = width/2
            for x,y in points:
                d.ellipse((x*S-rad, y*S-rad, x*S+rad, y*S+rad), fill=0 if cut else 255)
    def arc_pts(cx,cy,r,a1,a2,n=12):
        out=[]
        for i in range(n):
            a = math.radians(a1 + (a2-a1)*i/(n-1))
            out.append((cx + r*math.cos(a), cy + r*math.sin(a)))
        return out
    def ell_pts(cx,cy,rx,ry,a1,a2,n=12):
        out=[]
        for i in range(n):
            a = math.radians(a1 + (a2-a1)*i/(n-1))
            out.append((cx + rx*math.cos(a), cy + ry*math.sin(a)))
        return out
    def fan_blade(a):
        outer = arc_pts(0.50,0.52,0.30,a-42,a+42,13)
        inner = arc_pts(0.50,0.52,0.13,a+30,a-30,10)
        return outer + inner

    if kind in ('lock','unlock'):
        rect(0.30,0.46,0.40,0.36,0.11,lw,fill=filled)
        arch = ell_pts(0.50,0.35,0.13,0.11,180,360,11)
        if kind == 'lock':
            shk=[(0.37,0.47),(0.37,0.35)] + arch[1:] + [(0.63,0.47)]
        else:
            shk=[(0.37,0.47),(0.37,0.35)] + arch[1:-1] + [(0.63,0.31)]
        poly(shk, fill=False, width=max(lw,int(lw*1.22)) if filled else lw)
        circle(0.50,0.615,0.043,max(2,int(lw*0.82)),fill=filled,cut=filled)
        line(0.50,0.650,0.50,0.715,max(2,int(lw*0.82)),cut=filled)
    elif kind == 'window':
        outer=[(0.14,0.74),(0.25,0.305),(0.33,0.295),(0.46,0.290),(0.57,0.295),(0.68,0.305),(0.72,0.74)]
        poly(outer, fill=False, width=max(lw,int(lw*1.30)) if filled else lw)
        line(0.48,0.31,0.50,0.735,max(3,int(lw*0.95)))
        line(0.14,0.785,0.72,0.785,max(2,int(lw*0.70)))
        for yy,x1 in ((0.40,0.79),(0.52,0.76),(0.64,0.79)):
            line(x1,yy,0.88,yy,max(2,int(lw*0.80)))
    elif kind == 'climate':
        for a in (-90,30,150):
            poly(fan_blade(a), fill=filled, width=lw, r=0.008 if filled else 0.0)
        circle(0.50,0.52,0.060,lw,fill=filled)
    elif kind == 'find':
        poly([(0.16,0.44),(0.36,0.28),(0.52,0.22),(0.52,0.78),(0.36,0.72),(0.16,0.56)], fill=filled, width=lw, r=0.04 if filled else 0.0)
        arc(0.52,0.30,0.18,0.40,-55,55,lw)
        arc(0.60,0.22,0.26,0.56,-55,55,max(2,int(lw*0.90)))
    elif kind == 'trunk':
        rect(0.18,0.72,0.64,0.08,0.04,lw,fill=filled)
        poly([(0.28,0.52),(0.36,0.34),(0.46,0.30),(0.62,0.30),(0.70,0.36),(0.56,0.52)], fill=False, width=max(lw,int(lw*1.20)) if filled else lw)
        line(0.50,0.665,0.50,0.565,max(2,int(lw*0.90)))
        line(0.42,0.620,0.50,0.562,max(2,int(lw*0.90)))
        line(0.58,0.620,0.50,0.562,max(2,int(lw*0.90)))
    elif kind == 'charge':
        rect(0.16,0.32,0.60,0.36,0.07,lw,fill=filled)
        rect(0.76,0.44,0.08,0.12,0.02,lw,fill=filled)
        bolt=[(0.52,0.36),(0.38,0.54),(0.47,0.54),(0.44,0.66),(0.60,0.48),(0.51,0.48)]
        poly(bolt, fill=True, cut=filled)
    return m

STYLES = {
    'line': {
        'fill_top': (33,36,43,195), 'fill_bottom': (10,11,15,145),
        'inner_glow': (79,139,255,26),
        'specular': (255,255,255,42),
        'rim': (255,255,255,62),
        'glyph_top': (255,255,255,255), 'glyph_bottom': (218,230,246,255),
        'glyph_glow': (255,255,255,22),
        'stroke': 2.0,
        'filled': False,
    },
    'prism': {
        'fill_top': (25,32,45,208), 'fill_bottom': (6,8,14,165),
        'inner_glow': (69,154,255,54),
        'specular': (255,255,255,56),
        'rim': (255,255,255,55),
        'glyph_top': (255,255,255,255), 'glyph_bottom': (177,226,255,255),
        'glyph_glow': (102,200,255,38),
        'stroke': 2.2,
        'filled': False,
    },
    'soft': {
        'fill_top': (82,86,96,210), 'fill_bottom': (28,29,34,180),
        'inner_glow': (215,226,244,28),
        'specular': (255,255,255,66),
        'rim': (255,255,255,108),
        'glyph_top': (255,255,255,235), 'glyph_bottom': (205,216,231,232),
        'glyph_glow': (215,228,246,24),
        'stroke': 2.4,
        'filled': True,
    },
}

def glass_tile(kind, size, style, shape='circle'):
    size = int(size)
    pad = int(size*0.42)
    T = size + pad*2
    tile = Image.new('RGBA',(T,T),(0,0,0,0))
    c = T/2
    mask = shape_mask(size, shape, radius=0.40 if shape!='circle' else 0.46)
    mask_full = Image.new('L',(T,T),0)
    mask_full.paste(mask,(pad,pad))

    st = STYLES[style]
    sh = Image.new('RGBA',(T,T),(0,0,0,0))
    ds = ImageDraw.Draw(sh)
    ds.ellipse((pad+size*0.04, pad+size*0.10, pad+size*0.96, pad+size*1.02), fill=(0,0,0,135))
    sh = sh.filter(ImageFilter.GaussianBlur(int(size*0.11)))
    tile = Image.alpha_composite(tile, sh)

    fill = linear_gradient((size,size), st['fill_top'], st['fill_bottom'])
    fill.putalpha(Image.composite(fill.getchannel('A'), Image.new('L',(size,size),0), mask))
    tile.paste(fill, (pad,pad), fill)

    glow = Image.new('RGBA',(T,T),(0,0,0,0))
    gd = ImageDraw.Draw(glow)
    gd.ellipse((pad-size*0.10, pad+size*0.45, pad+size*1.10, pad+size*1.12), fill=st['inner_glow'])
    glow = glow.filter(ImageFilter.GaussianBlur(int(size*0.16)))
    glow.putalpha(Image.composite(glow.getchannel('A'), Image.new('L',(T,T),0), mask_full))
    tile = Image.alpha_composite(tile, glow)

    # narrow top specular
    spec = Image.new('RGBA',(T,T),(0,0,0,0))
    sd = ImageDraw.Draw(spec)
    sw, shh = int(size*0.58), int(size*0.15)
    sx, sy = int(c - sw/2), int(pad + size*0.055)
    sd.ellipse((sx, sy, sx+sw, sy+shh), fill=st['specular'])
    spec = spec.rotate(-18, resample=Image.BICUBIC, center=(c, pad+size*0.30))
    spec = spec.filter(ImageFilter.GaussianBlur(int(size*0.04)))
    spec.putalpha(Image.composite(spec.getchannel('A'), Image.new('L',(T,T),0), mask_full))
    tile = Image.alpha_composite(tile, spec)

    # crisp top-left rim light
    edge = Image.new('RGBA',(T,T),(0,0,0,0))
    ed = ImageDraw.Draw(edge)
    ed.arc((pad+3,pad+3,pad+size-4,pad+size-4), start=198, end=322, fill=(255,255,255,74), width=max(2,int(size*0.018)))
    edge = edge.filter(ImageFilter.GaussianBlur(int(size*0.012)))
    edge.putalpha(Image.composite(edge.getchannel('A'), Image.new('L',(T,T),0), mask_full))
    tile = Image.alpha_composite(tile, edge)

    glint = Image.new('RGBA',(T,T),(0,0,0,0))
    qd = ImageDraw.Draw(glint)
    qd.ellipse((pad+size*0.18, pad+size*0.13, pad+size*0.35, pad+size*0.21), fill=(255,255,255,56))
    glint = glint.filter(ImageFilter.GaussianBlur(int(size*0.022)))
    glint.putalpha(Image.composite(glint.getchannel('A'), Image.new('L',(T,T),0), mask_full))
    tile = Image.alpha_composite(tile, glint)

    rim = Image.new('RGBA',(T,T),(0,0,0,0))
    rd = ImageDraw.Draw(rim)
    if style == 'prism':
        colors = [(125,220,255,112),(255,255,255,82),(183,155,255,108),(90,140,255,92)]
        arcs = [(190,330),(330,30),(30,160),(160,190)]
        for col,(a,b) in zip(colors, arcs):
            rd.arc((pad+2,pad+2,pad+size-3,pad+size-3), start=a, end=b, fill=col, width=max(2,int(size*0.014)))
        bloom = rim.filter(ImageFilter.GaussianBlur(int(size*0.045)))
        bloom.putalpha(Image.composite(bloom.getchannel('A'), Image.new('L',(T,T),0), mask_full))
        tile = Image.alpha_composite(tile, bloom)
    else:
        rd.arc((pad+2,pad+2,pad+size-3,pad+size-3), start=0, end=360, fill=st['rim'], width=max(2,int(size*0.012)))
        if style == 'soft':
            rd.arc((pad+8,pad+8,pad+size-9,pad+size-9), start=185, end=355, fill=(255,255,255,40), width=max(2,int(size*0.015)))
    tile = Image.alpha_composite(tile, rim)

    ish = Image.new('RGBA',(T,T),(0,0,0,0))
    idr = ImageDraw.Draw(ish)
    idr.arc((pad+size*0.02,pad+size*0.02,pad+size*0.98,pad+size*0.98), start=20, end=160, fill=(0,0,0,75), width=int(size*0.045))
    ish = ish.filter(ImageFilter.GaussianBlur(int(size*0.07)))
    ish.putalpha(Image.composite(ish.getchannel('A'), Image.new('L',(T,T),0), mask_full))
    tile = Image.alpha_composite(tile, ish)

    gs = int(size*GLYPH_RATIO)
    gm = glyph_mask(kind, gs, st['stroke']*SCALE, st.get('filled', False))
    gsh = Image.new('RGBA',(T,T),(0,0,0,0))
    gsh.paste((0,0,0,110), (int(c-gs/2), int(c-gs/2+size*0.018)), gm)
    gsh = gsh.filter(ImageFilter.GaussianBlur(int(size*0.026)))
    tile = Image.alpha_composite(tile, gsh)
    if st['glyph_glow']:
        gg = Image.new('RGBA',(T,T),(0,0,0,0))
        gg.paste(st['glyph_glow'], (int(c-gs/2), int(c-gs/2)), gm)
        gg = gg.filter(ImageFilter.GaussianBlur(int(size*0.045)))
        tile = Image.alpha_composite(tile, gg)
    gl = Image.new('RGBA',(T,T),(0,0,0,0))
    col = linear_gradient((gs,gs), st['glyph_top'], st['glyph_bottom'])
    col.putalpha(gm)
    gl.paste(col, (int(c-gs/2), int(c-gs/2)), col)
    tile = Image.alpha_composite(tile, gl)
    return tile

def paste_center(board, tile, cx, cy):
    board.alpha_composite(tile, (int(cx*SCALE - tile.width/2), int(cy*SCALE - tile.height/2)))

def draw_text(draw, xy, text, font, fill, anchor='la'):
    draw.text((xy[0]*SCALE, xy[1]*SCALE), text, font=font, fill=fill, anchor=anchor)

def draw_header(board, idx, cn_title, en_title, cn_sub):
    d = ImageDraw.Draw(board)
    draw_text(d, (90, 58), 'MILAN / B01', f(14,False), (133,137,146,255))
    draw_text(d, (90, 88), 'CAR CONTROL ICON SYSTEM', f(14,False), (82,86,96,255))
    draw_text(d, (90, 140), f'{idx:02d}  {cn_title}', f(52, True, True), (244,246,250,255))
    draw_text(d, (92, 208), f'{en_title}  /  {cn_sub}', f(15,False,cn=True), (137,142,153,255))
    draw_text(d, (1710, 66), 'GLYPH V2 / LIQUID GLASS', f(13,False), (111,117,129,255), 'ra')
    draw_text(d, (1710, 92), '3 MATERIALS · 2026.11', f(11,False), (74,79,90,255), 'ra')
    d.line((90*SCALE, 244*SCALE, 1710*SCALE, 244*SCALE), fill=(255,255,255,28), width=max(1,SCALE))

def draw_icon_tile(board, kind, label, en, cx, cy, style):
    tile = glass_tile(kind, 220*SCALE, style, 'circle')
    paste_center(board, tile, cx, cy)
    d = ImageDraw.Draw(board)
    draw_text(d, (cx, cy+134), label, f(22, True, True), (240,242,247,255), 'ma')
    draw_text(d, (cx, cy+164), en, f(10,False), (119,124,136,255), 'ma')

def draw_widget(board, style):
    d = ImageDraw.Draw(board)
    x, y, w, h = 1200, 300, 520, 250
    draw_text(d, (1200, 252), 'WIDGET / 4×2', f(13,False), (126,131,143,255))
    card = Image.new('RGBA',(w*SCALE,h*SCALE),(0,0,0,0))
    cd = ImageDraw.Draw(card)
    cd.rounded_rectangle((0,0,w*SCALE-1,h*SCALE-1), radius=int(28*SCALE), fill=(11,12,16,255), outline=(255,255,255,30), width=max(1,SCALE))
    board.alpha_composite(card, (x*SCALE,y*SCALE))
    draw_text(d, (1230, 326), '489', f(30, True), (255,255,255,255))
    draw_text(d, (1274, 334), 'km', f(12,False), (151,155,166,255))
    draw_text(d, (1692, 326), '未上锁', f(12,True,True), (183,188,199,255), 'ra')
    draw_text(d, (1692, 350), '控车 18:05', f(10,False,cn=True), (100,105,117,255), 'ra')
    kinds = [('lock','锁车'),('window','车窗'),('climate','空调'),('find','寻车')]
    xs = [1245, 1365, 1485, 1605]
    for (kind,label), ax in zip(kinds,xs):
        t = glass_tile(kind, 70*SCALE, style, 'squircle')
        paste_center(board, t, ax, 408)
        draw_text(d, (ax, 462), label, f(13,True,True), (222,225,233,255), 'ma')

def draw_micro(board, style):
    d = ImageDraw.Draw(board)
    draw_text(d, (1200, 620), '24 DP READABILITY', f(12,False), (116,121,133,255))
    kinds = ['lock','window','climate','find']
    labels = ['车锁','车窗','空调','寻车']
    for i,(k,l) in enumerate(zip(kinds,labels)):
        cx = 1235 + i*105
        gs = 30*SCALE
        gm = glyph_mask(k, gs, 2.2*SCALE, STYLES[style].get('filled', False))
        gl = Image.new('RGBA',(gs,gs),(0,0,0,0))
        gl.paste((235,242,250,255), (0,0), gm)
        board.alpha_composite(gl, (int(cx*SCALE-gs/2), int(674*SCALE-gs/2)))
        draw_text(d, (cx, 706), l, f(10,False,cn=True), (113,118,130,255), 'ma')
    draw_text(d, (1200, 770), 'Glass stays in the container; the glyph stays legible.', f(11,False), (92,97,108,255))

def draw_footer(board):
    d = ImageDraw.Draw(board)
    d.line((90*SCALE, 1004*SCALE, 1710*SCALE, 1004*SCALE), fill=(255,255,255,20), width=max(1,SCALE))
    draw_text(d, (90, 1038), 'MILAN · B01  /  ICON DIRECTION', f(11,False), (88,93,104,255))
    draw_text(d, (1710, 1038), 'GLYPH V2  ·  HOME 76 DP  ·  WIDGET 48 DP  ·  VECTOR FIRST', f(10,False), (88,93,104,255), 'ra')

def make_board(style, idx, cn_title, en_title, cn_sub):
    board = bg_image()
    draw_header(board, idx, cn_title, en_title, cn_sub)
    icons = [
        ('lock','车锁','LOCK'), ('window','车窗','WINDOW'), ('climate','空调','CLIMATE'),
        ('find','寻车','FIND'), ('trunk','后备箱','TRUNK'), ('charge','充电','CHARGE')
    ]
    coords = [(240,392),(600,392),(960,392),(240,760),(600,760),(960,760)]
    for (kind,label,en),(cx,cy) in zip(icons,coords):
        draw_icon_tile(board, kind, label, en, cx, cy, style)
    draw_widget(board, style)
    draw_micro(board, style)
    draw_footer(board)
    board = board.resize((BASE_W, BASE_H), Image.LANCZOS)
    path = os.path.join(OUT, f'{idx:02d}-{style}.png')
    board.convert('RGB').save(path, quality=96)
    print(path, os.path.getsize(path))

if __name__ == '__main__':
    make_board('line', 1, '玻璃线稿', 'GLASS LINE', '新图形 · 轻透克制、最接近现有界面')
    make_board('prism', 2, '液态棱镜', 'LIQUID PRISM', '新图形 · 冷色折射、最接近 iOS 26')
    make_board('soft', 3, '软玻璃实体', 'SOFT GLASS', '新图形 · 更厚更实体、更易点击')
