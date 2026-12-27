#!/usr/bin/env python3
"""Render screenshot-style UI mockups (not phone photos) for sabkhone apps."""
import math, os
from PIL import Image, ImageDraw, ImageFont
import arabic_reshaper
from bidi.algorithm import get_display

BASE = os.path.expanduser("~/workspace/projects")
FONT_R = f"{BASE}/pedometer/app/src/main/assets/fonts/Vazirmatn-Regular.ttf"
FONT_B = f"{BASE}/pedometer/app/src/main/assets/fonts/Vazirmatn-Bold.ttf"

import re
def fa(t):
    t=re.sub(r"[\U0001F000-\U0001FAFF\u2600-\u27BF\uFE0F]","",t).strip()
    return t  # PIL/libraqm shapes Persian correctly on its own
def font(size, bold=False): return ImageFont.truetype(FONT_B if bold else FONT_R, size)

CREAM=(255,248,240); PLUM=(74,44,58); CORAL=(255,122,147); ORANGE=(255,166,88)
PINK=(255,227,232); MINT=(190,240,220); MUTED=(150,120,135); WHITE=(255,255,255)
TEAL=(45,140,140); NAVY=(30,42,64)

def text(d, xy, t, size=34, color=PLUM, bold=False, anchor="mm"):
    d.text(xy, fa(t), font=font(size,bold), fill=color, anchor=anchor)

def phone(w=540,h=1080,bg=CREAM):
    img=Image.new("RGB",(w,h),bg); return img, ImageDraw.Draw(img)

