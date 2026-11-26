from PIL import Image, ImageDraw, ImageFilter
import os, math
import render_icon_boards as base

OUT = base.OUT
BASE_W, BASE_H = base.BASE_W, base.BASE_H
SCALE = base.SCALE

base.GLYPH_RATIO = 0.60
base.STYLES['solid'] = {
    'fill_top': (52,58,70,205), 'fill_bottom': (10,12,16,160),
    'inner_glow': (94,174,255,62),
    'specular': (255,255,255,74),
    'rim': (255,255,255,96),
    'glyph_top': (255,255,255,255), 'glyph_bottom': (226,240,255,255),
    'glyph_glow': (150,215,255,34),
    'stroke': 2.2,
    'filled': True,
}
base.STYLES['tesla'] = {
    'fill_top': (64,66,72,210), 'fill_bottom': (32,34,40,185),
    'inner_glow': (180,190,205,18),
    'specular': (255,255,255,60),
    'rim': (255,255,255,80),
    'glyph_top': (255,255,255,255), 'glyph_bottom': (245,247,250,255),
    'glyph_glow': (255,255,255,20),
    'stroke': 2.2,
    'filled': True,
}
base.STYLES['tesla_accent'] = {
    'fill_top': (78,105,135,210), 'fill_bottom': (30,40,52,185),
    'inner_glow': (120,200,255,45),
    'specular': (255,255,255,64),
    'rim': (190,230,255,95),
    'glyph_top': (255,255,255,255), 'glyph_bottom': (245,250,255,255),
    'glyph_glow': (170,225,255,24),
    'stroke': 2.2,
    'filled': True,
}
TINTS = {
    'lock': (150,205,255),
    'window': (105,215,255),
    'climate': (160,220,255),
    'find': (255,205,120),
    'trunk': (205,180,255),
    'charge': (130,255,180),
}

def make_tint_style(kind):
    tint = TINTS[kind]
    top = base.lerp((52,58,70,205), (*tint,205), 0.18)
    bottom = base.lerp((10,12,16,160), (*tint,160), 0.28)
    return {
        'fill_top': top, 'fill_bottom': bottom,
        'inner_glow': (*tint,86),
        'specular': (255,255,255,74),
        'rim': (*tint,128),
        'glyph_top': (255,255,255,255), 'glyph_bottom': (232,244,255,255),
        'glyph_glow': (*tint,38),
        'stroke': 2.2,
        'filled': True,
    }

for k in TINTS:
    base.STYLES['solid_'+k] = make_tint_style(k)

def rr_points(x, y, w, h, r, n=8):
    r = min(r, w/2, h/2)
    if r <= 0:
        return [(x,y),(x+w,y),(x+w,y+h),(x,y+h),(x,y)]
    pts=[]
    def arc(cx,cy,a1,a2):
        for i in range(n+1):
            a=math.radians(a1+(a2-a1)*i/n)
            pts.append((cx+r*math.cos(a),cy+r*math.sin(a)))
    pts.append((x+r,y))
    pts.append((x+w-r,y))
    arc(x+w-r,y+r,-90,0)
    pts.append((x+w,y+h-r))
    arc(x+w-r,y+h-r,0,90)
    pts.append((x+r,y+h))
    arc(x+r,y+h-r,90,180)
    pts.append((x,y+r))
    arc(x+r,y+r,180,270)
    pts.append(pts[0])
    return pts

class Path:
    def __init__(self):
        self.points=[]
    def move(self,x,y):
        self.points=[(x,y)]; return self
    def line(self,x,y):
        self.points.append((x,y)); return self
    def cubic(self,x1,y1,x2,y2,x3,y3,n=18):
        x0,y0=self.points[-1]
        for i in range(1,n+1):
            t=i/n; u=1-t
            x=u*u*u*x0+3*u*u*t*x1+3*u*t*t*x2+t*t*t*x3
            y=u*u*u*y0+3*u*u*t*y1+3*u*t*t*y2+t*t*t*y3
            self.points.append((x,y))
        return self
    def close(self):
        if self.points:
            self.points.append(self.points[0])
        return self
    def pts(self):
        return self.points

