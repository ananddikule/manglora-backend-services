package com.janmeterai.service.mangalora_services.serviceimpl;

import com.janmeterai.service.mangalora_services.model.HallProfile.Data;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import java.util.regex.Pattern;

/**
 * Resolves a customer selection against the latest public profile. Groups match
 * CustomerRates on Android. Only explicitly offered records may be cart lines.
 */
public final class CartCatalog {
    private static final Set<String> HALL_RESOURCES = Set.of("Spaces","Dining areas","Kitchens","Parking areas",
            "Rooms","Furniture","Stages","Technical facilities");
    private static final Set<String> DJ = Set.of("DJ artists","Sound equipment","Lighting",
            "DJ vehicles","Dance floors","Special effects");
    private static final Set<String> TENTS = Set.of("Tents & mandaps","Rental items");
    private static final Set<String> STYLING = Set.of("Styling services","Products");
    private static final Set<String> MAKEUP = Set.of("Services","Makeup looks");
    private static final Set<String> MEHENDI = Set.of("Designs","Group services","Hourly services","Products");
    private static final Set<String> FLOWERS = Set.of("Loose flowers","Floral products");
    private static final Pattern DECIMAL = Pattern.compile("[0-9]{1,12}(?:[.][0-9]{1,3})?");
    private final Data data;
    private final LocalDate eventDate;

    private CartCatalog(Data data,LocalDate eventDate) { this.data=data; this.eventDate=eventDate; }

    public static boolean accepts(String service, Data data, String group, String itemId, String variantId) {
        return accepts(service,data,group,itemId,variantId,null);
    }

    /** Planner quotes have a date. An ordinary catalogue selection still uses today's availability. */
    static boolean accepts(String service, Data data, String group, String itemId, String variantId,LocalDate eventDate) {
        if (service==null || data==null || group==null || itemId==null || itemId.isBlank() || variantId==null
                || !Boolean.parseBoolean(data.fields().getOrDefault("Active","true"))) return false;
        return new CartCatalog(data,eventDate).offered(service,group,itemId,variantId);
    }

    private boolean offered(String service, String group, String id, String variant) {
        boolean simple=variant.isEmpty();
        if (service.equals("EVENT_ANCHORS") || service.equals("PRINTING_SERVICES")) {
            String rates=service.equals("EVENT_ANCHORS") ? "Event rates" : "Printing services";
            return simple && group.equals(rates) && data.services().contains(id);
        }
        if (service.equals("DESSERTS") && group.equals("Desserts")) {
            String base=data.fields().getOrDefault("item/"+id,"dish/"+id);
            return data.services().contains(id) && live(base) && live(variant)
                    && (variant.equals(base) || album("variants/"+base).contains(variant));
        }
        if (service.equals("TRANSPORTATION") && group.equals("Vehicles"))
            return listed("Vehicle models",id) && listed(id+"/Vehicles",variant);

        if (!listed(group,id)) return false;
        boolean pack=group.equals("Packages");
        if (service.equals("CAKES") && group.equals("Cake designs")) return listed(id+"/Weights",variant);
        if (!simple) {
            boolean variants=switch (service) {
                case "MEHENDI" -> group.equals("Designs");
                case "FLORISTS" -> FLOWERS.contains(group);
                case "FURNITURE" -> group.equals("Catalogue");
                default -> false;
            };
            if (!variants || !listed(id+"/Variants",variant)) return false;
        }
        String selected=simple ? id : variant;
        return switch (service) {
            case "HALL" -> !flag(id+"/Included") && !flag(id+"/Free")
                    && (pack ? venuePackage(id) : group.equals("Spaces") || group.equals("Rental slots"));
            case "PHOTOGRAPHER" -> (pack || group.equals("Shoot services") || group.equals("Products"))
                    && (!value(id+"/Price").isBlank() || !value(id+"/Category").isBlank() || flag(id+"/Free"))
                    && (!pack || linked(id,Set.of("Shoot services","Products","Equipment")));
            case "MEHENDI" -> pack ? bundle(id,MEHENDI) : MEHENDI.contains(group)
                    && (!group.equals("Products") || count(id+"/Stock")>=Math.max(1,count(id+"/Minimum")));
            case "DECORATORS" -> decoration(group,id);
            case "CATERERS" -> catering(group,id);
            case "MAKEUP_ARTIST" -> pack ? bundle(id,MAKEUP) : MAKEUP.contains(group);
            case "BRIDAL_SERVICES" -> pack ? bundle(id,STYLING) : group.equals("Styling services")
                    || group.equals("Products") && count(id+"/Stock")>0 && hasSaleOrRental(id);
            case "DJ" -> pack ? bundle(id,DJ) : DJ.contains(group) && count(id+"/Stock")>0;
            case "FLORISTS" -> pack ? flowerAvailable(id) && bundle(id,FLOWERS)
                    : FLOWERS.contains(group) && flowerAvailable(id) && (simple || flowerAvailable(variant));
            case "TENT" -> pack ? bundle(id,TENTS) : TENTS.contains(group) && count(id+"/Stock")>0;
            case "FURNITURE" -> group.equals("Wedding packages") ? bundle(id,Set.of("Catalogue"))
                    : group.equals("Catalogue") && (value(selected+"/Stock").isEmpty() || count(selected+"/Stock")>0);
            case "TRANSPORTATION" -> pack && vehiclePackage(id);
            case "ACCOMMODATION" -> pack ? roomPackage(id) : group.equals("Rooms") && count(id+"/Count")>0;
            case "CAKES" -> pack && linked(id,Set.of("Cake designs","Add-ons"));
            case "DESSERTS" -> group.equals("Counters") || pack && album(id+"/Includes").stream().allMatch(this::live);
            case "FIRECRACKER_SERVICES" -> flag(id+"/Active") && (group.equals("Services")
                    || group.equals("Products") && flag(id+"/Visible") && flag(id+"/Approved")
                    && album("Categories").contains(value(id+"/Category")) && flag(value(id+"/Category")+"/Active"));
            default -> false;
        };
    }

