"""Render the RouteWeave concept walkthrough as a 720p MP4 with narration."""
import asyncio
from functools import lru_cache
import math
import pathlib
import shutil
import subprocess
import tempfile
import textwrap
from PIL import Image, ImageDraw, ImageFont

W,H,FPS=1280,720,24
NAVY="#102B36"; INK="#163846"; TEAL="#007F79"; LIGHT="#E9F4F1"; PAPER="#F8FAF9"; RED="#AE4244"; MUTED="#5F747B"
FONT="/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf"
BOLD="/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf"

SCENES=[
 ("Sam wants to reach Pune", "A direct seat isn't always available for the whole journey.",
  "Meet Sam. He needs to travel from Sambhajinagar to Pune. The first bus has a seat up to Ahilyanagar, but that seat is booked for the remaining journey."),
 ("A better way to travel", "RW101 to Ahilyanagar, then RW202 to Pune.",
  "RouteWeave looks at available seats on each segment. Sam changes buses at Ahilyanagar and continues to Pune. It can also combine two seats on the same bus."),
 ("One reservation, every leg", "Both seats are held together, or neither is.",
  "When Sam chooses the itinerary, the backend locks the selected seats and reserves both legs in a single database transaction. Conflicting requests receive a clean booking error."),
 ("A hold that never gets stuck", "Five-minute hold • scheduled expiry • confirmation inbox",
  "Sam has five minutes to confirm a simulated payment. If he leaves the page, the hold expires and the seats become available again. Confirmation and expiry notifications run asynchronously."),
 ("Fast browsing, safe booking", "Redis for search. PostgreSQL decides every reservation.",
  "Redis caches route search briefly. Confirmed, held and expired reservations invalidate the cache. During checkout, the database always checks the real seat inventory under a lock."),
 ("Ask a travel question", "Grounded travel policies with source references.",
  "Sam can ask about luggage or travel options in plain English. Spring AI retrieves matching sample policies and streams the answer. If the model is unavailable, the system still returns matching routes and policy excerpts."),
 ("Built with backend reliability in mind", "Java 21  |  Spring Boot  |  PostgreSQL  |  Redis  |  Spring AI",
  "RouteWeave brings together transactional booking, Java concurrency, secure APIs, monitoring and AI. The demonstration uses fictional routes and simulated payments. Explore the source code and tests on GitHub.")
]

@lru_cache(maxsize=40)
def font(n,bold=False): return ImageFont.truetype(BOLD if bold else FONT,n)
def txt(d,xy,s,n=30,c=INK,b=False,anchor=None): d.text(xy,s,font=font(n,b),fill=c,anchor=anchor)
def box(d,xy,fill=PAPER,outline=None,r=20): d.rounded_rectangle(xy,r,fill=fill,outline=outline,width=2 if outline else 1)
def bus(d,x,y,c=TEAL):
    box(d,(x-52,y-28,x+52,y+24),c,r=12)
    for i in range(3): box(d,(x-42+i*30,y-18,x-17+i*30,y+2),"#DFF3F3",r=4)
    d.ellipse((x-38,y+17,x-19,y+36),fill=NAVY);d.ellipse((x+19,y+17,x+38,y+36),fill=NAVY)
def route(d,p,transfer):
    points=[180,640,1100];y=340
    d.line((points[0],y,points[1],y),fill=TEAL,width=15)
    d.line((points[1],y,points[2],y),fill=TEAL if transfer else RED,width=15)
    for x,city in zip(points,["Sambhajinagar","Ahilyanagar","Pune"]):
        d.ellipse((x-12,y-12,x+12,y+12),fill=PAPER,outline=NAVY,width=4)
        txt(d,(x,y+55),city,23,INK,True,"mt")
    if transfer:
        bus(d,180+420*min(1,p*2),y-64)
        bus(d,640+420*max(0,p*2-1),y-64,"#315B95")
        txt(d,(360,y-145),"RW101 · seat 1",25,TEAL,True,"mt")
        txt(d,(900,y-145),"RW202 · seat 1",25,"#315B95",True,"mt")
        box(d,(510,453,770,503),LIGHT,r=13);txt(d,(640,478),"30-minute transfer",22,TEAL,True,"mm")
    else:
        bus(d,180+420*p,y-62)
        txt(d,(405,y-145),"SEAT AVAILABLE",23,TEAL,True,"mt")
        txt(d,(870,y-145),"NO VACANT SEAT",23,RED,True,"mt")
