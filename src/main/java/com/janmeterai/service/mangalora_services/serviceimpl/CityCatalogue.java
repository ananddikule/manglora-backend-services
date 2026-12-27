package com.janmeterai.service.mangalora_services.serviceimpl;

import com.janmeterai.service.mangalora_services.model.HallProfile.Data;
import java.util.*;
import java.util.regex.Pattern;

/**
 * Compact material for model review. Input must already have passed PublicProfileData.publish.
 * Only read planning fields. Album members and links are opaque keys, never prompt text.
 * No date, stock, budget, occasion or cart eligibility checks belong here.
 */
final class CityCatalogue {
    private static final int ROW_LIMIT = 480;
    private static final List<String> GROUPS = List.of(
            "Spaces","Dining areas","Kitchens","Parking areas","Rooms","Furniture","Stages",
            "Technical facilities","Rental slots","Charges","Shoot services","Products","Additional charges",
            "Designs","Group services","Hourly services","Inventory","Food menu","Live counters","Labour",
            "Makeup looks","Artists","Styling services","DJ artists","Sound equipment","Lighting","DJ vehicles",
            "Dance floors","Special effects","Loose flowers","Floral products","Tents & mandaps","Rental items",
            "Catalogue","Vehicle models","Cake designs","Add-ons","Counters","Plate packages","Wedding packages",
            "Packages","Event packages");
    private static final List<String> CHILDREN = List.of("Variants","Vehicles","Weights","Slabs","Bulk","Functions","Meals");
    private static final List<String> LINKS = List.of("Items","Includes","Spaces","Dining areas","Kitchens",
            "Parking areas","Rooms","Furniture","Stages","Technical facilities","Shoot services","Products",
            "Vehicle models","Cake designs","Add-ons","Areas","Equipment");
    private static final List<String> VENDORS = List.of("Caterers","Decorators","Photographers","DJ & Sound",
            "Florists","Makeup artists","Accommodation","Transportation","Tent providers","Furniture");

    private static final List<String> ROOT = List.of("Minimum guests","Maximum guests","Property guest limit",
            "Capacity","Rain backup available","Rain backup seats","Whole price","meal/Breakfast","meal/Lunch",
            "meal/Dinner","Minimum preparation time","Advance booking days","Service radius (km)","Team size",
            "Advance (%)","Advance payment (%)","Security deposit (₹)","Delivery charges (₹)","Free delivery",
            "Food tasting charge (₹)","Non-vegetarian food","Outside catering","Outside decorators",
            "Early check-in fee (₹)","Late checkout fee (₹)","Early morning charge (₹)","Extra hour (₹)",
            "Electricity (₹ per unit)","AC (₹ per hour)","Minimum guaranteed plates","Extra plate charge (₹)",
            "Minimum booking amount (₹)","Minimum advance booking days","Minimum order (₹)","Minimum order amount (₹)",
            "Transportation (₹/km)","Transportation charge (₹)","Free distance (km)","Additional charges (₹/km)",
            "Transport charge (₹/km)","Delivery radius (km)","Free delivery above (₹)","Extra delivery charge (₹/km)",
            "Extra artist (₹)","Additional hour (₹)","Extra labour (₹/person)","Extra setup hour (₹)",
            "Additional rental day (₹)","Urgent decoration (₹)","Extra day (₹)");
    private static final List<String> RATES = List.of("Price","Unit","Rate","Rent","Discount","MRP","Extra",
            "Deposit","Trial fee","Additional person","Overtime","Extra bed","Weekday (₹)","Weekend (₹)",
            "Deposit (₹)","Extra day (₹)","Extra hour (₹)","Minimum fare (₹)","Minimum km","Extra km (₹)",
            "Driver per day (₹)","Half day (₹)","Full day (₹)","Waiting per hour (₹)","Night charges (₹)",
            "Additional day (₹)","Per hour (₹)","Per day (₹)","Per person (₹)","Overtime (₹ per hour)",
            "Wedding season (₹)","Muhurat (₹)","Off-season (₹)","Backup fee (₹)","Waterproof tent (₹)",
            "Backup included","Backup seats","Child","Damage","Installation","Transportation","Delivery",
            "Extra sheet (₹)","Extra artist","Extra hour","Extra guest","Duration (hours)","Delivery days",
            "Free","Included","Quote","Request","Mandatory","Refundable","GST","Mode","Status","From","Until",
            "Stock","Minimum","Maximum","Min","Max","Minimum guests","Maximum guests","Min guests","Max guests");
    private static final List<String> DETAILS = List.of(
            "Guests","Guests per room","Count","Quantity","Servings","Weight","Capacity","Seats","Seats per batch",
            "Floating","Meal capacity","Minimum area","Meal","Type","Setting","AC","Duration","Days","Hours",
            "Minimum hours","Event","Override","Slot","Start","End","Day","Timing","Cars","Two-wheelers",
            "Minutes per batch","Air conditioning","Preference","Serving","Level","Artists","Photographers",
            "Videographers","Drone operators","Reels","Edited photos","Tiers","Hand coverage","Feet coverage");
    private static final List<String> TAGS = List.of("Events","Events supported","Event type","Diet",
            "Food preferences","Food preference","Cuisine","Languages","For","Customer","Included","Food options");
    private static final List<String> COMPONENT = List.of("Qty","Quantity","Days","Km","Extra","Extra charge","Mode",
            "Additional fee (₹)","Upgrade","Required","Reserved cars","Reserved bikes");
    private static final Pattern SENSITIVE = Pattern.compile(
            "(?iu)@|://|\\b(?:www\\.|photo:|data:|tel:|content:)|[\\p{L}\\d]\\.[a-z]{2,}\\b"
            + "|[0-9a-f]{8}-[0-9a-f]{4}-|[a-z0-9+/]{32,}|(?:\\d[ .()+-]*){9}|[*•]{3,}");
    private static final Pattern NUMBER = Pattern.compile("[0-9]{1,12}(?:\\.[0-9]{1,3})?");
    private static final Pattern SEPARATORS = Pattern.compile("[\\p{C}\\s|;<>\\[\\]{}]+");

