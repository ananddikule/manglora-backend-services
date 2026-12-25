package com.janmeterai.service.mangalora_services.serviceimpl;

import com.janmeterai.service.mangalora_services.model.HallProfile.Data;
import java.util.*;
import java.util.regex.Pattern;

/** Project the dynamic profile graph into the structure consumed by the read-only readers. */
final class PublicProfileData {
    private static final Pattern PRIVATE = Pattern.compile(
            "(?i)internal|private|admin|confidential|document|registration|licen[cs]e|insurance|inspection|identity"
            +"|certificate|permissions|approval status|permission status|gst[ _-]*(number|no|in)|fssai(?! verified)"
            +"|(?:^|/)(doc|permit|draft|password|secret|token|account number|bank details|id proof|aadhaar|pan number)(?:/|$)"
            +"|verification status|owner id|last code|sequence");
    private static final Pattern DEVICE = Pattern.compile(
            "(?im)^\\s*(?:(?:content|file|android\\.resource|intent|javascript|blob|data|ftp):|/|[a-z]:[\\\\/])");
    private static final Pattern PHOTO = Pattern.compile(
            "photo:[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");
    private static final Set<String> ANCHOR_PRIVATE=Set.of("Address","Google Maps location","Landmark","PIN code");
    private static final Set<String> PACKAGES=Set.of("Packages","Wedding packages","Plate packages","Event packages");
    private static final Set<String> CHILD_LISTS=Set.of("Variants","Vehicles","Weights","Slabs","Bulk","Functions","Meals");

    private final String kind;
    private final Map<String,String> fields;
    private final Map<String,List<String>> albums;
    private final Set<String> hidden = new HashSet<>();
    private final Set<String> packages = new HashSet<>();
    private final Set<String> hiddenNames = new HashSet<>();
    private final Set<String> restrictedMedia = new HashSet<>();

    private PublicProfileData(String kind, Data source) {
        this.kind=kind;
        fields=source.fields();
        albums=source.albums();
        PACKAGES.forEach(group -> packages.addAll(album(group)));
    }

    static Data publish(String kind, Data source) {
        return new PublicProfileData(kind,source).project(source);
    }

    private List<String> album(String name) { return albums.getOrDefault(name,List.of()); }
    private boolean enabled(String key) { return Boolean.parseBoolean(fields.get(key)); }

    private void collectHidden(List<String> portfolio) {
        // Fields are indexed by opaque item IDs. A hidden parent owns its fields,
        // galleries and variant records. Packages can reference those records too.
        fields.forEach((key,value) -> {
            int split=key.lastIndexOf('/');
            if (split<=0) return;
            String flag=key.substring(split+1);
            boolean off=switch(flag) {
                case "Hidden","Private" -> Boolean.parseBoolean(value);
                case "Active","Visible","Show to customers","Customer visibility","Published","Approved" ->
                        "false".equalsIgnoreCase(value);
                default -> false;
            };
            if (off) hidden.add(key.substring(0,split));
        });
        if ("HALL".equals(kind)) hidden.addAll(album("Availability"));
        if ("FIRECRACKER_SERVICES".equals(kind)) {
            for (String group:List.of("Services","Categories","Products")) {
                for (String id:album(group)) if (!enabled(id+"/Active")) hidden.add(id);
            }
            for (String id:album("Products")) {
                String category=fields.get(id+"/Category");
                if (!enabled(id+"/Visible") || !enabled(id+"/Approved")
                        || category==null || !album("Categories").contains(category) || hidden.contains(category))
                    hidden.add(id);
            }
        }
        if (!hidden.isEmpty()) {
            int count;
            do {
                count=hidden.size();
                albums.forEach((key,items)->{
                    int split=key.lastIndexOf('/');
                    if (split<1) return;
                    String owner=key.substring(0,split);
                    if (hidden.contains(owner) && CHILD_LISTS.contains(key.substring(split+1)))
                        hidden.addAll(items);
                    if (key.startsWith("variants/") && hidden.contains(key.substring(9))) hidden.addAll(items);
                    String parent=key.substring(0,key.indexOf('/'));
                    if (packages.contains(parent) && !Collections.disjoint(items,hidden)) hidden.add(parent);
                });
                fields.forEach((key,value)->{
                    int split=key.indexOf('/');
                    if (split<1 || !hidden.contains(value)) return;
                    String parent=key.substring(0,split);
                    if (packages.contains(parent) || key.endsWith("/Parent")) hidden.add(parent);
                });
            } while (hidden.size()!=count);
        }
        // An unpublished camera kit is omitted without withdrawing the package itself.
        if (hideKit()) hidden.addAll(album("Equipment"));
        for (String id:hidden) {
            String name=fields.get(id+"/Name");
            if (name!=null && !name.isBlank()) hiddenNames.add(name);
        }
        // A copied reference cannot make a private document or a hidden photo public.
        // Demo artwork is shared deliberately by multiple galleries.
        if (hiddenKey("Portfolio")) restrictMedia(portfolio);
        albums.forEach((key,items)->{
            if (hiddenKey(key)) restrictMedia(items);
        });
    }