def draw_fill(d, pts, S, color=255):
    d.polygon([(x/24*S, y/24*S) for x,y in pts], fill=color)

def arc_points(cx,cy,r,a1,a2,n=12):
    out=[]
    for i in range(n):
        a=math.radians(a1+(a2-a1)*i/(n-1))
        out.append((cx+r*math.cos(a),cy+r*math.sin(a)))
    return out

def draw_stroke(d, pts, S, width=2.2, color=255):
    w=max(2,int(round(width/24*S)))
    pix=[(x/24*S, y/24*S) for x,y in pts]
    for i in range(len(pix)-1):
        d.line([pix[i],pix[i+1]], fill=color, width=w, joint='curve')
    r=w/2
    for x,y in pix:
        d.ellipse((x-r,y-r,x+r,y+r), fill=color)

def glyph_mask(kind, gsize, stroke, filled=False):
    SS=4
    S=gsize*SS
    m=Image.new('L',(S,S),0)
    d=ImageDraw.Draw(m)
    solid = filled

    if kind in ('lock','unlock'):
        body=rr_points(7.0,10.8,10.0,9.2,3.0)
        if solid:
            draw_fill(d,body,S)
        else:
            draw_stroke(d,body,S,2.2)
        shk=Path().move(9.2,11.4).line(9.2,8.6)
        shk.cubic(9.2,5.6,11.0,4.2,12.0,4.2,18)
        shk.cubic(13.0,4.2,14.8,5.6,14.8,8.6,18)
        if kind=='lock':
            shk.line(14.8,11.4)
        else:
            shk.cubic(14.8,8.6,15.6,7.2,15.6,6.4,12)
        draw_stroke(d,shk.pts(),S,2.7 if solid else 2.2)
        # keyhole
        circle=Path().move(13.2,14.2)
        for i in range(1,25):
            a=math.radians(360*i/24)
            circle.line(12+1.2*math.cos(a),14.2+1.2*math.sin(a))
        if solid:
            draw_fill(d,circle.pts(),S,0)
            draw_fill(d,rr_points(11.4,15.0,1.2,2.4,0.6),S,0)
        else:
            draw_stroke(d,circle.pts(),S,2.0)
            draw_stroke(d,Path().move(12,15.2).line(12,17.4).pts(),S,2.0)

    elif kind == 'window':
        door=Path().move(5.0,20.2).line(5.0,12.6)
        door.cubic(5.0,10.2,6.8,8.6,9.4,8.6,18)
        door.line(14.6,8.6)
        door.cubic(17.2,8.6,19.0,10.2,19.0,12.6,18)
        door.line(19.0,20.2).line(5.0,20.2)
        win=Path().move(7.2,12.6).line(7.2,11.6)
        win.cubic(7.2,10.6,8.0,9.9,9.2,9.9,14)
        win.line(14.8,9.9)
        win.cubic(16.0,9.9,16.8,10.6,16.8,11.6,14)
        win.line(16.8,12.6).line(7.2,12.6)
        handle=rr_points(13.2,15.0,3.0,1.2,0.6)
        if solid:
            draw_fill(d,door.pts(),S)
            draw_fill(d,win.pts(),S,0)
            draw_fill(d,handle,S,0)
        else:
            draw_stroke(d,door.pts(),S,2.2)
            draw_stroke(d,win.pts(),S,2.0)
            draw_stroke(d,handle,S,2.0)

    elif kind == 'windowcar':
        outer=Path().move(8.0,6.6).line(16.6,6.6)
        outer.cubic(17.4,6.6,18.0,7.2,18.1,8.0,10)
        outer.line(19.6,16.8).line(5.0,16.8)
        outer.cubic(5.6,10.0,6.4,7.2,7.4,6.6,10)
        outer.close()
        inner=Path().move(9.4,7.9).line(15.6,7.9)
        inner.cubic(16.2,7.9,16.6,8.4,16.7,9.0,8)
        inner.line(17.8,15.5).line(6.8,15.5)
        inner.cubic(7.2,10.0,7.8,8.4,8.6,7.9,8)
        inner.close()
        pillar=rr_points(11.2,7.4,1.6,8.4,0.6)
        sill=rr_points(5.2,16.9,14.2,1.4,0.7)
        if solid:
            draw_fill(d,outer.pts(),S)
            draw_fill(d,inner.pts(),S,0)
            draw_fill(d,pillar,S)
            draw_fill(d,sill,S)
        else:
            draw_stroke(d,outer.pts(),S,2.2)
            draw_stroke(d,inner.pts(),S,2.0)
            draw_stroke(d,pillar,S,2.0)
            draw_stroke(d,sill,S,2.0)

    elif kind == 'fan4':
        for a in (45,135,225,315):
            outer=arc_points(12,12,9.4,a-42,a+30,14)
            inner=arc_points(12,12,1.8,a+26,a-26,10)
            blade=outer+inner
            if solid:
                draw_fill(d,blade,S)
            else:
                draw_stroke(d,blade,S,2.2)
    elif kind == 'climate':
        cx,cy=12.0,12.0
        for k in range(6):
            a=math.radians(90+k*60)
            ux,uy=math.cos(a),math.sin(a)
            arm=Path().move(cx+2.3*ux,cy+2.3*uy).line(cx+9.4*ux,cy+9.4*uy)
            draw_stroke(d,arm.pts(),S,2.4 if solid else 2.2)
            bx,by=cx+6.7*ux,cy+6.7*uy
            for s in (-1,1):
                ba=a+s*math.radians(40)
                branch=Path().move(bx,by).line(bx+2.7*math.cos(ba),by+2.7*math.sin(ba))
                draw_stroke(d,branch.pts(),S,1.7)
        if solid:
            draw_fill(d,rr_points(10.7,10.7,2.6,2.6,1.3),S)
        else:
            draw_stroke(d,rr_points(10.7,10.7,2.6,2.6,1.3),S,1.9)

    elif kind == 'horn':
        p=Path().move(4.8,10.8)
        p.cubic(6.2,9.4,8.4,8.6,10.4,8.0,16)
        p.line(17.4,5.2)
        p.cubic(18.2,4.9,18.9,5.5,18.9,6.3,12)
        p.line(18.9,17.7)
        p.cubic(18.9,18.5,18.2,19.1,17.4,18.8,12)
        p.line(10.4,16.0)
        p.cubic(8.4,15.4,6.2,14.6,4.8,13.2,16)
        p.cubic(4.4,13.0,4.4,11.0,4.8,10.8,10)
        if solid:
            draw_fill(d,p.pts(),S)
        else:
            draw_stroke(d,p.pts(),S,2.2)
        w1=Path().move(19.6,9.0).cubic(21.2,10.2,21.2,13.8,19.6,15.0)
        w2=Path().move(20.9,6.8).cubic(23.0,8.6,23.0,15.4,20.9,17.2)
        draw_stroke(d,w1.pts(),S,1.7)
        draw_stroke(d,w2.pts(),S,1.7)
        if solid:
            draw_fill(d,rr_points(15.9,18.2,2.6,2.6,1.3),S)
            draw_fill(d,rr_points(16.4,18.7,1.6,1.6,0.8),S,0)
        else:
            draw_stroke(d,rr_points(15.9,18.2,2.6,2.6,1.3),S,1.8)
    elif kind == 'find':
        bow=rr_points(4.0,8.4,6.8,6.8,3.4)
        hole=rr_points(5.8,10.2,3.2,3.2,1.6)
        shaft=rr_points(10.2,10.7,9.4,2.4,1.0)
        tooth1=rr_points(15.2,13.0,1.2,2.2,0.4)
        tooth2=rr_points(17.4,13.0,1.2,1.8,0.4)
        if solid:
            draw_fill(d,bow,S)
            draw_fill(d,hole,S,0)
            draw_fill(d,shaft,S)
            draw_fill(d,tooth1,S)
            draw_fill(d,tooth2,S)
        else:
            draw_stroke(d,bow,S,2.2)
            draw_stroke(d,hole,S,1.9)
            draw_stroke(d,shaft,S,2.2)
            draw_stroke(d,tooth1,S,1.8)
            draw_stroke(d,tooth2,S,1.8)
        w1=Path().move(15.0,7.6).cubic(17.0,8.2,17.0,9.6,15.0,10.2)
        w2=Path().move(17.2,5.8).cubic(20.2,7.2,20.2,10.8,17.2,12.2)
        draw_stroke(d,w1.pts(),S,1.7)
        draw_stroke(d,w2.pts(),S,1.7)

    elif kind == 'trunkcar':
        body=Path().move(4.0,16.8).line(4.8,13.2)
        body.cubic(5.4,11.4,6.4,10.2,7.8,9.6,10)
        body.line(11.8,8.4)
        body.cubic(13.8,8.2,15.2,8.8,16.4,9.8,10)
        body.line(18.6,12.6).line(19.4,16.8)
        body.line(17.0,18.2).line(6.8,18.2).close()
        win=Path().move(8.8,10.4).line(11.8,9.3).line(15.0,9.6).line(15.6,11.8).line(9.4,12.2).close()
        wheel1=arc_points(7.4,17.2,1.9,0,360,28)
        wheel2=arc_points(16.6,17.2,1.9,0,360,28)
        tail=rr_points(17.8,14.2,1.0,1.6,0.3)
        hatch=Path().move(17.0,10.0).line(21.4,6.2).line(22.0,7.6).line(19.2,13.0).close()
        if solid:
            draw_fill(d,body.pts(),S)
            draw_fill(d,win.pts(),S,0)
            draw_fill(d,wheel1,S,0)
            draw_fill(d,wheel2,S,0)
            draw_fill(d,tail,S,0)
            draw_fill(d,hatch.pts(),S)
        else:
            draw_stroke(d,body.pts(),S,2.2)
            draw_stroke(d,win.pts(),S,2.0)
            draw_stroke(d,wheel1,S,1.8)
            draw_stroke(d,wheel2,S,1.8)
            draw_stroke(d,tail,S,1.8)
            draw_stroke(d,hatch.pts(),S,2.2)

    elif kind == 'bolt':
        pts=[(14.9,3.2),(6.6,13.2),(11.1,13.2),(9.5,20.8),(17.8,10.2),(13.3,10.2),(14.9,3.2)]
        if solid:
            draw_fill(d,pts,S)
        else:
            draw_stroke(d,pts,S,2.4)

    elif kind == 'trunk':
        body=rr_points(4.8,10.4,14.4,9.0,2.4)
        lid=rr_points(4.8,5.0,14.4,4.2,2.4)
        seam=rr_points(6.4,13.4,11.2,1.0,0.5)
        if solid:
            draw_fill(d,body,S)
            draw_fill(d,lid,S)
            draw_fill(d,seam,S,0)
        else:
            draw_stroke(d,body,S,2.2)
            draw_stroke(d,lid,S,2.2)
            draw_stroke(d,seam,S,1.8)

    elif kind == 'charge':
        bat=rr_points(3.6,7.0,14.4,10.0,3.0)
        term=rr_points(18.0,10.2,2.4,3.6,1.0)
        bolt=[(13.4,8.2),(8.8,13.2),(11.2,13.2),(10.2,15.8),(14.8,10.8),(12.4,10.8),(13.4,8.2)]
        if solid:
            draw_fill(d,bat,S)
            draw_fill(d,term,S)
            draw_fill(d,bolt,S,0)
        else:
            draw_stroke(d,bat,S,2.2)
            draw_stroke(d,term,S,2.0)
            draw_fill(d,bolt,S)

    return m.resize((gsize,gsize), Image.LANCZOS)

