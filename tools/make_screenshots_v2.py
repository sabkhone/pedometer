#!/usr/bin/env python3
"""Screenshot mockups for pedometer v0.1.8 with per-page real free-license photos (UI renders, not phone photos)."""
import os, math
from PIL import Image, ImageDraw, ImageFont, ImageFilter

BASE = os.path.expanduser("~/workspace/projects/pedometer")
FONT_R = f"{BASE}/app/src/main/assets/fonts/Vazirmatn-Regular.ttf"
FONT_B = f"{BASE}/app/src/main/assets/fonts/Vazirmatn-Bold.ttf"
def font(s,b=False): return ImageFont.truetype(FONT_B if b else FONT_R, s)
def text(d,xy,t,size=30,color=(40,40,40),bold=False,anchor="mm"):
    d.text(xy,t,font=font(size,bold),fill=color,anchor=anchor)
def lerp(a,b,t): return tuple(int(a[i]+(b[i]-a[i])*t) for i in range(3))
def vgrad(img,top,bottom,y0=0,y1=None):
    d=ImageDraw.Draw(img); y1=y1 or img.height
    for y in range(y0,y1):
        d.line([(0,y),(img.width,y)],fill=lerp(top,bottom,(y-y0)/max(1,y1-y0)))
    return d
def athlete(d,cx,ground,s,ink=(46,42,51),soft=(74,68,83),shirt=(255,122,147),shoe=(47,191,165)):
    d.ellipse([cx-80*s,ground-3*s,cx+48*s,ground+5*s],fill=(90,110,90))
    hip=(cx,ground-84*s); sh=(cx+9*s,ground-132*s); head=(cx+13*s,ground-152*s)
    for pts,w,c in [([(sh[0],sh[1]+5*s),(sh[0]-24*s,sh[1]+42*s)],11,soft),
                    ([hip,(hip[0]-30*s,ground-46*s),(hip[0]-22*s,ground-6*s)],14,soft),
                    ([hip,(hip[0]+27*s,ground-45*s),(hip[0]+43*s,ground-5*s)],15,ink),
                    ([(sh[0],sh[1]+5*s),(sh[0]+29*s,sh[1]+38*s)],12,ink)]:
        d.line(pts,fill=c,width=int(w*s),joint="curve")
    d.polygon([(sh[0]-14*s,sh[1]),(sh[0]+14*s,sh[1]+4*s),(hip[0]+11*s,hip[1]+7*s),(hip[0]-11*s,hip[1]+7*s)],fill=shirt)
    d.line([(hip[0]+38*s,ground-4*s),(hip[0]+60*s,ground-4*s)],fill=shoe,width=int(9*s))
    d.line([(hip[0]-27*s,ground-6*s),(hip[0]-6*s,ground-6*s)],fill=shoe,width=int(9*s))
    d.ellipse([head[0]-14.5*s,head[1]-14.5*s,head[0]+14.5*s,head[1]+14.5*s],fill=ink)
    d.line([(head[0]+3*s,head[1]-11*s),(head[0]+27*s,head[1]-7*s)],fill=shirt,width=int(5.5*s))
PHOTOS = {n: Image.open(f"{BASE}/app/src/main/assets/photo-{n}.jpg").convert("RGB")
          for n in ("splash","banner","header","reports","history","profile","settings","route")}
def photo_cover(W,H,focus_y=0.5,name="splash",focus_x=0.5):
    ph=PHOTOS[name]
    scale=max(W/ph.width,H/ph.height)
    im=ph.resize((int(ph.width*scale)+1,int(ph.height*scale)+1),Image.LANCZOS)
    x=int((im.width-W)*focus_x); y=int((im.height-H)*focus_y)
    return im.crop((x,y,x+W,y+H))
def photo_rounded(img,box,radius,focus_y=0.5,name="header",focus_x=0.5):
    w,h=box[2]-box[0],box[3]-box[1]
    ph=photo_cover(w,h,focus_y,name,focus_x)
    mask=Image.new("L",(w,h),0); ImageDraw.Draw(mask).rounded_rectangle([0,0,w,h],radius,fill=255)
    img.paste(ph,(box[0],box[1]),mask)
def scene(W=540,H=1080,dark=False):
    img=photo_cover(W,H)
    ov=Image.new("RGBA",(W,H),(0,0,0,0)); od=ImageDraw.Draw(ov)
    for y in range(H):
        a=int(120*max(0,1-y/(H*0.4))) + int(90*max(0,(y-H*0.75)/(H*0.25)))
        od.line([(0,y),(W,y)],fill=(20,16,10,min(a,160)))
    img.paste(Image.alpha_composite(img.convert("RGBA"),ov).convert("RGB"),(0,0))
    return img