def header(d,w,title,sub=None):
    for i in range(190):
        t=i/190
        c=tuple(int(CORAL[j]+(ORANGE[j]-CORAL[j])*t) for j in range(3))
        d.line([(0,i),(w,i)],fill=c)
    text(d,(w//2,72),title,46,WHITE,True)
    if sub: text(d,(w//2,132),sub,28,WHITE)

def card(d,box,fill=WHITE):
    d.rounded_rectangle(box,36,fill=fill,outline=PINK,width=3)

def button(d,box,label,fill=CORAL,color=WHITE,size=34):
    d.rounded_rectangle(box,34,fill=fill)
    text(d,((box[0]+box[2])//2,(box[1]+box[3])//2),label,size,color,True)

def nav(d,w,h,items,active):
    d.rounded_rectangle([16,h-118,w-16,h-18],40,fill=WHITE,outline=PINK,width=3)
    n=len(items); step=(w-32)//n
    for i,(icon,label) in enumerate(items):
        cx=w-16-step*i-step//2
        if i==active:
            d.rounded_rectangle([cx-step//2+8,h-108,cx+step//2-8,h-28],32,fill=PINK)
        text(d,(cx,h-82),icon,30,CORAL if i==active else MUTED)
        text(d,(cx,h-44),label,22,CORAL if i==active else MUTED,i==active)

def mascot(d,cx,cy,r=74,happy=True):
    d.ellipse([cx-r,cy-r,cx+r,cy+r],fill=(255,214,224),outline=CORAL,width=5)
    d.ellipse([cx-r-16,cy-r+6,cx-r+26,cy-r+52],fill=(255,214,224),outline=CORAL,width=4)
    d.ellipse([cx+r-26,cy-r+6,cx+r+16,cy-r+52],fill=(255,214,224),outline=CORAL,width=4)
    for dx in (-30,30):
        d.ellipse([cx+dx-9,cy-16,cx+dx+9,cy+4],fill=PLUM)
        d.ellipse([cx+dx-52,cy+16,cx+dx-20,cy+40],fill=(255,170,190))
    if happy: d.arc([cx-26,cy+8,cx+26,cy+52],15,165,fill=PLUM,width=6)
    d.line([(cx-r+8,cy+38),(cx-r-34,cy-6)],fill=CORAL,width=12)
    d.line([(cx+r-8,cy+38),(cx+r+34,cy-6)],fill=CORAL,width=12)

# ---- pedometer home ----
def ped_home(path):
    img,d=phone(); W,H=img.size
    header(d,W,"قدم‌شمار","امروز چقدر راه رفتی؟")
    mascot(d,W//2,300)
    text(d,(W//2,418),"آفرین! داری به هدفت نزدیک می‌شوی",28,PLUM,True)
    cx,cy,r=W//2,640,150
    d.ellipse([cx-r,cy-r,cx+r,cy+r],outline=PINK,width=30)
    d.arc([cx-r,cy-r,cx+r,cy+r],-90,-90+360*0.72,fill=CORAL,width=30)
    text(d,(cx,cy-34),"۷٬۲۴۰",72,PLUM,True)
    text(d,(cx,cy+34),"قدم از ۱۰٬۰۰۰",28,MUTED)
    for i,(v,l) in enumerate([("۲۸۵","کالری"),("۵٫۳","کیلومتر"),("۷۲٪","هدف")]):
        x=W-70-i*155
        card(d,[x-68,828,x+68,938])
        text(d,(x,868),v,38,CORAL,True); text(d,(x,912),l,24,MUTED)
    button(d,[70,962,W-70,1032],"⏸ توقف شمارش",ORANGE)
    img.save(path)

def ped_reports(path):
    img,d=phone(); W,H=img.size
    header(d,W,"گزارش","روزانه • هفتگی • ماهانه")
    for i,l in enumerate(["روزانه","هفتگی","ماهانه"]):
        x=W-105-i*160
        d.rounded_rectangle([x-72,222,x+72,282],30,fill=CORAL if i==0 else PINK)
        text(d,(x,252),l,28,WHITE if i==0 else CORAL,True)
    card(d,[36,316,W-36,760])
    vals=[4200,6800,5100,8900,7240,9800,6300]
    days=["شنبه","۱شنبه","۲شنبه","۳شنبه","۴شنبه","۵شنبه","جمعه"]
    bw=52
    for i,v in enumerate(vals):
        x=W-86-i*64; bh=int(320*v/10000)
        d.rounded_rectangle([x-bw//2,680-bh,x+bw//2,680],16,fill=CORAL if i==4 else (255,190,205))
        text(d,(x,712),days[i],19,MUTED)
    text(d,(W//2,362),"قدم‌های این هفته",30,PLUM,True)
    for i,(v,l) in enumerate([("۴۶٬۳۴۰","مجموع قدم"),("۱٬۸۲۰","کالری"),("۳۳٫۶","کیلومتر")]):
        x=W-105-i*160
        card(d,[x-72,792,x+72,902])
        text(d,(x,832),v,34,CORAL,True); text(d,(x,876),l,22,MUTED)
    nav(d,W,H,[("🏠","خانه"),("📊","گزارش"),("👤","پروفایل"),("⚙️","تنظیمات")],1)
    img.save(path)

def ped_settings(path):
    img,d=phone(); W,H=img.size
    header(d,W,"تنظیمات","حساسیت، پشتیبان، به‌روزرسانی")
    card(d,[36,222,W-36,420])
    text(d,(W-70,262),"حساسیت تشخیص قدم",32,PLUM,True,anchor="rm")
    text(d,(W-70,312),"زیاد (۸ از ۱۰)",28,CORAL,True,anchor="rm")
    d.rounded_rectangle([70,356,W-70,378],11,fill=PINK)
    d.rounded_rectangle([70,356,70+int((W-140)*0.8),378],11,fill=CORAL)
    d.ellipse([70+int((W-140)*0.8)-20,347,70+int((W-140)*0.8)+20,387],fill=WHITE,outline=CORAL,width=5)
    button(d,[60,448,W-60,528],"💾 ساخت پشتیبان",TEAL)
    button(d,[60,548,W-60,628],"🔄 بررسی به‌روزرسانی",PLUM)
    card(d,[36,656,W-36,838])
    text(d,(W//2,700),"داده‌ها فقط روی گوشی توست",30,PLUM,True)
    text(d,(W//2,752),"بدون زدن دکمه پشتیبان، چیزی آپلود نمی‌شود",25,MUTED)
    text(d,(W//2,800),"ویجت صفحه اصلی هم دارد",25,MUTED)
    button(d,[60,866,W-60,946],"✍️ نوشته‌شده توسط sabkhone",CORAL)
    nav(d,W,H,[("🏠","خانه"),("📊","گزارش"),("👤","پروفایل"),("⚙️","تنظیمات")],3)
    img.save(path)

# ---- component identifier ----
BANDS=[(165,90,40),(90,50,160),(200,40,40),(190,150,40)]  # brown violet red gold
def resistor(d,cx,cy,scale=1.0):
    bw,bh=int(360*scale),int(120*scale)
    d.line([(cx-bw//2-90,cy),(cx-bw//2,cy)],fill=(170,170,180),width=8)
    d.line([(cx+bw//2,cy),(cx+bw//2+90,cy)],fill=(170,170,180),width=8)
    d.rounded_rectangle([cx-bw//2,cy-bh//2,cx+bw//2,cy+bh//2],40,fill=(232,205,160),outline=(190,160,110),width=4)
    for i,c in enumerate(BANDS):
        x=cx-bw//2+int(bw*(0.18+0.2*i)) if i<3 else cx+bw//2-int(bw*0.14)
        d.rectangle([x-14,cy-bh//2+4,x+14,cy+bh//2-4],fill=c)

def comp_home(path):
    img,d=phone(bg=(245,248,250)); W,H=img.size
    for i in range(190):
        t=i/190; c=tuple(int(TEAL[j]+(NAVY[j]-TEAL[j])*t) for j in range(3))
        d.line([(0,i),(W,i)],fill=c)
    text(d,(W//2,72),"قطعه‌شناس",48,WHITE,True)
    text(d,(W//2,134),"مقدار قطعه از روی عکس",28,WHITE)
    card(d,[36,222,W-36,560],WHITE)
    resistor(d,W//2,360)
    text(d,(W//2,482),"۱٫۲ کیلواهم",54,NAVY,True)
    text(d,(W//2,532),"تلرانس ±۵٪ • بازه ۱٫۱۴ تا ۱٫۲۶ کیلواهم",25,MUTED)
    button(d,[60,592,W-60,672],"📷 عکس از دوربین",TEAL)
    button(d,[60,692,W-60,772],"🖼️ انتخاب از گالری",NAVY)
    card(d,[36,800,W-36,940],WHITE)
    text(d,(W//2,848),"کد SMD و خازن سرامیکی هم می‌خواند",28,NAVY,True)
    text(d,(W//2,898),"کاملاً آفلاین • آپدیت خودکار",25,MUTED)
    nav(d,W,H,[("🎨","رنگی"),("📷","عکس"),("🔢","SMD"),("⚡","خازن"),("ℹ️","درباره")],1)
    img.save(path)

def comp_smd(path):
    img,d=phone(bg=(245,248,250)); W,H=img.size
    for i in range(190):
        t=i/190; c=tuple(int(TEAL[j]+(NAVY[j]-TEAL[j])*t) for j in range(3))
        d.line([(0,i),(W,i)],fill=c)
    text(d,(W//2,72),"کد SMD",46,WHITE,True)
    text(d,(W//2,134),"عدد روی قطعه را بنویس",28,WHITE)
    card(d,[36,222,W-36,430],WHITE)
    d.rounded_rectangle([W//2-110,268,W//2+110,348],18,fill=NAVY)
    d.text((W//2,308),"103",font=font(56,True),fill=WHITE,anchor="mm")
    text(d,(W//2,394),"مقاومت SMD",26,MUTED)
    card(d,[36,462,W-36,640],WHITE)
    text(d,(W//2,530),"۱۰ کیلواهم",56,TEAL,True)
    text(d,(W//2,592),"104 خازن = ۱۰۰ نانوفاراد",28,MUTED)
    button(d,[60,672,W-60,752],"محاسبه",TEAL)
    button(d,[60,772,W-60,852],"✍️ نوشته‌شده توسط sabkhone",NAVY,WHITE,30)
    nav(d,W,H,[("🎨","رنگی"),("📷","عکس"),("🔢","SMD"),("⚡","خازن"),("ℹ️","درباره")],2)
    img.save(path)

# ---- dns tester desktop ----
def dns_shot(path):
    W,H=960,600
    img=Image.new("RGB",(W,H),(240,244,248)); d=ImageDraw.Draw(img)
    d.rounded_rectangle([10,10,W-10,H-10],18,fill=WHITE,outline=(200,210,220),width=2)
    d.rounded_rectangle([10,10,W-10,64],18,fill=NAVY)
    d.rectangle([10,40,W-10,64],fill=NAVY)
    text(d,(W-30,38),"تست سرعت DNS",30,WHITE,True,anchor="rm")
    for i,c in enumerate([(255,95,86),(255,189,46),(39,201,63)]):
        d.ellipse([28+i*34,26,50+i*34,48],fill=c)
    rows=[("🇮🇷","DNS ایران","۱۲ ms",True),("🌍","1.1.1.1","۴۸ ms",True),
          ("🌍","8.8.8.8","۶۱ ms",True),("🌍","9.9.9.9","—",False),
          ("🇮🇷","DNS دوم ایران","۱۸ ms",True),("🌍","94.140.14.14","۷۴ ms",True)]
    y=96
    for flag,name,ms,ok in rows:
        d.rounded_rectangle([36,y,W-36,y+56],14,fill=(246,250,252),outline=(220,228,236),width=2)
        d.ellipse([W-84,y+16,W-60,y+40],fill=(60,200,120) if ok else (220,90,90))
        text(d,(W-104,y+28),f"{flag} {name}",26,NAVY,anchor="rm")
        text(d,(120,y+28),ms,26,TEAL if ok else MUTED,True)
        y+=70
    button(d,[W-300,H-84,W-36,H-28],"اعمال DNS انتخابی",TEAL,WHITE,28)
    button(d,[36,H-84,300,H-28],"بازگردانی",MUTED,WHITE,28)
    img.save(path)

os.makedirs(f"{BASE}/pedometer/screenshots",exist_ok=True)
os.makedirs(f"{BASE}/component-identifier/screenshots",exist_ok=True)
os.makedirs(f"{BASE}/dns-tester/screenshots",exist_ok=True)
ped_home(f"{BASE}/pedometer/screenshots/home.png")
ped_reports(f"{BASE}/pedometer/screenshots/reports.png")
ped_settings(f"{BASE}/pedometer/screenshots/settings.png")
comp_home(f"{BASE}/component-identifier/screenshots/home.png")
comp_smd(f"{BASE}/component-identifier/screenshots/smd.png")
dns_shot(f"{BASE}/dns-tester/screenshots/main.png")
print("screenshots done")

def ped_splash(path):
    W,H=540,1080
    img=Image.new("RGB",(W,H)); d=ImageDraw.Draw(img)
    top=(255,217,160); mid=(255,158,158); bot=(255,243,228)
    for i in range(H):
        t=i/H
        c=tuple(int((top[j]+(mid[j]-top[j])*(t/0.45)) if t<0.45 else (mid[j]+(bot[j]-mid[j])*((t-0.45)/0.55))) for j in range(3))
        d.line([(0,i),(W,i)],fill=c)
    d.ellipse([W*0.72-86,H*0.30-86,W*0.72+86,H*0.30+86],fill=(255,242,201))
    d.ellipse([W*0.72-65,H*0.30-65,W*0.72+65,H*0.30+65],fill=(255,226,154))
    d.polygon([(0,H*0.74),(W*0.4,H*0.64),(W,H*0.76),(W,H),(0,H)],fill=(147,216,180))
    d.polygon([(W*0.42,H),(W*0.52,H*0.70),(W*0.60,H*0.70),(W*0.78,H)],fill=(246,217,184))
    # athlete silhouette
    cx,ground,s=W*0.55,H*0.86,H*0.0016; ink=PLUM
    d.ellipse([cx+6*s-17*s,ground-148*s-17*s,cx+6*s+17*s,ground-148*s+17*s],fill=ink)
    for pts,wdt in [([(cx+4*s,ground-128*s),(cx-8*s,ground-78*s)],27),
                    ([(cx+2*s,ground-120*s),(cx+34*s,ground-88*s)],18),
                    ([(cx+2*s,ground-120*s),(cx-30*s,ground-92*s)],18),
                    ([(cx-8*s,ground-78*s),(cx+26*s,ground-42*s),(cx+44*s,ground-4*s)],21),
                    ([(cx-8*s,ground-78*s),(cx-34*s,ground-46*s),(cx-30*s,ground-6*s)],21)]:
        d.line(pts,fill=ink,width=wdt,joint="curve")
    d.line([(cx+40*s,ground-4*s),(cx+58*s,ground-4*s)],fill=CORAL,width=14)
    d.line([(cx-34*s,ground-6*s),(cx-16*s,ground-6*s)],fill=CORAL,width=14)
    text(d,(W//2,110),"قدم‌شمار",54,PLUM,True)
    card(d,[36,168,W-36,392],WHITE)
    text(d,(W//2,238),"تو پای به راه در نه و هیچ مپرس",30,PLUM,True)
    text(d,(W//2,292),"خود راه بگویدت که چون باید رفت",30,PLUM,True)
    text(d,(W//2,348),"— عطار",26,CORAL,True)
    img.save(path)

ped_splash(f"{BASE}/pedometer/screenshots/splash.png")
print("splash shot done")
