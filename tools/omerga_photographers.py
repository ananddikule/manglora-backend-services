"""Fictional Omerga studios. Map searches identify areas only."""
import json
import sys
from pathlib import Path
from urllib.parse import quote_plus
from uuid import uuid5, NAMESPACE_URL

names = ["Parijat Frames","Kesar Weddings","Chandani Films","Swar Portraits","Indrayani Stories",
         "Mogra Lens","Aamrai Studio","Nilaya Motion","Rangotsav Clicks","Suvarna Memories"]
areas = ["Omerga Bus Stand","Adarsh Mahavidyalaya Omerga","Municipal Circle Omerga","Omerga Bazar Post Office","Omerga"]
art = ["demo:royal","demo:marigold","demo:peach"]


def studio(i, name):
    area = areas[i % len(areas)]
    cover = art[i % 3]
    phone = f"00000001{i:02}"
    drone = i % 3 != 0
    fields = {"Business name":name+" · Demo","Contact person":f"Sample photographer {i+1}",
              "Mobile number":phone,"WhatsApp number":phone,"Email":f"studio{i+1}@example.invalid",
              "Active":"true","Verified":"false","Years of experience":str(i+3),
              "Business description":"Fictional wedding studio. Illustrations and rates are examples. Map shows the area only.",
              "State":"Maharashtra","District":"Dharashiv","Taluka":"Omerga","City / village":"Omerga",
              "Address":area+" area, Omerga, Maharashtra 413606","PIN code":"413606","Service cities":"Omerga, Dharashiv",
              "Google Maps location":"https://www.google.com/maps/search/?api=1&query="+quote_plus(area+", Dharashiv, Maharashtra 413606, India"),
              "Female photographer":str(i%2==0).lower(),"Drone shooting":str(drone).lower(),
              "Live streaming":str(i%3==1).lower(),"Cloud backup":"true","Online photo selection":"true","Advance (%)":"25"}
    events = ["Wedding","Haldi","Reception","Engagement","Mehendi"]
    albums = {"Business logo":[art[(i+1)%3]],"Cover image":[cover],"Events":events}

    def item(group, key, title, **values):
        albums.setdefault(group, []).append(key)
        fields[key+"/Name"] = title
        fields.update({key+"/"+k:str(v) for k,v in values.items()})
        albums[key] = [cover]

    shoots = [("Traditional photography","Photography",7000),("Candid photography","Photography",12000),
              ("Cinematic videography","Videography",18000),("Pre-wedding","Special shoots",9000),
              ("Instagram reels","Social media",2500)]
    if drone:
        shoots.append(("Drone videography","Videography",8000))
    if i%3==1:
        shoots.append(("Live streaming","Videography",6000))
    for n,(title,category,rate) in enumerate(shoots):
        item("Shoot services",f"s{n}",title,Category=category,Price=rate+i*250,Unit="Per reel" if n==4 else "Full day",
             **{"Duration (hours)":2 if n==4 else 8,"Delivery days":10,"Extra hour (₹)":1200})
    item("Equipment","camera","Sony A7 IV",Category="Camera",Quantity=2)
    item("Equipment","light","LED panels",Category="Lighting",Quantity=3)
    item("Team members","lead",fields["Contact person"],Specialisation="Candid photography")
    item("Products","book","Wedding album",Category="Wedding album",Price=7500,Sheets=30,Size="12 × 36 inches")
    item("Additional charges","express","Express delivery",Price=3000,Unit="Per event")
    item("Portfolio albums","work","Wedding illustrations")
    albums["work"] = art
    albums["work/Styles"] = ["Wedding"]
    for n,(title,rate,ids,functions) in enumerate([
            ("Engagement portraits",18000,[1],[events[3]]),("Wedding essentials",30000,[0,1],events[:1]),
            ("Wedding film",48000,[1,2,4],events[:2]),("Celebration story",65000,[0,1,2,4],events[:3]),
            ("Complete wedding",95000,range(len(shoots)),events)]):
        key = f"p{n}"
        days = 1+n//2
        item("Packages",key,title,Price=rate+i*1500,Discount=1000+n*500,Days=days,Reels=2 if n>=2 else 0,
             **{"Edited photos":100*(n+1),"Delivery days":14+n*4,"Online gallery":"true","Gallery validity (days)":90})
        albums[key+"/Events"] = functions
        albums[key+"/Shoot services"] = [f"s{k}" for k in ids]
        for kind in ["Products","Equipment"]:
            albums[key+"/"+kind] = albums[kind]
        for child in albums[key+"/Shoot services"]:
            fields[key+"/"+child+"/Days"] = str(days)
        for event in functions:
            for role,value in zip(["Photographers","Videographers","Drone operators","Hours"],[1+n//2,int(n>=2),int(drone and n==4),6]):
                fields[key+"/"+event+"/"+role] = str(value)
    return dict(fields=fields,albums=albums,services=[s[0] for s in shoots],images=[])


profiles = [dict(id=str(uuid5(NAMESPACE_URL,f"manglora:omerga:studio:{i}")),version=0,demo=True,data=studio(i,name))
            for i,name in enumerate(names)]
out = Path(__file__).resolve().parents[1]/"src/main/resources/db/changelog/009-omerga-photographers.sql"
with out.open("w",encoding="utf8") as sql:
    print("--liquibase formatted sql\n\n--changeset manglora:012-omerga-photographers context:@omerga-demo",file=sql)
    for row in profiles:
        payload = json.dumps(row["data"],ensure_ascii=False,separators=(",",":")).replace("'","''")
        print(f"INSERT INTO photographer_profiles (id,version,demo,profile_data) VALUES ('{row['id']}',0,TRUE,'{payload}');",file=sql)
if len(sys.argv)>1:
    Path(sys.argv[1]).write_text(json.dumps(profiles,ensure_ascii=False,indent=2),encoding="utf8")