# monkeypatch the renderer used by glass_tile
base.glyph_mask = glyph_mask

def draw_header(board, idx, title, en, sub, tag='SOLID'):
    d=ImageDraw.Draw(board)
    base.draw_text(d,(90,58),'MILAN / B01',base.f(14,False),(133,137,146,255))
    base.draw_text(d,(90,88),'CAR CONTROL ICON SYSTEM',base.f(14,False),(82,86,96,255))
    base.draw_text(d,(90,140),f'{idx:02d}  {title}',base.f(52,True,True),(244,246,250,255))
    base.draw_text(d,(92,208),f'{en}  /  {sub}',base.f(15,False,cn=True),(137,142,153,255))
    base.draw_text(d,(1710,66),f'GLYPH V4 / {tag}',base.f(13,False),(111,117,129,255),'ra')
    base.draw_text(d,(1710,92),'ONE SYSTEM · 2026.11',base.f(11,False),(74,79,90,255),'ra')
    d.line((90*SCALE,244*SCALE,1710*SCALE,244*SCALE),fill=(255,255,255,28),width=max(1,SCALE))

def draw_icon_tile(board, kind, label, en, cx, cy, style='solid'):
    tile=base.glass_tile(kind,220*SCALE,style,'circle')
    base.paste_center(board,tile,cx,cy)
    d=ImageDraw.Draw(board)
    base.draw_text(d,(cx,cy+134),label,base.f(22,True,True),(240,242,247,255),'ma')
    base.draw_text(d,(cx,cy+164),en,base.f(10,False),(119,124,136,255),'ma')