    private boolean linked(String pack, Set<String> groups) {
        for (String group:groups)
            for (String child:album(pack+"/"+group)) if (!listed(group,child)) return false;
        return true;
    }

    private boolean venuePackage(String id) {
        if (!linked(id,HALL_RESOURCES)) return false;
        for (String key:List.of("Primary","Backup")) {
            String room=value(id+"/"+key);
            if (!room.isEmpty() && !listed("Spaces",room)) return false;
        }
        return true;
    }

    // Do not accept a package if any required component has gone out of stock.
    // Flower quantities can be fractional. Some catalogues have unlimited stock.
    private boolean bundle(String pack, Set<String> groups) {
        List<String> items=album(pack+"/Items");
        if (items.isEmpty()) return false;
        for (String id:items) {
            String group=componentGroup(groups,id);
            if (group==null) return false;
            String key=pack+"/"+id+"/Qty";
            if (FLOWERS.contains(group)) {
                BigDecimal amount=number(key);
                if (!flowerAvailable(id) || amount.signum()<=0 || !value(id+"/Stock").isEmpty()
                        && amount.compareTo(number(id+"/Stock"))>0) return false;
                continue;
            }
            int qty=count(key);
            if (qty==0) return false;
            if (DJ.contains(group) || TENTS.contains(group) || group.equals("Products")
                    || group.equals("Catalogue") && !value(id+"/Stock").isEmpty()) {
                if (qty>count(id+"/Stock")) return false;
            }
            if (group.equals("Group services") && (qty<count(id+"/Minimum")
                    || count(id+"/Maximum")>0 && qty>count(id+"/Maximum"))) return false;
            if (group.equals("Hourly services") && value(id+"/Unit").equals("Per hour")
                    && qty<count(id+"/Minimum hours")) return false;
        }
        return true;
    }

    private String componentGroup(Set<String> groups,String id) {
        for (String group:groups) {
            if (listed(group,id)) return group;
            if (group.equals("Catalogue") || group.equals("Designs") || FLOWERS.contains(group)) {
                for (String parent:album(group)) if (live(parent) && listed(parent+"/Variants",id)) return group;
            }
        }
        return null;
    }

    private boolean flowerAvailable(String id) {
        String date=(eventDate==null?LocalDate.now(ZoneId.of("Asia/Kolkata")):eventDate).toString();
        return !value(id+"/Status").equals("Out of stock") && value(id+"/From").compareTo(date)<=0
                && (value(id+"/Until").isEmpty() || value(id+"/Until").compareTo(date)>=0)
                && (value(id+"/Stock").isEmpty() || number(id+"/Stock").signum()>0);
    }

    private boolean hasSaleOrRental(String id) {
        String mode=value(id+"/Mode");
        return mode.equals("Both") || mode.equals("Sale") || mode.equals("Rental")
                || !value(id+"/Price").isEmpty() || flag(id+"/Free");
    }

