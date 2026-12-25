"""Generate fictional Omerga profiles with area searches and sample prices."""
import sys
import json
from pathlib import Path
from uuid import uuid5, NAMESPACE_URL
from urllib.parse import quote_plus

names = ["Kesar Bridal Studio","Noor Artistry","Aabha Makeup","Sakhi Styling","Saaj Beauty",
         "Parijat Looks","Swarali Bridal","Mogra Artistry","Chandani Makeovers","Rang Studio"]
areas = ["Omerga Bus Stand","Adarsh Mahavidyalaya Omerga","Municipal Circle Omerga","Omerga Bazar Post Office","Omerga"]


def studio(i, name):
    area = areas[i % len(areas)]
    phone = f"00000005{i:02}"
    art = ["demo:peach","demo:royal","demo:marigold"]
    regions = ["Maharashtrian","South Indian","Punjabi","Gujarati","Bengali","Rajasthani"]
    region = regions[i%len(regions)]
    brands = ["MAC",["Huda Beauty","Kryolan","NARS","Lakmé","PAC"][i%5]]
    f = {"Business name":name+" · Demo","Contact person":f"Demo artist {i+1}",
         "Mobile number":phone,"WhatsApp number":phone,"Email":f"artist{i+1}@example.invalid",
         "Active":"true","Verified":"false","Years of experience":str(3+i),"Team size":str(2+i%3),
         "Business description":"Sample bridal and groom makeup studio. Illustrations and rates are examples. Map shows the area only.",
         "State":"Maharashtra","District":"Dharashiv","Taluka":"Omerga","City / village":"Omerga",
         "Address":area+" area, Omerga, Maharashtra 413606","PIN code":"413606",
         "Google Maps location":"https://www.google.com/maps/search/?api=1&query="+quote_plus(area+", Dharashiv, Maharashtra 413606, India"),
         "Home service":str(i%3!=1).lower(),"Studio service":"true","Venue service":"true",
         "Trial available":str(i%4!=3).lower(),"Sanitised equipment":"true","Custom look supported":"true",
         "Service cities":"Omerga, Dharashiv","Advance (%)":"20","Service radius (km)":str(25+5*i)}
    a = {"Business logo":[art[(i+1)%3]],"Cover image":[art[i%3]],
         "For":["Bride","Groom","Couple","Family members","Bridesmaids"],
         "Makeup brand":brands,"Events":["Wedding","Engagement","Haldi","Mehendi","Reception","Sangeet"]}

    def item(kind,key,title,**values):
        a.setdefault(kind,[]).append(key)
        f[key+"/Name"] = title
        f.update({key+"/"+k:str(v) for k,v in values.items()})

    services = [("Hair & dressing","Nauvari draping",900),("Hair & dressing","Hair bun",1200),
                ("Groom makeup","Beard styling",700),("Beauty services","Pre-bridal care",2500),
                ("Bridal makeup","HD makeup",4500),("Regional looks",region,5000),
                ("Hair & dressing","Jewellery setting",500),("Groom makeup","Skin preparation",800)]
    for n,(group,title,rate) in enumerate(services):
        item("Services",f"s{n}",title,Group=group,Price=rate+i*50,Unit="Per person",Duration="45 minutes")
    for n,(title,audience,technique,event,rate) in enumerate([
            (region+" bridal","Bride","HD makeup","Wedding",9500),
            ("Groom classic","Groom","Natural makeup","Wedding",3200),
            ("Evening glow","Bride","Airbrush makeup","Reception",7000),
            ("Family styling","Family members","Dewy makeup","Engagement",1800)]):
        key=f"l{n}"
        item("Makeup looks",key,title,Price=rate+i*150,Unit="Per look",Preparation="2 hours" if n==0 else "45 minutes",
             Hairstyle="true",Draping=str(n==0).lower(),**{"Wear time":"8 hours","Trial available":f["Trial available"],
             "Trial fee":"1000" if f["Trial available"]=="true" else ""})
        for group,value in [("For",audience),("Technique",technique),("Events",event)]:
            a[key+"/"+group]=[value]
        a[key+"/Makeup brand"]=brands
        if n==0:
            a[key+"/Regional look"]=[region]
        if n==3:
            a[key+"/For"].append("Bridesmaids")
    for n,level in enumerate(["Senior","Junior"]):
        item("Artists","artist"+str(n),f"Sample artist {i+1}-{n+1}",Level=level,Experience=3+i-n,
             Specialisation="Bridal makeup" if n==0 else "Hair styling",Languages="Marathi, Hindi",Unit="Per day",Price=5000-2000*n)
    for n,(title,events,lines,days) in enumerate([
            ("Bridal essentials",["Wedding"],{"l0":1,"s0":1,"s6":1},1),
            ("Groom styling",["Wedding"],{"l1":1,"s2":1,"s7":1},1),
            ("Couple celebration",["Wedding","Reception"],{"l0":1,"l1":1,"l2":1,"s0":1},1),
            ("Family and friends",["Engagement"],{"l3":5,"s1":3},1),
            ("Three-day wedding",["Haldi","Sangeet","Wedding","Reception"],{"l0":1,"l1":1,"l2":1,"l3":3,"s4":2,"s0":1,"s6":1},3)]):
        key=f"p{n}"
        total=sum(int(f[child+"/Price"])*qty for child,qty in lines.items())
        item("Packages",key,title,Price=total-total//10,Days=days,Artists=1 if n<2 else 2,
             **{"Travel included":str(n>=2).lower(),"Touch-ups included":"true","Additional person":1800+i*150})
        a[key+"/Events"]=events
        a[key+"/Items"]=list(lines)
        for child,qty in lines.items():
            f[key+"/"+child+"/Qty"]=str(qty)
    return dict(fields=f,albums=a,services=a["For"],images=[])


profiles = [dict(id=str(uuid5(NAMESPACE_URL,f"manglora:omerga:makeup:{i}")),version=0,demo=True,data=studio(i,name))
            for i,name in enumerate(names)]
out = Path(__file__).resolve().parents[1]/"src/main/resources/db/changelog/019-omerga-makeup-artists.sql"
with out.open("w",encoding="utf8") as sql:
    print("--liquibase formatted sql\n\n--changeset manglora:022-omerga-makeup-artists context:@omerga-demo",file=sql)
    for row in profiles:
        payload=json.dumps(row["data"],ensure_ascii=False,separators=(",",":")).replace("'","''")
        print(f"INSERT INTO makeup_profiles (id,version,demo,profile_data) VALUES ('{row['id']}',0,TRUE,'{payload}');",file=sql)
if len(sys.argv)>1:
    Path(sys.argv[1]).write_text(json.dumps(profiles,ensure_ascii=False,indent=2),encoding="utf8")