def draw_widget(board, tinted=False, tesla=False, accent=False):
    d=ImageDraw.Draw(board)
    x,y,w,h=1200,300,520,250
    base.draw_text(d,(1200,252),'WIDGET / 4×2',base.f(13,False),(126,131,143,255))
    card=Image.new('RGBA',(w*SCALE,h*SCALE),(0,0,0,0))
    cd=ImageDraw.Draw(card)
    cd.rounded_rectangle((0,0,w*SCALE-1,h*SCALE-1),radius=int(28*SCALE),fill=(11,12,16,255),outline=(255,255,255,30),width=max(1,SCALE))
    board.alpha_composite(card,(x*SCALE,y*SCALE))
    base.draw_text(d,(1230,326),'489',base.f(30,True),(255,255,255,255))
    base.draw_text(d,(1274,334),'km',base.f(12,False),(151,155,166,255))
    base.draw_text(d,(1692,326),'未上锁',base.f(12,True,True),(183,188,199,255),'ra')
    base.draw_text(d,(1692,350),'控车 18:05',base.f(10,False,cn=True),(100,105,117,255),'ra')
    kinds=[('lock','锁车'),('windowcar','车窗'),('fan4','空调'),('horn','寻车')] if tesla else [('lock','锁车'),('window','车窗'),('climate','空调'),('find','寻车')]
    xs=[1245,1365,1485,1605]
    for (kind,label),ax in zip(kinds,xs):
        style='tesla_accent' if accent else ('tesla' if tesla else ('solid_'+kind if tinted else 'solid'))
        t=base.glass_tile(kind,70*SCALE,style,'squircle')
        base.paste_center(board,t,ax,408)
        base.draw_text(d,(ax,462),label,base.f(13,True,True),(222,225,233,255),'ma')