def scene_drawn_unused(W=540,H=1080,dark=False):
    img=Image.new("RGB",(W,H))
    if dark: vgrad(img,(14,22,38),(74,58,94),0,int(H*0.72))
    else: vgrad(img,(127,178,217),(247,223,192),0,int(H*0.72))
    d=ImageDraw.Draw(img,"RGBA")
    sun=(W*0.72,H*0.34)
    for r,a in [(180,40),(130,60),(86,90)]:
        d.ellipse([sun[0]-r,sun[1]-r,sun[0]+r,sun[1]+r],fill=(255,224,160,a))
    d.ellipse([sun[0]-40,sun[1]-40,sun[0]+40,sun[1]+40],fill=(232,237,245) if dark else (255,243,214))
    for base,amp,col in [(0.52,0.05,(42,55,80) if dark else (157,184,204)),
                         (0.60,0.04,(34,48,74) if dark else (127,163,184))]:
        pts=[(0,H*base),(W*0.3,H*(base-amp)),(W*0.5,H*(base-amp*0.35)),(W*0.72,H*(base-amp*1.15)),(W,H*(base-amp*0.7)),(W,H),(0,H)]
        d.polygon(pts,fill=col)
    # meadow + path
    d.polygon([(0,H*0.70),(W*0.45,H*0.63),(W,H*0.71),(W,H),(0,H)],fill=(30,58,54) if dark else (111,166,94))
    d.polygon([(W*0.50,H*0.70),(W*0.565,H*0.70),(W*0.82,H),(W*0.30,H)],fill=(74,66,56) if dark else (196,164,120))
    for x,y,r in [(0.13,0.74,30),(0.89,0.76,38),(0.25,0.72,22)]:
        cx,by=W*x,H*y
        d.line([(cx,by),(cx,by-r*1.7)],fill=(46,36,28) if dark else (92,64,51),width=max(4,r//3))
        greens=[(23,53,43),(31,74,56),(42,95,71)] if dark else [(62,124,79),(79,154,99),(111,181,126)]
        for i,(dx,dy,rr) in enumerate([(-0.75,-1.9,0.78),(0.75,-1.9,0.78),(0,-2.45,1),(-0.4,-2.2,0.7),(0.45,-2.25,0.66)]):
            d.ellipse([cx+dx*r-rr*r,by+dy*r-rr*r,cx+dx*r+rr*r,by+dy*r+rr*r],fill=greens[min(i,2)])
    athlete(d,W*0.545,H*0.90,H*0.0019)
    return img

# final v0.1.5 theme values (Themes.java, WCAG-audited)
THEMES={
 "pastel":dict(bg=(255,247,240),card=(255,255,255),text=(74,44,58),muted=(125,96,112),pri=(185,58,88),sec=(198,106,26),acc=(0,156,133),soft=(255,227,232),hfrom=(185,58,88),hto=(168,85,0)),
 "ocean":dict(bg=(238,246,250),card=(255,255,255),text=(23,56,74),muted=(83,108,124),pri=(0,116,175),sec=(0,151,169),acc=(0,156,133),soft=(234,245,251),hfrom=(21,101,166),hto=(0,125,140)),
 "night":dict(bg=(20,26,36),card=(31,40,54),text=(237,242,247),muted=(159,176,195),pri=(124,158,255),sec=(183,156,237),acc=(62,214,181),soft=(42,55,80),hfrom=(36,49,77),hto=(59,46,94)),
}
def header(img,t,title,sub,photo="header",fx=0.35,fy=0.5):
    W=img.width; d=ImageDraw.Draw(img)
    for y in range(190): d.line([(0,y),(W,y)],fill=lerp(t["hfrom"],t["hto"],y/190))
    photo_rounded(img,[30,34,118,160],22,fy,photo,fx)
    d=ImageDraw.Draw(img)
    text(d,(W-36,74),title,44,(255,255,255),True,"rm")
    text(d,(W-36,132),sub,26,(255,255,255),False,"rm")
    return d
def card(d,t,box):
    d.rounded_rectangle([box[0]+2,box[1]+5,box[2]+2,box[3]+5],30,fill=(215,205,210))
    # soft shadow via translucent overlay is approximated by offset gray in caller bg; keep simple
    d.rounded_rectangle(box,30,fill=t["card"],outline=t["soft"],width=3)
def button(d,t,box,label,fill=None,size=30):
    d.rounded_rectangle(box,32,fill=fill or t["pri"])
    text(d,((box[0]+box[2])//2,(box[1]+box[3])//2),label,size,(255,255,255),True)
def nav(d,t,active):
    W,H=540,1080; items=["خانه","گزارش","تاریخچه","پروفایل","تنظیمات"]
    d.rounded_rectangle([14,H-116,W-14,H-16],36,fill=t["card"],outline=t["soft"],width=3)
    step=(W-28)//5
    for i,label in enumerate(items):
        cx=W-14-step*i-step//2
        if i==active: d.rounded_rectangle([cx-step//2+6,H-106,cx+step//2-6,H-26],28,fill=t["soft"])
        text(d,(cx,H-66),label,21,t["pri"] if i==active else t["muted"],i==active)

def splash(path):
    img=scene(); d=ImageDraw.Draw(img)
    text(d,(270,96),"قدم‌شمار",54,(255,255,255),True)
    overlay=Image.new("RGBA",img.size,(0,0,0,0)); od=ImageDraw.Draw(overlay)
    od.rounded_rectangle([36,150,504,386],32,fill=(255,255,255,178))
    img.paste(Image.alpha_composite(img.convert("RGBA"),overlay).convert("RGB"),(0,0)); d=ImageDraw.Draw(img)
    text(d,(270,226),"تو پای به راه در نه و هیچ مپرس",29,(74,44,58),True)
    text(d,(270,282),"خود راه بگویدت که چون باید رفت",29,(74,44,58),True)
    text(d,(270,340),"— عطار",25,(185,58,88),True)
    img.save(path)
def home(path,theme="ocean"):
    t=THEMES[theme]; img=Image.new("RGB",(540,1080),t["bg"]); d=header(img,t,"قدم‌شمار","قدم‌هایت را بشمار، کالری بسوزان")
    card(d,t,[36,216,504,700])
    photo_rounded(img,[56,232,484,408],24,0.45,"banner")
    d=ImageDraw.Draw(img)
    text(d,(270,438),"نصف راه را رفتی، ادامه بده",27,t["text"],True)
    cx,cy,r=270,580,88
    d.ellipse([cx-r,cy-r,cx+r,cy+r],outline=t["soft"],width=24)
    d.arc([cx-r,cy-r,cx+r,cy+r],-90,-90+360*0.72,fill=t["pri"],width=24)
    text(d,(cx,cy-18),"۷٬۲۴۰",52,t["text"],True)
    text(d,(cx,cy+34),"قدم امروز",24,t["muted"])
    for i,(v,l) in enumerate([("۲۸۵","کالری"),("۵٫۳","کیلومتر"),("۷۲٪","هدف")]):
        x=440-i*160; card(d,t,[x-72,724,x+72,830])
        text(d,(x,762),v,34,t["pri"],True); text(d,(x,802),l,22,t["muted"])
    button(d,t,[60,844,480,914],"توقف شمارش",t["sec"])
    text(d,(270,940),"ℹ️ قدم‌ها فقط روی همین گوشی ذخیره می‌شوند",19,t["muted"])
    nav(d,t,0); img.save(path)
def reports(path):
    t=THEMES["pastel"]; img=Image.new("RGB",(540,1080),t["bg"]); d=header(img,t,"گزارش","قدم و ضربان قلب کنار هم","reports",0.30)
    for i,l in enumerate(["روزانه","هفتگی","ماهانه"]):
        x=435-i*160; d.rounded_rectangle([x-72,216,x+72,276],30,fill=t["pri"] if i==0 else t["soft"])
        text(d,(x,246),l,27,(255,255,255) if i==0 else t["pri"],True)
    card(d,t,[36,300,504,730])
    vals=[4200,6800,5100,8900,7240,9800,6300]; hr=[72,84,76,102,94,110,88]
    pts=[]
    for i,v in enumerate(vals):
        x=454-i*64; bh=int(300*v/10000)
        d.rounded_rectangle([x-26,640-bh,x+26,640],14,fill=t["acc"] if i==6 else t["pri"])
        text(d,(x,672),["ش","ی","د","س","چ","پ","ج"][i],20,t["muted"])
        y=640-(hr[i]-40)/140*300; pts.append((x,y))
    d.line(pts,fill=(229,57,53),width=5,joint="curve")
    for x,y in pts: d.ellipse([x-7,y-7,x+7,y+7],fill=(229,57,53))
    text(d,(270,348),"میله: قدم • خط قرمز: ضربان قلب",25,t["text"],True)
    text(d,(270,700),"ضربان: کمینه ۷۲، میانگین ۹۱، بیشینه ۱۱۰",23,t["muted"])
    for i,(v,l) in enumerate([("۴۶٬۳۴۰","مجموع قدم"),("۱٬۸۲۰","کالری"),("۳۳٫۶","کیلومتر")]):
        x=435-i*160; card(d,t,[x-72,756,x+72,862])
        text(d,(x,794),v,31,t["pri"],True); text(d,(x,832),l,21,t["muted"])
    nav(d,t,1); img.save(path)
def settings(path):
    t=THEMES["night"]; img=Image.new("RGB",(540,1080),t["bg"]); d=header(img,t,"تنظیمات","حریم خصوصی، پوسته و دسترسی‌ها","settings",0.5,0.32)
    card(d,t,[36,216,504,640])
    text(d,(470,258),"🔒 سیاست حریم خصوصی",31,t["text"],True,"rm")
    for i,line in enumerate(["قدم‌ها و مشخصاتت فقط روی همین گوشی","ذخیره می‌شود؛ حساب و سرور و تبلیغ","و ردیابی نداریم."]):
        text(d,(470,306+i*36),line,24,t["text"],False,"rm")
    button(d,t,[70,430,470,498],"📖 خواندن سیاست حریم خصوصی",t["pri"],25)
    text(d,(270,524),"ℹ️ متن کامل داخل برنامه باز می‌شود؛ اینترنت لازم نیست",18,t["muted"])
    button(d,t,[70,548,470,612],"🗑️ حذف همه داده‌ها",(214,69,80),25)
    card(d,t,[36,664,504,940])
    text(d,(470,706),"🎨 پوسته برنامه",30,t["text"],True,"rm")
    names=[("پاستلی",(185,58,88)),("آبی دریا",(0,116,175)),("شب تیره ✓",(124,158,255))]
    for i,(name,col) in enumerate(names):
        y=742+i*56; button(d,t,[70,y,470,y+46],name,col,24)
    text(d,(270,922),"ℹ️ فقط رنگ برنامه عوض می‌شود",18,t["muted"])
    nav(d,t,4); img.save(path)
def history(path):
    t=THEMES["pastel"]; img=Image.new("RGB",(540,1080),t["bg"]); d=header(img,t,"تاریخچه","تقویم، رکورد و زنجیره هدف","history",0.5,0.62)
    card(d,t,[36,216,504,680])
    text(d,(270,262),"دسامبر ۲۰۲۶",32,t["text"],True)
    import random; random.seed(7)
    for r in range(5):
        for c in range(7):
            day=r*7+c+1
            if day>31: continue
            x=462-c*64; y=330+r*68
            steps=random.choice([0,3200,6800,10400,12100])
            fill=(223,246,240) if steps>=10000 else (255,227,232) if steps else t["bg"]
            d.rounded_rectangle([x-28,y-28,x+28,y+28],14,fill=fill)
            text(d,(x,y-8),str(day),20,t["text"],True)
            if steps: text(d,(x,y+16),f"{steps//1000}k",16,t["muted"])
    for i,(v,l) in enumerate([("۱۲٬۴۰۰","بهترین روز"),("۴ روز","زنجیره فعلی"),("۹ روز","بلندترین")]):
        x=435-i*160; card(d,t,[x-72,706,x+72,812])
        text(d,(x,744),v,29,t["pri"],True); text(d,(x,782),l,20,t["muted"])
    button(d,t,[60,838,480,916],"خروجی CSV تاریخچه",t["acc"],28)
    nav(d,t,2); img.save(path)

def route_map(path):
    # synthetic sample route only — never a real location
    t=THEMES["ocean"]; img=Image.new("RGB",(540,1080),t["bg"]); d=header(img,t,"نقشه مسیر","مسیرهای ذخیره‌شده روی گوشی","route",0.5,0.38)
    card(d,t,[36,216,504,820])
    photo_rounded(img,[56,232,484,322],20,0.38,"route",0.5); d=ImageDraw.Draw(img)
    d.rounded_rectangle([56,336,484,700],24,fill=(233,240,226))
    pts=[(110,660),(160,590),(150,510),(220,465),(300,485),(340,405),(420,375)]
    d.line(pts,fill=(255,255,255),width=15,joint="curve")
    d.line(pts,fill=t["pri"],width=9,joint="curve")
    for (x,y),col in [(pts[0],(46,158,91)),(pts[-1],(214,69,80))]:
        d.ellipse([x-16,y-16,x+16,y+16],fill=(255,255,255))
        d.ellipse([x-11,y-11,x+11,y+11],fill=col)
    text(d,(270,748),"مسافت GPS: ۳٫۲ کیلومتر • مدت: ۴۵ دقیقه",26,t["text"],True)
    text(d,(270,790),"© OpenStreetMap contributors",20,t["muted"])
    button(d,t,[60,846,480,924],"خروجی GPX",t["sec"])
    nav(d,t,2); img.save(path)

os.makedirs(f"{BASE}/screenshots",exist_ok=True)
splash(f"{BASE}/screenshots/splash.png")
home(f"{BASE}/screenshots/home.png","ocean")
reports(f"{BASE}/screenshots/reports.png")
settings(f"{BASE}/screenshots/settings.png")
history(f"{BASE}/screenshots/history.png")
route_map(f"{BASE}/screenshots/route.png")
print("screenshots v2 done")
