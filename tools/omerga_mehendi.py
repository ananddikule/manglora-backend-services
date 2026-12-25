"""Generate fictional Omerga profiles with area searches and sample prices."""
import sys
import json
from pathlib import Path
from uuid import uuid5, NAMESPACE_URL
from urllib.parse import quote_plus

names = ["Kesar Henna","Noor Mehendi","Aabha Bridal Art","Saheli Henna","Mogra Mehendi",
         "Parijat Bridal Studio","Rangoli Henna","Sakhi Designs","Chandani Mehendi","Swarali Henna"]
areas = ["Omerga Bus Stand","Adarsh Mahavidyalaya Omerga","Municipal Circle Omerga","Omerga Bazar Post Office","Omerga"]


def artist(i, name):
    area = areas[i % len(areas)]
    phone = f"00000002{i:02}"
    bridal, arabic = "mehendi-demo:bridal","mehendi-demo:arabic"
    customers = ["Bride","Groom","Guests","Bridesmaids","Family members"]
    f = {"Business name":name+" · Demo","Contact person":f"Demo artist {i+1}",
         "Mobile number":phone,"WhatsApp number":phone,"Email":f"henna{i+1}@example.invalid",
         "Active":"true","Verified":"false","Years of experience":str(3+i),"Team size":str(4+i%4),
         "Business description":"Sample bridal and guest mehendi studio. Illustrations and rates are examples. Map shows the area only.",
         "State":"Maharashtra","District":"Dharashiv","Taluka":"Omerga","City / village":"Omerga",
         "Address":area+" area, Omerga, Maharashtra 413606","PIN code":"413606",
         "Google Maps location":"https://www.google.com/maps/search/?api=1&query="+quote_plus(area+", Dharashiv, Maharashtra 413606, India"),
         "Home service":str(i%3!=2).lower(),"Venue service":"true","Natural henna":"true","Group mehendi":"true",
         "Trial mehendi":str(i%2==0).lower(),"Aftercare instructions":"true","Advance (%)":"20","Sequence":"4"}
    a = {"Business logo":[arabic],"Cover image":[bridal if i%2==0 else arabic],"Customer":customers,
         "Category":["Bridal","Groom","Regional & modern"],"Personalisation":["Hidden name","Wedding date"],
         "Service/Bridal/Design":["Traditional bridal","Portrait bridal"],"Service/Groom/Design":["Minimal groom"],
         "Service/Regional & modern/Design":["Arabic","Mandala"],"Bridal hands":[bridal],"Arabic designs":[arabic]}

    def item(kind,key,title,**values):
        a.setdefault(kind,[]).append(key)
        f[key+"/Name"] = title
        f.update({key+"/"+k:str(v) for k,v in values.items()})

    for n,(title,person,price) in enumerate([("Traditional bridal","Bride",6500),("Minimal groom","Groom",800),
                                              ("Arabic","Bridesmaids",450),("Mandala","Family members",600)]):
        key = f"d{n}"
        item("Designs",key,title,Price=price+i*(200 if n==0 else 20),Unit="Per design",Code=f"MHD{n+1:04}",
             Complexity="Premium" if n==0 else "Simple",Material="Natural henna",Duration="4 hours" if n==0 else "30 minutes")
        a[key] = [bridal if n==0 else arabic]
        a[key+"/Customer"],a[key+"/Style"],a[key+"/Sides"] = [person],[title],["Both hands"]
        f[key+"/Hand coverage"] = "Elbow length" if n==0 else "Wrist length"
    item("d0/Variants","full","Hands and feet",Parent="d0",Unit="Per design",Price=9000+i*200,
         **{"Hand coverage":"Full arm","Feet coverage":"Half leg"})
    item("Group services","group","Wedding guests",Unit="Per person",Price=250,Minimum=1,Artists=3,Duration="4 hours")
    a["group/Customer"],a["group/Style"] = ["Guests"],["Arabic"]
    for n,(lo,hi,price) in enumerate([(1,20,250),(21,50,200),(51,100,175),(101,"",150)]):
        item("group/Slabs",f"tier{n}","",Minimum=lo,Maximum=hi,Price=price,Unit="Per person")
    item("Hourly services","hour","Guest counter",Unit="Per hour",Price=1500,Hours=4,Artists=2,**{"Minimum hours":2})
    item("Artists","lead",f["Contact person"],Level="Senior",Experience=3+i,Languages="Marathi, Hindi")
    item("Products","cone","Henna cone",Price=75,Stock=100,Minimum=5,Weight="25 g",Unit="Per piece")
    a["cone/Product category"] = ["Natural henna cones"]
    for n,(title,event,price,lines) in enumerate([
            ("Engagement duo","Engagement",6700,{"d0":1,"d1":1}),
            ("Sangeet counter","Sangeet",5500,{"hour":4}),
            ("Family celebration","Haldi",6800,{"d2":4,"d3":2,"group":20}),
            ("Bridal party","Mehendi",16000,{"d0":1,"d2":4,"group":45}),
            ("Complete wedding","Wedding",25000,{"full":1,"d1":1,"group":80,"hour":2})]):
        key = f"p{n}"
        item("Packages",key,title,Price=price+(i*200 if n in [0,3,4] else 0),Unit="Per event",Artists=2+n//2,Duration=f"{3+n} hours",**{"Materials included":"true"})
        a[key],a[key+"/Event"],a[key+"/Items"] = [bridal,arabic],[event],list(lines)
        for child,qty in lines.items():
            f[key+"/"+child+"/Qty"] = str(qty)
    return dict(fields=f,albums=a,services=customers,images=[])


profiles = [dict(id=str(uuid5(NAMESPACE_URL,f"manglora:omerga:mehendi:{i}")),version=0,demo=True,data=artist(i,name))
            for i,name in enumerate(names)]
out = Path(__file__).resolve().parents[1]/"src/main/resources/db/changelog/013-omerga-mehendi.sql"
with out.open("w",encoding="utf8") as sql:
    print("--liquibase formatted sql\n\n--changeset manglora:016-omerga-mehendi context:@omerga-demo",file=sql)
    for row in profiles:
        payload=json.dumps(row["data"],ensure_ascii=False,separators=(",",":")).replace("'","''")
        print(f"INSERT INTO mehendi_profiles (id,version,demo,profile_data) VALUES ('{row['id']}',0,TRUE,'{payload}');",file=sql)
if len(sys.argv)>1:
    Path(sys.argv[1]).write_text(json.dumps(profiles,ensure_ascii=False,indent=2),encoding="utf8")