    private boolean decoration(String group,String id) {
        if (group.equals("Inventory")) return count(id+"/Stock")>0 && hasSaleOrRental(id);
        if (group.equals("Designs") || group.equals("Packages")) {
            if (group.equals("Packages") && album(id+"/Items").isEmpty()) return false;
            return decorationsFit(id,BigDecimal.ONE,new HashMap<>(),new HashMap<>());
        }
        if (!group.equals("Event packages") || album(id+"/Functions").isEmpty()) return false;
        // Rentals return at each function, sold inventory stays consumed.
        Map<String,BigDecimal> sold=new HashMap<>();
        for (String function:album(id+"/Functions"))
            if (album(function+"/Items").isEmpty()
                    || !decorationsFit(function,BigDecimal.ONE,new HashMap<>(sold),sold)) return false;
        return true;
    }

    private boolean decorationsFit(String parent, BigDecimal factor, Map<String,BigDecimal> used,
                                   Map<String,BigDecimal> sold) {
        for (String id:album(parent+"/Items")) {
            String key=parent+"/"+id+"/";
            if (flag(key+"Optional")) continue;
            BigDecimal qty=factor.multiply(number(key+"Qty"));
            if (qty.signum()==0) return false;
            if (listed("Inventory",id)) {
                if (used.merge(id,qty,BigDecimal::add).compareTo(number(id+"/Stock"))>0) return false;
                String mode=value(id+"/Mode");
                if (mode.equals("Sale") || mode.equals("Both") && value(key+"Mode").equals("Sale"))
                    sold.merge(id,qty,BigDecimal::add);
            } else if (!listed("Designs",id) || album("Designs").contains(parent)
                    || !decorationsFit(id,qty,used,sold)) return false;
        }
        return true;
    }

    private boolean catering(String group,String id) {
        return switch (group) {
            case "Labour" -> true;
            case "Food menu" -> number(id+"/Price").signum()>0;
            case "Live counters" -> album(id+"/Items").stream().allMatch(item->listed("Food menu",item));
            case "Plate packages" -> !album(id+"/Items").isEmpty() && album(id+"/Items").stream()
                    .allMatch(item->listed("Food menu",item) || listed("Live counters",item) && catering("Live counters",item));
            case "Event packages" -> !album(id+"/Meals").isEmpty() && album(id+"/Meals").stream().allMatch(row->{
                String menu=value(row+"/Menu");
                return listed("Plate packages",menu) && catering("Plate packages",menu);
            });
            default -> false;
        };
    }

    private boolean vehiclePackage(String id) {
        BigDecimal price=number(id+"/Price"),discount=number(id+"/Discount");
        if (price.signum()==0 || !value(id+"/Discount").isEmpty()
                && (discount.signum()==0 || discount.compareTo(price)>0)) return false;
        List<String> models=album(id+"/Vehicle models");
        for (String model:models) {
            String key=id+"/"+model+"/";
            int qty=count(key+"Qty");
            if (!listed("Vehicle models",model) || qty==0 || count(key+"Km")==0
                    || qty>album(model+"/Vehicles").stream().filter(this::live).count()
                    || !value(key+"Extra").isEmpty() && number(key+"Extra").signum()==0) return false;
        }
        return !models.isEmpty();
    }

    private boolean roomPackage(String id) {
        List<String> rooms=new ArrayList<>(album(id+"/Rooms"));
        if (rooms.isEmpty()) rooms.addAll(album("Rooms"));
        if (rooms.isEmpty() || !rooms.stream().allMatch(room->listed("Rooms",room))) return false;
        rooms.sort(Comparator.comparingInt(room->-count(room+"/Guests")));
        boolean all=value(id+"/Count").isEmpty();
        int remaining=all ? Integer.MAX_VALUE : count(id+"/Count");
        if (remaining==0) return false;
        long capacity=0;
        for (String room:rooms) {
            int used=Math.min(remaining,count(room+"/Count"));
            capacity+=(long)used*count(room+"/Guests");
            remaining-=used;
        }
        int guests=count(id+"/Guests");
        return (all || remaining==0) && capacity>0 && (value(id+"/Guests").isEmpty() || guests>0 && guests<=capacity);
    }

    private List<String> album(String group) { return data.albums().getOrDefault(group,List.of()); }
    private String value(String key) { return data.fields().getOrDefault(key,""); }
    private boolean flag(String key) { return Boolean.parseBoolean(value(key)); }
    private boolean live(String id) {
        return !id.isBlank() && !flag(id+"/Hidden") && !"false".equalsIgnoreCase(value(id+"/Active"));
    }
    private boolean listed(String group,String id) {
        return album(group).contains(id) && live(id) && !value(id+"/Name").isBlank();
    }
    private int count(String key) {
        try { return Math.max(0,Integer.parseInt(value(key))); }
        catch (NumberFormatException invalid) { return 0; }
    }
    private BigDecimal number(String key) {
        String raw=value(key);
        return DECIMAL.matcher(raw).matches() ? new BigDecimal(raw) : BigDecimal.ZERO;
    }
}
