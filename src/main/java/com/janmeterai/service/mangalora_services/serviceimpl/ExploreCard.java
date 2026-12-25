package com.janmeterai.service.mangalora_services.serviceimpl;

import com.janmeterai.service.mangalora_services.model.HallProfile.Data;
import java.net.URI;
import java.util.*;
import java.util.regex.Pattern;

/** Small public card fields. The PostgreSQL write projection mirrors these fallback groups. */
record ExploreCard(String cover,String avatar,List<String> offerings,int packageCount) {
    private static final Set<String> DEMOS=Set.of("demo:royal","demo:peach","demo:marigold",
            "mehendi-demo:arabic","mehendi-demo:bridal");
    private static final Pattern PHOTO=Pattern.compile(
            "photo:[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");
    private static final Pattern VIDEO=Pattern.compile(
            "(?i)^https://(?:[\\w-]+\\.)*(?:youtube\\.com|youtu\\.be|vimeo\\.com)(?:[/:?#]|$)"
            +"|\\.(?:mp4|m4v|avi|mov|mkv|webm|mpeg|mpg|m3u8|3gp|wmv)(?:[?#]|$)");
    private static final Pattern VIDEO_FIELD=Pattern.compile(
            "(?i)(?:^|/)(?:video|videos|featured video|youtube|links|reels|virtual tour)$");
    private static final Pattern REFERENCE=Pattern.compile(
            "(?i)^(?:/|[a-z]:[\\\\/]|(?:https?|content|file|android\\.resource|intent|javascript|blob|data|ftp|photo|demo|mehendi-demo):"
            +"|[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}$)");

    // Input is the compact PostgreSQL row or a sanitised profile in H2 tests.
    static ExploreCard from(String service,boolean demo,Data data,boolean compact) {
        Map<String,List<String>> albums=data.albums()==null ? Map.of() : data.albums();
        Set<String> clips=compact?Set.of():clips(data,albums);
        String cover=image(albums.get("Cover image"),demo,clips);
        // Android stores the portfolio in images[] and appends legacy Portfolio entries.
        if (cover.isEmpty()) cover=image(data.images(),demo,clips);
        if (cover.isEmpty()) cover=image(albums.get("Portfolio"),demo,clips);
        String avatar=image(albums.get("Business logo"),demo,clips);
        if (avatar.isEmpty()) avatar=image(albums.get("Profile photo"),demo,clips);
        if (demo && "EVENT_ANCHORS".equals(service) && DEMOS.contains(cover)) {
            cover=switch(data.fields().getOrDefault("Gender","")) {
                case "Man" -> "demo:anchor-a";
                case "Woman" -> "demo:anchor-b";
                default -> cover;
            };
        }
        Set<String> labels=new LinkedHashSet<>();
        if (data.services()!=null) add(labels,data.services());
        if (labels.isEmpty()) {
            String chips=switch(service) {
                case "HALL" -> "Venue types";
                case "MEHENDI" -> "Customer";
                case "DECORATORS" -> "Event type";
                case "CATERERS" -> "Catering type";
                case "MAKEUP_ARTIST","BRIDAL_SERVICES" -> "For";
                case "DJ","TRANSPORTATION" -> "Services";
                case "FLORISTS","TENT" -> "Types";
                case "FURNITURE" -> "Furniture types";
                case "CAKES" -> "Categories";
                case "EVENT_ANCHORS","FIRECRACKER_SERVICES" -> "Events";
                case "PRINTING_SERVICES" -> "Printing services";
                default -> "";
            };
            if (!chips.isEmpty()) add(labels,albums.getOrDefault(chips,List.of()));
        }
        if (labels.isEmpty()) {
            List<String> groups=switch(service) {
                case "HALL" -> List.of("Spaces");
                case "PHOTOGRAPHER" -> List.of("Shoot services","Products");
                case "MEHENDI","DECORATORS" -> List.of("Designs");
                case "CATERERS" -> List.of("Plate packages","Live counters");
                case "MAKEUP_ARTIST" -> List.of("Services","Makeup looks");
                case "BRIDAL_SERVICES" -> List.of("Styling services","Products");
                case "DJ" -> List.of("Sound equipment","Lighting");
                case "FLORISTS" -> List.of("Loose flowers","Floral products");
                case "TENT" -> List.of("Tents & mandaps","Rental items");
                case "FURNITURE" -> List.of("Catalogue");
                case "TRANSPORTATION" -> List.of("Vehicle models");
                case "ACCOMMODATION" -> List.of("Rooms");
                case "CAKES" -> List.of("Cake designs");
                case "DESSERTS" -> List.of("Counters");
                case "FIRECRACKER_SERVICES" -> List.of("Services","Products");
                default -> List.of();
            };
            for (String group:groups) for (String id:albums.getOrDefault(group,List.of()))
                if (labels.size()<12) addLabel(labels,data.fields().get(id+"/Name"));
        }
        int packages=compact ? Integer.parseInt(data.fields().getOrDefault("Package count","0")) : packageCount(service,data);
        return new ExploreCard(cover,avatar,List.copyOf(labels),packages);
    }

    private static int packageCount(String service,Data data) {
        List<String> groups=switch (service) {
            case "EVENT_ANCHORS","PRINTING_SERVICES","FIRECRACKER_SERVICES" -> List.of();
            case "FURNITURE" -> List.of("Wedding packages");
            case "CATERERS" -> List.of("Plate packages","Event packages");
            case "DECORATORS" -> List.of("Packages","Event packages");
            default -> List.of("Packages");
        };
        Set<String> published=new HashSet<>();
        for (String group:groups) for (String id:data.albums().getOrDefault(group,List.of()))
            if (!data.fields().getOrDefault(id+"/Name","").isBlank()) published.add(id);
        return published.size();
    }

    private static void add(Set<String> labels,List<String> values) {
        for (String value:values) {
            if (labels.size()==12) break;
            addLabel(labels,value);
        }
    }

    private static void addLabel(Set<String> labels,String value) {
        if (value==null) return;
        String text=value.strip();
        if (!text.isEmpty() && text.length()<=160 && !REFERENCE.matcher(text).find()) labels.add(text);
    }

    private static Set<String> clips(Data data, Map<String,List<String>> albums) {
        Set<String> clips=new HashSet<>();
        albums.forEach((label,paths)->{
            if (label.startsWith("Video/") || label.equals("Introduction video")
                    || label.equals("Live performances") || label.equals("Videos")) clips.addAll(paths);
        });
        data.fields().forEach((label,value)->{
            if (VIDEO_FIELD.matcher(label).find()) value.lines().map(String::strip).forEach(clips::add);
        });
        return clips;
    }

    private static String image(List<String> candidates,boolean demo,Set<String> clips) {
        if (candidates==null) return "";
        for (String path:candidates) {
            if (path==null || path.length()>2048 || clips.contains(path) || VIDEO.matcher(path).find()) continue;
            if (demo && DEMOS.contains(path) || PHOTO.matcher(path).matches()) return path;
            if (path.startsWith("https://") && path.equals(ContactMask.text(path))) {
                try {
                    URI uri=URI.create(path);
                    if (uri.getHost()!=null && uri.getUserInfo()==null) return path;
                } catch (IllegalArgumentException invalid) { /* Try another public image. */ }
            }
        }
        return "";
    }
}
