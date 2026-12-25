"""Generate fictional Omerga profiles with area searches and sample prices."""
import sys
import json
from pathlib import Path
from uuid import uuid5, NAMESPACE_URL
from urllib.parse import quote_plus

names = ["Kesar Pangat","Sahyadri Kitchen","Annapurna Thali","Tulsi Caterers","Amrai Banquets",
         "Deccan Spice","Saffron Ladle","Mogra Hospitality","Swaraj Rasoi","Indrayani Feasts"]
areas = ["Omerga Bus Stand","Adarsh Mahavidyalaya Omerga","Municipal Circle Omerga","Omerga Bazar Post Office","Omerga"]


def caterer(i, name):
    area = areas[i % len(areas)]
    phone = f"00000004{i:02}"
    art = ["demo:peach","demo:royal","demo:marigold"]
    nonveg = i%3==2
    cuisine = ["Maharashtrian","Punjabi","Kolhapuri","North Indian","Gujarati"][i%5]
    f = {"Business name":name+" · Demo","Contact person":f"Demo caterer {i+1}",
         "Mobile number":phone,"WhatsApp number":phone,"Email":f"caterer{i+1}@example.invalid",
         "Active":"true","Verified":"false","Years of experience":str(3+i),"Team size":str(18+i*2),
         "Business description":"Sample wedding kitchen. Illustrations and rates are examples. Map shows the area only.",
         "State":"Maharashtra","District":"Dharashiv","Taluka":"Omerga","City / village":"Omerga",
         "Address":area+" area, Omerga, Maharashtra 413606","PIN code":"413606",
         "Google Maps location":"https://www.google.com/maps/search/?api=1&query="+quote_plus(area+", Dharashiv, Maharashtra 413606, India"),
         "Minimum guests":"50","Maximum guests":str(1200+100*i),"Advance (%)":"25",
         "Serving staff":"true","Buffet setup":"true","Custom menu available":"true",
         "Free food tasting":str(i%2==0).lower(),"Paid food tasting":str(i%2==1).lower()}
    if i%2:
        f["Food tasting charge (₹)"]="500"
    a = {"Business logo":[art[(i+1)%3]],"Cover image":[art[i%3]],"Buffet arrangements":[art[i%3]],
         "Catering type":["Per Plate","Buffet","Traditional Pangat","Live Counters","Complete Catering"],
         "Diet":["Both" if nonveg else "Pure Vegetarian"],"Cuisine":list(dict.fromkeys(["Maharashtrian",cuisine]))}

    def item(kind,key,title,**values):
        a.setdefault(kind,[]).append(key)
        f[key+"/Name"] = title
        f.update({key+"/"+k:str(v) for k,v in values.items()})

    menu = [("Breakfast","Poha"),("Breakfast","Idli"),("Beverages","Tea"),
            ("Welcome drinks","Kokum Sharbat"),("Starters","Paneer Tikka"),
            ("Vegetarian main course","Veg Kolhapuri"),("Roti and bread","Chapati"),
            ("Rice and dal","Masale Bhat"),("Rice and dal","Dal Tadka"),
            ("Accompaniments","Papad"),("Sweets and desserts","Shrikhand"),
            ("Sweets and desserts","Gulab Jamun"),("Sweets and desserts","Puran Poli"),
            ("Non-vegetarian main course","Chicken Handi") if nonveg else ("Vegetarian main course","Kaju Masala"),
            ("Beverages","Coffee"),("Accompaniments","Koshimbir")]
    for n,(category,title) in enumerate(menu):
        key=f"d{n}"
        item("Food menu",key,title,Category=category,Unit="Per person",Price=15+5*(n%7),
             Preference="Non-veg" if n==13 and nonveg else "Veg",Spice="Medium" if n in (5,13) else "None")
        a[key+"/Cuisine"]=[cuisine]
    for n,title in enumerate(["Chaat","Tea & Coffee"]):
        key=f"c{n}"
        item("Live counters",key,title,Unit="Per counter",Price=7000+i*200 if n==0 else 3500,
             Capacity=1000,Staff=3,Duration="4 hours")
        a[key+"/Counter dishes"]=["Pani Puri","Bhel"] if n==0 else ["Tea & Coffee"]
        if n==1:
            a[key+"/Items"]=["d2","d14"]
    for n,(title,rate) in enumerate([("Head cook",3500),("Serving staff",850),("Helper",700)]):
        item("Labour",f"staff{n}",title,Price=rate+i*25,Unit="Per day",Staff=1,Materials="Caterer")
    for n,(title,meal,rate,items) in enumerate([
            ("Morning breakfast","Breakfast",110,[0,1,2]),("Pangat lunch","Lunch",260,[5,6,7,8,9,10]),
            ("Sangeet dinner","Dinner",420,[3,4,5,6,7,8,9,11,15]),
            ("Wedding thali","Lunch",350,[3,5,6,7,8,9,12,15]),
            ("Reception buffet","Dinner",550,[3,4,5,6,7,8,9,10,11,12,13,15])]):
        key=f"p{n}"
        item("Plate packages",key,title,Meal=meal,Price=rate+i*10,Unit="Per plate",
             Mode="Customisable" if n==4 else "Fixed",Serving="Unlimited" if n>=3 else "Limited",
             **{"Minimum guests":50,"Maximum guests":1000})
        a[key+"/Items"]=[f"d{k}" for k in items]
        a[key+"/Diet"]=["Both" if n==4 and nonveg else "Pure Vegetarian"]
        a[key+"/Cuisine"]=a["Cuisine"]
        a[key+"/Included"]=["Serving staff","Buffet setup"]
    a["p4/Items"].append("c0")
    f.update({"p4/rules/Sweets and desserts/Min":"1","p4/rules/Sweets and desserts/Max":"2",
              "p4/d11/Required":"true","p4/d12/Upgrade":"25"})
    for n,plan in enumerate([[("Wedding",0,300),("Wedding",3,500)],
            [("Haldi",1,200),("Sangeet",2,300),("Wedding",0,400),("Wedding",3,600),("Reception",4,800)]]):
        key=f"e{n}"
        total=0
        for seq,(event,plate,guests) in enumerate(plan):
            row=key+"/meal/"+str(seq)
            ref=f"p{plate}"
            a.setdefault(key+"/Meals",[]).append(row)
            rate=int(f[ref+"/Price"])
            if plate==4:
                rate-=10
                f[row+"/Rate"]=str(rate)
            total+=rate*guests
            f.update({row+"/Event":event,row+"/Meal":f[ref+"/Meal"],row+"/Menu":ref,row+"/Guests":str(guests)})
        item("Event packages",key,["Wedding day","Full wedding celebration"][n],Price=total-5000*(n+1),Unit="Per event")
    return dict(fields=f,albums=a,services=a["Catering type"],images=[])


profiles = [dict(id=str(uuid5(NAMESPACE_URL,f"manglora:omerga:caterer:{i}")),version=0,demo=True,data=caterer(i,name))
            for i,name in enumerate(names)]
out = Path(__file__).resolve().parents[1]/"src/main/resources/db/changelog/017-omerga-caterers.sql"
with out.open("w",encoding="utf8") as sql:
    print("--liquibase formatted sql\n\n--changeset manglora:020-omerga-caterers context:@omerga-demo",file=sql)
    for row in profiles:
        payload=json.dumps(row["data"],ensure_ascii=False,separators=(",",":")).replace("'","''")
        print(f"INSERT INTO caterer_profiles (id,version,demo,profile_data) VALUES ('{row['id']}',0,TRUE,'{payload}');",file=sql)
if len(sys.argv)>1:
    Path(sys.argv[1]).write_text(json.dumps(profiles,ensure_ascii=False,indent=2),encoding="utf8")