    private final boolean compact;
    private final Data data;
    private final String kind;
    private final List<String> rows = new ArrayList<>();
    private final StringBuilder row = new StringBuilder();

    private CityCatalogue(PublicProfileService.Profile profile,boolean compact) {
        this.compact = compact;
        data = profile.data();
        kind = profile.service();
    }

    static List<String> rows(PublicProfileService.Profile profile) {
        return rows(profile,false);
    }

    // On broad searches keep every item and price, sharing provider-level tags and
    // omitting repeated descriptions of non-priced package components.
    static List<String> rows(PublicProfileService.Profile profile,boolean compact) {
        return new CityCatalogue(profile,compact).project();
    }

    private List<String> project() {
        List<String> basics = values("",ROOT);
        tags(basics,"");
        add("Provider",basics);
        fees("Facilities","fee/",album("Facilities"));
        fees("Gifts","gift/",album("Gifts"));
        fees("Personalisation","add/",album("Personalisation"));
        if (kind.equals("TRANSPORTATION")) fees("Extras","extra/",album("Wedding extras"));
        if (kind.equals("HALL")) {
            for (String vendor : VENDORS) add(vendor,values(vendor+"/",List.of("Policy","Entry fee (₹)")));
        }
        switch (kind) {
            case "EVENT_ANCHORS", "PRINTING_SERVICES", "DESSERTS" -> {
                for (String service : data.services()) {
                    String key = switch (kind) {
                        case "EVENT_ANCHORS" -> "event/"+service;
                        case "PRINTING_SERVICES" -> "service/"+service;
                        default -> data.fields().getOrDefault("item/"+service,"dish/"+service);
                    };
                    item("Services",key,safe(service),true);
                    if (kind.equals("DESSERTS")) {
                        for (String variant : album("variants/"+key))
                            item(safe(service)+" variants",variant,name(variant),false);
                    }
                }
            }
            default -> add("Services",labels(data.services()));
        }
        if (kind.equals("MAKEUP_ARTIST") || kind.equals("FIRECRACKER_SERVICES")) group("Services");
        for (String group : GROUPS) group(group);
        flush();
        return rows.isEmpty() ? List.of("No listed items or rates") : List.copyOf(rows);
    }

    private void group(String group) {
        for (String id : album(group)) item(group,id,name(id),true);
    }

