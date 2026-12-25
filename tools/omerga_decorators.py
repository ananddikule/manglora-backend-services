"""Generate fictional Omerga profiles with area searches and sample prices."""
import sys
import json
from pathlib import Path
from uuid import uuid5, NAMESPACE_URL
from urllib.parse import quote_plus

names = ["Mogra Mandaps","Kesar Event Decor","Lotus Courtyard","Aabha Celebrations","Swarali Stages",
         "Parijat Floral Decor","Rangoli Events","Nilaya Backdrops","Indrayani Lights","Chandani Decor"]
areas = ["Omerga Bus Stand","Adarsh Mahavidyalaya Omerga","Municipal Circle Omerga","Omerga Bazar Post Office","Omerga"]


def artist(i, name):
    area = areas[i % len(areas)]
    phone = f"00000003{i:02}"
    art = ["demo:peach","demo:royal","demo:marigold"]
    events = ["Wedding","Engagement","Haldi","Mehendi","Reception","Sangeet"]
    theme = ["Royal","Floral","Traditional","Pastel","Garden"][i%5]
    f = {"Business name":name+" · Demo","Contact person":f"Demo decorator {i+1}",
         "Mobile number":phone,"WhatsApp number":phone,"Email":f"decor{i+1}@example.invalid",
         "Active":"true","Verified":"false","Years of experience":str(3+i),"Team size":str(4+i%4),
         "Business description":"Sample event decoration studio. Illustrations and rates are examples. Map shows the area only.",
         "State":"Maharashtra","District":"Dharashiv","Taluka":"Omerga","City / village":"Omerga",
         "Address":area+" area, Omerga, Maharashtra 413606","PIN code":"413606",
         "Google Maps location":"https://www.google.com/maps/search/?api=1&query="+quote_plus(area+", Dharashiv, Maharashtra 413606, India"),
         "Setup and installation":"true","Dismantling service":"true","Labour included":"true",
         "Rainproof setup":str(i%2==0).lower(),"Design sequence":"6","Advance (%)":"25"}
    a = {"Business logo":[art[(i+1)%3]],"Cover image":[art[i%3]],"Event type":events,
         "Decoration category":["Wedding","Floral","Lighting"],"Custom requests":["Theme customisation"],
         "Service/Wedding/Item":["Wedding mandap","Engagement stage","Haldi setup","Mehendi setup","Reception stage","Sangeet stage"],
         "Service/Floral/Item":["Flower wall"],"Service/Lighting/Item":["Fairy lights"],
         "Wedding mandaps":[art[1]],"Haldi decorations":[art[2]]}

    def item(kind,key,title,**values):
        a.setdefault(kind,[]).append(key)
        f[key+"/Name"] = title
        f.update({key+"/"+k:str(v) for k,v in values.items()})

    def include(parent,child,qty,mode=None):
        a.setdefault(parent+"/Items",[]).append(child)
        f[parent+"/"+child+"/Qty"]=str(qty)
        if mode:
            f[parent+"/"+child+"/Mode"]=mode

    item("Themes","theme",theme)
    a["theme"]=[art[i%3]]
    for key,title,mode,stock,rent,sale in [("lights","Fairy lights","Rental",100,200,0),
            ("panels","Flower wall","Both",30,900,3000),("boards","Welcome board","Sale",10,0,1500)]:
        item("Inventory",key,title,Mode=mode,Stock=stock,Days=1,Unit="Per piece")
        if rent:
            f[key+"/Rent"]=str(rent)
        if sale:
            f[key+"/Price"]=str(sale)
        a[key+"/Material"]=["LED" if key=="lights" else "Artificial flowers" if key=="panels" else "Wood"]
        a[key+"/Colour"]=["Golden","White"]
    for n,event in enumerate(events):
        key=f"d{n}"
        title=a["Service/Wedding/Item"][n]
        price=[35000,18000,12000,14000,38000,24000][n]+i*700
        item("Designs",key,theme+" "+title,Code=f"DEC{n+1:04}",Unit="Per setup",Price=price,
             Venue=["Both","Indoor","Outdoor"][n%3],Flowers="Both",Customisation="true",
             **{"Setup hours":4,"Dismantling hours":2,"Width (ft)":24,"Height (ft)":12})
        a[key]=[art[(i+n)%3]]
        a[key+"/Theme"]=["theme"]
        a[key+"/Decoration category"]=[title]
        a[key+"/Event type"]=[event]
        a[key+"/Material"]=["Fresh flowers","Fabric"]
        a[key+"/Colour"]=[["Pink","Golden","Yellow","White","Peach","Red"][n],"White"]
        a[key+"/Colour"]=list(dict.fromkeys(a[key+"/Colour"]))
        include(key,"lights",10)
        include(key,"panels",4,"Rental")
    for n in range(5):
        key=f"p{n}"
        item("Packages",key,events[n]+" celebration",Price=int(f[f"d{n}/Price"])+2500,Unit="Per event",
             **{"Setup included":"true","Dismantling included":"true"})
        a[key+"/Event type"]=[events[n]]
        a[key]=a[f"d{n}"]
        include(key,f"d{n}",1)
        include(key,"boards",1,"Sale")
        include(key,"lights",10)
    for n,indices in enumerate([[0,4],[1,2,3,5,0,4]]):
        key=f"e{n}"
        item("Event packages",key,["Wedding and reception","Complete celebration"][n],Unit="Per event",
             Price=sum(int(f[f"d{k}/Price"]) for k in indices)-3000,**{"Setup included":"true"})
        a[key]=art
        for k in indices:
            row=key+"/function/"+str(k)
            item(key+"/Functions",row,events[k],Price=f[f"d{k}/Price"])
            include(row,f"d{k}",1)
    return dict(fields=f,albums=a,services=events,images=[])


profiles = [dict(id=str(uuid5(NAMESPACE_URL,f"manglora:omerga:decorator:{i}")),version=0,demo=True,data=artist(i,name))
            for i,name in enumerate(names)]
out = Path(__file__).resolve().parents[1]/"src/main/resources/db/changelog/015-omerga-decorators.sql"
with out.open("w",encoding="utf8") as sql:
    print("--liquibase formatted sql\n\n--changeset manglora:018-omerga-decorators context:@omerga-demo",file=sql)
    for row in profiles:
        payload=json.dumps(row["data"],ensure_ascii=False,separators=(",",":")).replace("'","''")
        print(f"INSERT INTO decorator_profiles (id,version,demo,profile_data) VALUES ('{row['id']}',0,TRUE,'{payload}');",file=sql)
if len(sys.argv)>1:
    Path(sys.argv[1]).write_text(json.dumps(profiles,ensure_ascii=False,indent=2),encoding="utf8")