def draw(scene,p):
    title,sub,_=SCENES[scene]
    img=Image.new("RGB",(W,H),PAPER);d=ImageDraw.Draw(img)
    d.rectangle((0,0,W,100),fill=NAVY)
    txt(d,(48,50),"RouteWeave AI",29,"white",True,"lm")
    txt(d,(1230,50),"ENGINEERING WALKTHROUGH",18,"#B9DAD6",True,"rm")
    txt(d,(65,128),title,42,INK,True)
    if scene in (0,1): route(d,p,scene==1)
    elif scene==2:
        for i,(x,l) in enumerate([(80,"RW101"),(445,"RW202"),(810,"RESERVATION")]):
            box(d,(x,230,x+300,450),"white","#D3E2E0")
            txt(d,(x+150,263),l,24,INK,True,"mt")
            box(d,(x+35,315,x+265,378),LIGHT,r=12)
            txt(d,(x+150,346),"LOCKED" if i<2 else "HELD",30,TEAL,True,"mm")
            txt(d,(x+150,418),"Atomic transaction" if i==2 else "Seat 1",20,MUTED,False,"mm")
        txt(d,(402,340),"+",36,MUTED,True,"mm");txt(d,(770,340),"→",36,MUTED,True,"mm")
    elif scene==3:
        for i,(x,t,detail) in enumerate([(80,"HELD","Checkout started"),(445,"CONFIRMED","Simulated payment"),(810,"EXPIRED","Seats released")]):
            box(d,(x,230,x+300,440),"white","#D3E2E0")
            color=TEAL if i<2 else RED
            txt(d,(x+150,278),t,29,color,True,"mm")
            txt(d,(x+150,335),detail,20,MUTED,False,"mm")
            if i==0:
                remain=max(0,300-int(p*300));txt(d,(x+150,390),f"{remain//60}:{remain%60:02}",30,INK,True,"mm")
            else: txt(d,(x+150,390),"Inbox notification",19,INK,False,"mm")
    elif scene==4:
        for x,label,detail,color in [(80,"SEARCH","45-second cache",TEAL),(475,"REDIS","Browsing only",TEAL),(870,"POSTGRESQL","Authoritative inventory",NAVY)]:
            box(d,(x,235,x+330,445),"white","#D3E2E0");txt(d,(x+165,295),label,28,color,True,"mm");txt(d,(x+165,365),detail,23,MUTED,False,"mm")
        txt(d,(430,340),"→",35,INK,True,"mm");txt(d,(830,340),"→",35,INK,True,"mm")
        txt(d,(640,500),"Checkout bypasses the cache and locks seat rows.",24,TEAL,True,"mm")
    elif scene==5:
        box(d,(100,211,1180,508),"white","#D3E2E0")
        txt(d,(132,247),"Sam",18,MUTED,True);txt(d,(132,280),"Can I take luggage from Sambhajinagar to Pune?",26,INK,True)
        box(d,(130,345,1150,474),LIGHT,r=12)
        answer="Here are the available journeys and relevant sample luggage rules."
        txt(d,(155,373),answer[:max(1,int(len(answer)*min(1,p*2)))],23,TEAL)
        txt(d,(155,430),"Source: sample operator policy · grounded excerpts",20,MUTED)
    else:
        for i,(l,detail) in enumerate([("BOOKING","Transactions / row locking"),("RELIABILITY","Expiry / cache / fallback"),("SECURITY","JWT / rate limiting"),("AI","RAG / streamed responses")]):
            x=80+(i%2)*580;y=203+(i//2)*155
            box(d,(x,y,x+540,y+130),"white","#D3E2E0");txt(d,(x+26,y+23),l,24,TEAL,True);txt(d,(x+26,y+62),detail,24,INK)
        txt(d,(640,530),"github.com/Sopannikam/RouteWeave",24,TEAL,True,"mm")
    d.rectangle((0,590,W,H),fill=NAVY)
    for i,line in enumerate(textwrap.wrap(sub,72)):txt(d,(640,619+i*33),line,24,"white",False,"mt")
    d.rectangle((0,710,int(W*(scene+p)/len(SCENES)),720),fill="#4EC6B0")
    return img

async def narration(text,path):
    try:
        import edge_tts
        await asyncio.wait_for(edge_tts.Communicate(text,"en-IN-PrabhatNeural",rate="-5%").save(str(path.with_suffix(".mp3"))),18)
        candidate=path.with_suffix(".mp3")
        if candidate.stat().st_size>1000:return candidate
    except Exception as e: print("Neural narration unavailable; using local speech:",type(e).__name__)
    voice=shutil.which("espeak-ng") or shutil.which("espeak")
    if not voice: raise RuntimeError("No local speech engine available")
    subprocess.run([voice,"-v","en-in","-s","145","-w",str(path.with_suffix(".wav")),text],check=True)
    return path.with_suffix(".wav")

def run(*args): subprocess.run(list(args),check=True)
def duration(path):
    return float(subprocess.check_output(["ffprobe","-v","error","-show_entries","format=duration","-of","default=nw=1:nk=1",str(path)]))

async def main():
    out=pathlib.Path("docs/RouteWeave-Engineering-Overview.mp4")
    out.parent.mkdir(exist_ok=True)
    with tempfile.TemporaryDirectory() as temp:
        root=pathlib.Path(temp);clips=[]
        for i,(_,_,speech) in enumerate(SCENES):
            audio=await narration(speech,root/f"voice{i}")
            length=duration(audio)+0.5
            frames=math.ceil(length*FPS)
            clip=root/f"clip{i}.mp4";clips.append(clip)
            cmd=["ffmpeg","-hide_banner","-loglevel","error","-y","-f","rawvideo","-pix_fmt","rgb24","-s",f"{W}x{H}","-r",str(FPS),"-i","pipe:0","-i",str(audio),
                 "-af","apad=pad_dur=0.5,volume=0.9","-c:v","libx264","-preset","veryfast","-crf","19","-pix_fmt","yuv420p","-c:a","aac","-ar","48000","-b:a","128k","-t",str(frames/FPS),str(clip)]
            proc=subprocess.Popen(cmd,stdin=subprocess.PIPE)
            for j in range(frames): proc.stdin.write(draw(i,j/max(1,frames-1)).tobytes())
            proc.stdin.close()
            if proc.wait()!=0:raise RuntimeError("Scene render failed")
        listing=root/"concat.txt"
        listing.write_text("\n".join(f"file '{p}'" for p in clips))
        run("ffmpeg","-hide_banner","-loglevel","error","-y","-f","concat","-safe","0","-i",str(listing),"-c","copy","-movflags","+faststart",str(out))
    run("ffprobe","-v","error","-show_entries","format=duration,size:stream=codec_name,width,height","-of","json",str(out))
    print("Video created:",out)

if __name__=="__main__": asyncio.run(main())
