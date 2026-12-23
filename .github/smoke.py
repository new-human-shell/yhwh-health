import subprocess as sp, pathlib, time, re, xml.etree.ElementTree as ET
out = pathlib.Path("screenshots")
out.mkdir(exist_ok=True)
pkg = "com.thedynamiclinker.yhwh.health.mobile"
def shell(*args):
    return sp.check_output(["adb","shell",*map(str,args)],text=True)
def screen(name):
    time.sleep(2)
    with (out/(name+".png")).open("wb") as f:
        sp.run(["adb","exec-out","screencap","-p"],stdout=f,check=True)
    dump=shell("uiautomator","dump","/sdcard/view.xml")
    data=shell("cat","/sdcard/view.xml")
    (out/(name+".xml")).write_text(data)
    nodes = list(ET.fromstring(data).iter("node"))
    print(name, [n.get("text") for n in nodes if n.get("text")],flush=True)
    assert any(n.get("package")==pkg for n in nodes)
    return nodes
def tap(nodes, text):
    for n in nodes:
        if " ".join(n.get("text","").split())==" ".join(text.split()) or n.get("resource-id","").endswith("/"+text):
            a,b,c,d=map(int,re.findall(r"\d+",n.get("bounds")))
            shell("input","tap",(a+c)//2,(b+d)//2)
            return
    raise ValueError(text)
try:
    print(shell("am","start","-W","-n",pkg+"/com.thedynamiclinker.yhwh.health.MainActivity"))
    time.sleep(4)
    print(shell("logcat","-d","-s","BackupCheck:I"))
    tap(screen("home"),"walk_backup")
    tap(screen("backup"),"CANCEL")
    tap(screen("home2"),"open_step_history")
    nodes = screen("week")
    if not any(n.get("text") == "Day" for n in nodes):
        if any(n.get("text")=="View step history" for n in nodes): tap(nodes, "open_step_history")
        nodes=screen("weekretry")
    tap(nodes,"Day")
    nodes=screen("day")
    tap(nodes,"+")
    nodes=screen("zoom")
    assert any(n.get("text")=="30 min" for n in nodes)
    node=next(n for n in nodes if "Values listed below" in n.get("content-desc",""))
    a,b,c,d=map(int,re.findall(r"\d+",node.get("bounds")))
    shell("input","tap",a+(c-a)//3,(b+d)//2)
    nodes=screen("selected")
    tap(nodes,"See minutes  ›")
    nodes=screen("minutes")
    assert any(n.get("text")=="1 min" for n in nodes)
    tap(nodes,"Sleep")
    tap(screen("sleep"),"Overlay")
    tap(screen("overlay"),"Week")
    tap(screen("overlay-week"),"Steps")
    tap(screen("steps"),"Month")
    screen("month")
    shell("input","keyevent","4")
    tap(screen("back"),"sleep_tab")
    tap(screen("sleep-home"),"sleep_chart")
    screen("sleep-week")
finally:
    print(shell("logcat","-d","-s","AndroidRuntime:E","ActivityTaskManager:I")[-3700:])