def draw_micro(board, tesla=False):
    d=ImageDraw.Draw(board)
    base.draw_text(d,(1200,620),'24 DP READABILITY / ALL 6',base.f(12,False),(116,121,133,255))
    kinds=[('lock','车锁'),('windowcar','车窗'),('fan4','空调'),('horn','寻车'),('trunkcar','后备箱'),('bolt','充电')] if tesla else [('lock','车锁'),('window','车窗'),('climate','空调'),('find','寻车'),('trunk','后备箱'),('charge','充电')]
    for i,(k,l) in enumerate(kinds):
        cx=1210+i*82
        gs=26*SCALE
        gm=glyph_mask(k,gs,2.2*SCALE,True)
        gl=Image.new('RGBA',(gs,gs),(0,0,0,0))
        gl.paste((235,242,250,255),(0,0),gm)
        board.alpha_composite(gl,(int(cx*SCALE-gs/2),int(674*SCALE-gs/2)))
        base.draw_text(d,(cx,706),l,base.f(9,False,cn=True),(113,118,130,255),'ma')
    base.draw_text(d,(1200,745),'Neutral glass · solid white glyph.',base.f(11,False),(92,97,108,255))

def draw_state(board):
    d=ImageDraw.Draw(board)
    base.draw_text(d,(1200,820),'LOCK STATE',base.f(12,False),(116,121,133,255))
    for i,(k,label) in enumerate([('lock','LOCKED'),('unlock','UNLOCKED')]):
        cx=1250+i*118
        gs=42*SCALE
        gm=glyph_mask(k,gs,2.2*SCALE,True)
        gl=Image.new('RGBA',(gs,gs),(0,0,0,0))
        gl.paste((235,242,250,255),(0,0),gm)
        board.alpha_composite(gl,(int(cx*SCALE-gs/2),int(874*SCALE-gs/2)))
        base.draw_text(d,(cx,906),label,base.f(9,False),(105,111,123,255),'ma')

