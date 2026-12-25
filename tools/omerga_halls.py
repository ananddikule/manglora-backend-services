"""Generate the fixed Liquibase fixture. All names, rates and contacts are fictional."""
import json
from pathlib import Path
from urllib.parse import quote_plus
from uuid import uuid5, NAMESPACE_URL

venues = [
    ("Parijat Celebration Hall", "Marriage hall", "Omerga Bus Stand", 450, 42000),
    ("Indrayani Garden", "Wedding lawn", "Adarsh Mahavidyalaya Omerga", 650, 55000),
    ("Kesar Courtyard", "Mangal karyalay", "Municipal Circle Omerga", 350, 35000),
    ("Swarangan Banquets", "Banquet hall", "Omerga Bazar Post Office", 500, 48000),
    ("Nilaya Wedding Retreat", "Resort", "Omerga", 850, 82000),
    ("Aamrai Orchard", "Farmhouse", "Omerga Bus Stand", 300, 32000),
    ("Suvarna Pavilion", "Convention centre", "Adarsh Mahavidyalaya Omerga", 1000, 95000),
    ("Mogra Angan", "Community hall", "Municipal Circle Omerga", 250, 25000),
    ("Rangotsav Palace", "Hotel banquet", "Omerga Bazar Post Office", 700, 68000),
    ("Chandani Terrace", "Rooftop", "Omerga", 400, 40000),
]
types = ["Indoor only", "Outdoor only", "Indoor + outdoor", "Entire venue", "Custom combination"]
art = ["demo:royal", "demo:marigold", "demo:peach"]
def venue(i, title, kind, landmark, size, rent):
    fields, albums = {}, {}
    def put(prefix, data):
        fields.update({prefix+k: str(v) for k,v in data.items()})
    def row(group, key, name, **data):
        albums.setdefault(group, []).append(key)
        put(key+"/", {"Name":name, **data})
        return key
    cover = art[i%3]
    put("", {"Business name":title+" · Demo","Contact person":"Sample manager "+str(i+1),
        "Mobile number":"00000000%02d"%(i+1),"WhatsApp number":"00000000%02d"%(i+1),
        "Email":f"venue{i+1}@example.invalid","Active":"true","Verified":"false",
        "Business description":f"Sample {kind.lower()} with a {size}-seat hall, lawn and separate dining. Map shows the surrounding area only.",
        "State":"Maharashtra","District":"Dharashiv","Taluka":"Omerga","City / village":"Omerga",
        "PIN code":"413606","Address":landmark+" area, Omerga, Maharashtra 413606","Landmark":landmark,
        "Google Maps location":"https://www.google.com/maps/search/?api=1&query="+quote_plus(landmark+", Dharashiv, Maharashtra 413606, India"),
        "Property guest limit":size*3,"Parking available":"true","Rain backup available":"true","Rain backup seats":size,
        "Generators":1+i%3,"Backup hours":6+i%4,"Generator capacity (kVA)":75+i*10,
        "Male toilets":5+i,"Female toilets":6+i,"Accessible toilets":2,"Changing rooms":4,
        "Housekeeping staff":"true","Continuous water supply":"true","Bus access":"true",
        "Non-vegetarian food":str(i%2==1).lower(),"Advance (%)":25,"Security deposit (₹)":10000,"Cancellation":"Full refund up to 30 days before the event.",
        "Rescheduling":"One date change subject to availability.","Photography":"true","DJ and music":"true",
        "Venue closing time":"23:00","Music closing time":"22:00","Overnight stay":"true",
        "Internal remarks":"Fictional Omerga test record. Do not contact or book."})
    for vendor in ["Caterers","Decorators","Photographers","DJ & Sound","Florists","Makeup artists","Accommodation","Transportation","Tent providers","Furniture"]:
        fields[vendor+"/Policy"]="Both available"
    albums.update({"Cover image":[cover],"Business logo":[art[(i+1)%3]],
        "Venue types":list(dict.fromkeys([kind,"Banquet hall","Wedding lawn"])),
        "Accessibility":["Wheelchair access","Ramp"],"Comfort":["RO water","Fans","Waiting lounge"],
        "Safety":["Security guards","CCTV","First aid"],"Outdoor":["Garden","Monsoon backup hall"],
        "Events supported":["Wedding","Reception","Engagement","Haldi","Mehendi","Sangeet"],
        "Food preferences":["Pure vegetarian","Jain food"] if i%2==0 else ["Non-vegetarian","Jain food"]})
    for key,name,setting,seats,price,category in [
        ("hall","Main banquet","Indoor",size,rent,"Banquet hall"),
        ("lawn","Celebration lawn","Outdoor",size*2,rent+15000,"Wedding lawn"),
        ("mini","Family hall","Indoor",size//3,rent//2,"Party hall")]:
        row("Spaces",key,name,Setting=setting,Type=category,Seats=seats,Floating=seats*3//2,
            Price=price,AC=str(setting=="Indoor" and i!=7).lower(),Theatre=seats,
            **{"Maximum guests":seats*3//2,"Round tables":seats*2//3,"Stage":"true","Separate entrance":"true"})
        albums[key]=[art[(i+len(key))%3]]
    row("Dining areas","dine","Annapurna dining",Setting="Indoor",Included="true",Chairs=size//2,
        **{"Seats per batch":size//2,"Buffet capacity":size,"Minutes per batch":30,"Guest count":size*2,"Serving counters":6})
    albums["dine/Dining styles"]=["Pangat","Buffet"]
    row("Kitchens","kitchen","Catering kitchen",Included="true",**{"Water supply":"true","Meal capacity":size*2})
    row("Parking areas","park","Guest parking",Cars=size//8,Buses=4,Free="true",CCTV="true",**{"Two-wheelers":size//2})
    albums["park/Parking type"]=["Open parking"]
    for key,category,n,beds,price in [("bride","Bridal room",1,3,0),("groom","Groom room",1,3,0),("guest","AC deluxe",4+i,3,1800+i*100),("dorm","Dormitory",2,15,4000)]:
        row("Rooms",key,category,Category=category,Quantity=n,Price=price,Included=str(not price).lower(),
            AC=str(key!="dorm").lower(),**{"Guests per room":beds,"Beds per room":beds,"Attached bathroom":"true","Check-in":"12:00","Checkout":"10:00"})
    row("Furniture","chair","Banquet chairs",Category="Banquet chairs",Quantity=size*2,Included="true")
    row("Furniture","table","Dining tables",Category="Dining tables",Quantity=size//10,Included="true")
    row("Stages","stage","Wedding stage",Capacity=25,Included="true",**{"Length (ft)":32,"Width (ft)":18,"Stage lighting":"true"})
    row("Technical facilities","power","Generator",Category="Generator",Quantity=1+i%3,Included="true")
    for key,name,start,end,rate in [("am","Morning","06:00","15:00",rent*3//4),("pm","Evening","16:00","23:00",rent*4//5),("day","Full day","06:00","23:00",rent)]:
        row("Rental slots",key,name,Slot=name,Start=start,End=end,Days=1,Price=rate,**{"Weekend (₹)":rate+5000,"Weekday (₹)":rate})
        albums[key+"/Areas"]=["hall","dine"]
    row("Charges","clean","Cleaning",Unit="Per event",Price=2500+i*100,Mandatory="true")
    row("Charges","extra","Overtime",Unit="Per hour",Price=3000)
    row("Gallery albums","photos","Wedding arrangements",Featured="true")
    albums["photos"]=art
    for k,(name,spaces,events,days) in enumerate([
        ("Classic banquet",["hall"],[("Wedding",1,"09:00 – 14:00","hall")],1),
        ("Garden reception",["lawn"],[("Reception",1,"17:00 – 22:00","lawn")],1),
        ("Lawn & banquet",["hall","lawn"],[("Wedding",1,"08:00 – 14:00","lawn"),("Reception",1,"17:00 – 22:00","hall")],1),
        ("Exclusive wedding",["hall","lawn","mini"],[("Haldi",1,"09:00 – 12:00","lawn"),("Mehendi",1,"13:00 – 16:00","mini"),("Sangeet",1,"18:00 – 22:00","hall"),("Wedding",2,"08:00 – 14:00","lawn"),("Reception",2,"17:00 – 22:00","hall")],2),
        ("Family celebrations",["mini","lawn"],[("Engagement",1,"10:00 – 13:00","mini"),("Reception",1,"17:00 – 22:00","lawn")],1)]):
        pack="plan"+str(k)
        guests=[size,size*2,size,size,size//3][k]
        row("Packages",pack,name,Type=types[k],Days=days,Price=[rent+15000,rent+30000,rent*2+25000,rent*4+50000,rent+20000][k],
            Discount=2500*(k+1),Description=name+" with dedicated dining and guest parking.",
            Inclusions="Setup, power backup and cleanup",Exclusions="Food, photography and floral decor",
            **{"Minimum guests":50,"Maximum guests":guests,"Expected guests":guests,"Deposit (₹)":10000,"Extra hour (₹)":3000,"Extra day (₹)":rent})
        albums[pack]=[art[(i+k)%3]]
        if "lawn" in spaces:
            put(pack+"/",{"Primary":"lawn","Backup":"hall","Backup included":"true","Waterproof arrangement":"true"})
        for group in ["Spaces","Dining areas","Kitchens","Parking areas","Rooms","Furniture","Stages","Technical facilities"]:
            chosen=spaces if group=="Spaces" else albums[group]
            if group=="Rooms" and k!=3: chosen=["bride","groom"]+(["guest"] if k==2 else [])
            albums[pack+"/"+group]=chosen
            for child in chosen:
                prefix=pack+"/"+child+"/"
                put(prefix,{"Days":days,"Quantity":fields.get(child+"/Quantity",1)})
                if group in ("Spaces","Dining areas","Kitchens"):
                    put(prefix,{"Usage":"Exclusive","Time":"Full day","Setup minutes":90,"Dismantling minutes":60})
                if child=="park":put(prefix,{"Reserved cars":size//8,"Reserved bikes":size//2})
        for e,(event,day,timing,space) in enumerate(events):
            key="event"+str(e)
            albums.setdefault(pack+"/Functions",[]).append(key)
            prefix=pack+"/"+key+"/"
            put(prefix,{"Name":event,"Day":day,"Timing":timing})
            albums[prefix+"Areas"]=[space,"dine"]
    return {"fields":fields,"albums":albums,"images":[],"services":albums["Venue types"]}

out=Path(__file__).resolve().parents[1]/"src/main/resources/db/changelog/006-omerga-demo.sql"
with out.open("w",encoding="utf8") as sql:
    sql.write("--liquibase formatted sql\n\n--changeset manglora:009-omerga-demo context:@omerga-demo\n--validCheckSum: 9:6844aae9ddd05d66ecebcf2f649791db\n")
    for index,args in enumerate(venues):
        uid=uuid5(NAMESPACE_URL,"manglora:omerga:demo:"+str(index))
        payload=json.dumps(venue(index,*args),ensure_ascii=False,separators=(",",":")).replace("'","''")
        sql.write(f"INSERT INTO hall_profiles (id,version,demo,profile_data) VALUES ('{uid}',0,TRUE,'{payload}');\n")