    private void item(String group, String id, String label, boolean parent) {
        String title = group+" / "+(label.isBlank() ? "item" : label);
        String prefix = id+"/";
        List<String> details = kind.equals("PRINTING_SERVICES") ? List.of("price","unit","minimum","time") : RATES;
        List<String> facts = values(prefix,details);
        if (kind.equals("FLORISTS")) {
            facts.addAll(values(prefix,List.of("Material","Quantity included")));
            if (compact) facts.addAll(values(prefix,List.of("Event")));
            for(String tag:List.of("Flowers","Colours"))
                for(String value:labels(album(prefix+tag)))facts.add(tag+"="+value);
        }
        if (!compact) {
            facts.addAll(values(prefix,DETAILS));
            tags(facts,prefix);
        } else facts.addAll(values(prefix,List.of("Seats","Capacity","Weight","Servings","Setting","Meal")));
        if (group.endsWith("Meals")) {
            String menu = field(prefix+"Menu");
            if (album("Plate packages").contains(menu)) facts.add("menu="+name(menu));
        }
        if (kind.equals("FIRECRACKER_SERVICES")) {
            String category = field(prefix+"Category");
            if (album("Categories").contains(category)) facts.add("category="+name(category));
        }
        if (kind.equals("CATERERS") && group.equals("Plate packages")) {
            Set<String> categories = new LinkedHashSet<>();
            for (String child : album(prefix+"Items")) {
                String category = album("Live counters").contains(child) ? "Live counters" : field(child+"/Category");
                if (!categories.add(category)) continue;
                String key = prefix+"rules/"+category.replace("%","%25").replace("/","%2F")+"/";
                List<String> rule = values(key,List.of("Min","Max","Extra"));
                if (!rule.isEmpty()) facts.add(safe(category)+"("+String.join(" ",rule)+")");
            }
        }
        for (String link : LINKS) {
            for (String child : album(prefix+link)) {
                String childName = name(child);
                if (childName.isEmpty()) continue;
                List<String> terms = values(prefix+child+"/",compact && !kind.equals("FLORISTS") ?
                        List.of("Extra","Extra charge","Additional fee (₹)","Upgrade") : COMPONENT);
                if (compact && terms.isEmpty()) continue;
                String item = "+"+childName;
                if (!terms.isEmpty()) item += "("+String.join(" ",terms)+")";
                if (title.length()+item.length()+2 > ROW_LIMIT) add(title+" + "+childName,terms);
                else facts.add(item);
            }
        }
        add(title,facts.isEmpty() ? List.of("no listed rate") : facts);
        if (kind.equals("CAKES")) fees(title,prefix+"fee/",album(prefix+"Flavours"));
        if (!parent) return;
        for (String groupName : CHILDREN) {
            int number = 0;
            for (String child : album(prefix+groupName)) {
                String key = groupName.equals("Functions") && kind.equals("HALL") ? prefix+child : child;
                String childName = groupName.equals("Vehicles") ? "#"+(++number) : name(key);
                item(label+" "+groupName,key,childName,false);
            }
        }
    }

    private void fees(String title, String prefix, List<String> options) {
        for (String option : options) {
            String fee = field(prefix+option);
            if (NUMBER.matcher(fee).matches()) add(title,List.of(safe(option)+" fee="+fee));
        }
    }

    private String name(String id) {
        // A performer or individual vehicle's display name may identify a person or a registration.
        for (String group : List.of("DJ artists","Artists","DJ vehicles"))
            if (album(group).contains(id)) return group+" #"+(album(group).indexOf(id)+1);
        return safe(field(id+"/Name"));
    }

    private void tags(List<String> facts, String prefix) {
        for (String tag : TAGS) {
            List<String> raw = album(prefix+tag);
            if (raw.isEmpty() || !prefix.isEmpty() && raw.equals(album(tag))) continue;
            for (String value : labels(raw)) facts.add(tag+"="+value);
        }
    }

    private static List<String> labels(List<String> raw) {
        return raw.stream().map(CityCatalogue::safe).filter(s -> !s.isBlank()).distinct().toList();
    }

    private List<String> values(String prefix, List<String> keys) {
        List<String> parts = new ArrayList<>();
        for (String key : keys) {
            String value = field(prefix+key);
            if (value.isBlank()) continue;
            if (!NUMBER.matcher(value).matches()) value = safe(value);
            if (value.isBlank()) continue;
            String label = switch (key) {
                case "Price","price" -> "₹";
                case "Unit","unit" -> "/";
                case "Quantity","Qty" -> "×";
                case "Minimum guests","Min guests" -> "minGuests=";
                case "Maximum guests","Max guests" -> "maxGuests=";
                case "Discount" -> kind.equals("CAKES") || kind.equals("TRANSPORTATION") ? "payable=" : "discount=";
                case "Rate" -> kind.equals("TRANSPORTATION") ? "₹/km=" : "rate=";
                default -> key+"=";
            };
            if (label.equals("/") && value.startsWith("Per ")) value = value.substring(4);
            parts.add(label+value);
        }
        return parts;
    }

    private List<String> album(String group) { return data.albums().getOrDefault(group,List.of()); }
    private String field(String key) { return data.fields().getOrDefault(key,"").strip(); }

    static String safe(String value) {
        if (value == null) return "";
        String clean = SEPARATORS.matcher(value).replaceAll(" ").strip();
        if (SENSITIVE.matcher(clean).find()) return "";
        return clean.length() <= 48 ? clean : clean.substring(0,47)+"…";
    }

    // Split between values, keeping the item label next to every amount, even on continuation rows.
    private void add(String title, List<String> parts) {
        // Keep individual catalogue entries addressable so identical terms can be shared across providers.
        flush();
        boolean first = true;
        for (String part : parts) {
            int needed = (first ? title.length()+4 : 1)+part.length();
            if (row.length()+needed > ROW_LIMIT) {
                flush();
                first = true;
            }
            if (first) {
                if (!row.isEmpty()) row.append("; ");
                row.append(title).append(": ");
                first = false;
            } else row.append(' ');
            row.append(part);
        }
    }

    private void flush() {
        if (!row.isEmpty()) rows.add(row.toString());
        row.setLength(0);
    }
}