def draw_footer(board, label):
    d=ImageDraw.Draw(board)
    d.line((90*SCALE,1004*SCALE,1710*SCALE,1004*SCALE),fill=(255,255,255,20),width=max(1,SCALE))
    base.draw_text(d,(90,1038),f'MILAN · B01  /  {label}',base.f(11,False),(88,93,104,255))
    base.draw_text(d,(1710,1038),'HOME 76 DP  ·  WIDGET 48 DP  ·  VECTOR FIRST',base.f(10,False),(88,93,104,255),'ra')

def make_board(tinted=False):
    board=base.bg_image()
    if tinted:
        draw_header(board,5,'象形玻璃','TINTED GLYPH','同形状 · 功能色只做玻璃层 · glyph 保持白色','TINTED')
    else:
        draw_header(board,4,'象形实心','ICONIC SOLID','车控语义 · 实心圆角 · 24dp 仍可读','SOLID')
    icons=[('lock','车锁','LOCK'),('window','车窗','WINDOW'),('climate','空调','CLIMATE'),
           ('find','寻车','FIND'),('trunk','后备箱','TRUNK'),('charge','充电','CHARGE')]
    coords=[(240,392),(600,392),(960,392),(240,760),(600,760),(960,760)]
    for (kind,label,en),(cx,cy) in zip(icons,coords):
        style='solid_'+kind if tinted else 'solid'
        draw_icon_tile(board,kind,label,en,cx,cy,style)
    draw_widget(board,tinted)
    draw_micro(board)
    draw_state(board)
    draw_footer(board,'ICONIC GLASS SYSTEM' if tinted else 'ICONIC SOLID SYSTEM')
    board=board.resize((BASE_W,BASE_H),Image.LANCZOS)
    name='05-tinted.png' if tinted else '04-solid.png'
    path=os.path.join(OUT,name)
    board.convert('RGB').save(path,quality=96)
    print(path,os.path.getsize(path))

def make_tesla_board(accent=False):
    board=base.bg_image()
    if accent:
        draw_header(board,7,'特斯拉式 · 单强调色','TESLA / ONE ACCENT','中性玻璃 · 只保留一个冰蓝强调色 · 不再六色','TESLA ACCENT')
    else:
        draw_header(board,6,'特斯拉式','TESLA STUDY','中性玻璃 · 实心白 glyph · 车控语义优先','TESLA')
    icons=[('lock','车锁','LOCK'),('windowcar','车窗','WINDOW'),('fan4','空调','CLIMATE'),
           ('horn','寻车','FIND'),('trunkcar','后备箱','TRUNK'),('bolt','充电','CHARGE')]
    coords=[(240,392),(600,392),(960,392),(240,760),(600,760),(960,760)]
    for (kind,label,en),(cx,cy) in zip(icons,coords):
        draw_icon_tile(board,kind,label,en,cx,cy,'tesla_accent' if accent else 'tesla')
    draw_widget(board,tesla=True,accent=accent)
    draw_micro(board,tesla=True)
    draw_state(board)
    draw_footer(board,'TESLA / ONE ACCENT' if accent else 'TESLA-INSPIRED SYSTEM')
    board=board.resize((BASE_W,BASE_H),Image.LANCZOS)
    name='07-tesla-accent.png' if accent else '06-tesla.png'
    path=os.path.join(OUT,name)
    board.convert('RGB').save(path,quality=96)
    print(path,os.path.getsize(path))

if __name__=='__main__':
    make_board(False)
    make_board(True)
    make_tesla_board(False)
    make_tesla_board(True)