    private void restrictMedia(List<String> items) {
        for (String item:items) {
            if (item.startsWith("photo:") || item.startsWith("http://") || item.startsWith("https://"))
                restrictedMedia.add(item);
        }
    }

    private boolean hideKit() { return "PHOTOGRAPHER".equals(kind) && !enabled("Show kit"); }

    private boolean hiddenKey(String key) {
        if (PRIVATE.matcher(key).find()) return true;
        if ("EVENT_ANCHORS".equals(kind)) {
            if (ANCHOR_PRIVATE.contains(key)) return true;
            if ("Anchor name".equals(key) && !fields.getOrDefault("Stage name","").isBlank()) return true;
            if (("Latitude".equals(key) || "Longitude".equals(key))
                    && fields.getOrDefault("Public service point","").isBlank()) return true;
        }
        if (hideKit() && (key.equals("Equipment") || key.endsWith("/Equipment"))) return true;
        if ("HALL".equals(kind) && key.equals("Availability")) return true;
        if (hidden.isEmpty()) return false;
        String path="/"+key+"/";
        for (String id:hidden) if (path.contains("/"+id+"/")) return true;
        return false;
    }

    private boolean publicValue(String value) {
        if (value==null || hidden.contains(value) || restrictedMedia.contains(value) || DEVICE.matcher(value).find())
            return false;
        return !value.startsWith("photo:") || PHOTO.matcher(value).matches();
    }

    // These service lists use display names, not record IDs. In particular, a
    // hidden custom dessert must not reappear under its default dish/<name> ID.
    private boolean publicService(String name) {
        if (!publicValue(name) || hiddenNames.contains(name)) return false;
        return switch (kind) {
            case "DESSERTS" -> !hidden.contains(fields.getOrDefault("item/"+name,"dish/"+name));
            case "EVENT_ANCHORS" -> !hidden.contains("event/"+name);
            case "PRINTING_SERVICES" -> !hidden.contains("service/"+name);
            default -> true;
        };
    }

    private Data project(Data source) {
        collectHidden(source.images());
        Map<String,List<String>> visibleAlbums=new LinkedHashMap<>();
        Map<String,String> visibleFields=new LinkedHashMap<>();
        albums.forEach((key,values)->{
            if (hiddenKey(key)) return;
            List<String> visible=values.stream().filter(this::publicValue).filter(v->!hiddenNames.contains(v)).toList();
            if (!visible.isEmpty()) visibleAlbums.put(key,visible);
        });
        List<String> images=hiddenKey("Portfolio") ? List.of() : source.images().stream().filter(this::publicValue).toList();
        fields.forEach((key,value)->{
            if (hiddenKey(key) || !publicValue(value)) return;
            if (key.equals("Featured video") || value.startsWith("photo:")) {
                if (!images.contains(value) && visibleAlbums.values().stream().noneMatch(items->items.contains(value))
                        && fields.entrySet().stream().noneMatch(e->!hiddenKey(e.getKey()) &&
                        (e.getKey().endsWith("Links") || e.getKey().equals("YouTube") || e.getKey().equals("Reels"))
                        && e.getValue().lines().anyMatch(value::equals))) return;
            }
            visibleFields.put(key,value);
        });
        return new Data(visibleFields,visibleAlbums,source.services().stream().filter(this::publicService).toList(),images);
    }
}
