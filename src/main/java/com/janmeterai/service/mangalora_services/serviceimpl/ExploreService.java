package com.janmeterai.service.mangalora_services.serviceimpl;

import com.janmeterai.service.mangalora_services.model.HallProfile.Data;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.regex.*;
import java.util.stream.Collectors;
import java.util.zip.GZIPOutputStream;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

@Service
public class ExploreService {
    // Deliberate public allowlist. Never serialize an admin profile, a personal address or a local image URI.
    public record Listing(UUID id, String service, String name, String city, String address,
                          List<String> offerings, boolean verified, boolean demo, Double latitude, Double longitude,
                          String cover, String avatar, int packageCount, boolean mediaResolved,
                          double rating, int reviewCount) {}

    private record Point(double lat, double lng) {}
    private static final Set<String> OMERGA = Set.of("omerga","umarga","umerga","omarga","उमरगा","उमरगा शहर");
    private static final Pattern QUERY = Pattern.compile(
            "(?:[?&](?:query|q)=|^)([+-]?[0-9]{1,2}(?:[.][0-9]+)?),\\s*([+-]?[0-9]{1,3}(?:[.][0-9]+)?)(?:&|$)",Pattern.CASE_INSENSITIVE);
    // Fetch only public aggregates with the city cards. The link covers one service/profile
    // pair, even if the provider account owns several profiles in the same city.
    private static final String LISTINGS = """
        SELECT c.service,c.id,c.demo,c.profile_data,
               COALESCE(ROUND(AVG(r.rating),1),0) AS rating, COUNT(r.rating) AS review_count
        FROM %s c
        LEFT JOIN provider_links p ON p.service=c.service AND p.profile_id=c.id
        LEFT JOIN provider_reviews r ON r.link_id=p.id
        WHERE %s
        """;
    private static final String CITY_VERSIONS = """
        SELECT city_key,revision FROM explore_city_versions
        WHERE city_key IN (:names) ORDER BY city_key
        """;
    // H2 does not install PostgreSQL triggers. Keep its integration tests on the original tables.
    private static final String TEST_LISTINGS = "("+DashboardService.TABLES.entrySet().stream()
            .map(e -> "SELECT '"+e.getKey()+"' AS service,id,demo,profile_data FROM "+e.getValue()+"_profiles")
            .collect(Collectors.joining(" UNION ALL "))+")";

    private record Scope(Set<String> names, String state, String service) {}
    private record Revision(String city, long version) {}
    private record Cached(List<Revision> revisions, Feed feed) {}
    private final Map<Scope,Cached> recent = new LinkedHashMap<>(32,0.75f,true);
    // A busy city can use more space than a small one. Bound both total bytes and key count.
    private static final int MAX_ENTRIES = 32, MAX_BYTES = 8 * 1024 * 1024;
    private long retainedBytes;
    private final NamedParameterJdbcTemplate jdbc;
    private final boolean postgres;
    private final ObjectMapper json;

    @Autowired
    public ExploreService(JdbcTemplate db, ObjectMapper json) {
        this(db,json,Boolean.TRUE.equals(db.execute((ConnectionCallback<Boolean>) connection ->
                "PostgreSQL".equals(connection.getMetaData().getDatabaseProductName()))));
    }

    ExploreService(JdbcTemplate db, ObjectMapper json, boolean postgres) {
        this.jdbc = new NamedParameterJdbcTemplate(db);
        this.json = json;
        this.postgres = postgres;
    }

    /** Both wire formats share a weak validator, computed once from the public representation. */
    public record Feed(byte[] body, byte[] gzip, String etag, Map<String,Integer> categoryCounts) {
        long size() {
            return (long)body.length + (gzip==null ? 0 : gzip.length);
        }

        static Feed encode(byte[] body, Map<String,Integer> categoryCounts) {
            try {
                String tag = Base64.getUrlEncoder().withoutPadding().encodeToString(
                        MessageDigest.getInstance("SHA-256").digest(body));
                byte[] gzip = null;
                if (body.length >= 1024) {
                    ByteArrayOutputStream out = new ByteArrayOutputStream();
                    try (GZIPOutputStream stream = new GZIPOutputStream(out)) {
                        stream.write(body);
                    }
                    if (out.size() < body.length) gzip = out.toByteArray();
                }
                return new Feed(body,gzip,"W/\""+tag+"\"",Map.copyOf(categoryCounts));
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            } catch (NoSuchAlgorithmException e) {
                throw new IllegalStateException(e);
            }
        }
    }

    private static String normalize(String text) {
        return text.strip().toLowerCase(Locale.ROOT).replaceAll("\\s+"," ");
    }

    static String cityKey(String city) {
        String key = normalize(city);
        return OMERGA.contains(key) ? "omerga" : key;
    }

    static String region(String text) {
        String value = normalize(text);
        return switch (value) {
            case "mh", "महाराष्ट्र" -> "maharashtra";
            default -> value;
        };
    }

    private static Point point(Map<String,String> fields, boolean anchor) {
        if (anchor && fields.getOrDefault("Public service point","").isBlank()) return null;
        String lat = fields.getOrDefault("Latitude","").strip();
        String lng = fields.getOrDefault("Longitude","").strip();
        try {
            if (lat.isEmpty() && lng.isEmpty() && !anchor) {
                String link = fields.getOrDefault("Google Maps location","").strip();
                Matcher match = QUERY.matcher(URLDecoder.decode(link, StandardCharsets.UTF_8));
                if (!match.find()) return null;
                lat = match.group(1);
                lng = match.group(2);
            }
            double y = Double.parseDouble(lat), x = Double.parseDouble(lng);
            return Math.abs(y)<=90 && Math.abs(x)<=180 ? new Point(y,x) : null;
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    static String serviceKey(String service) {
        String key = service==null ? "" : service.strip().toUpperCase(Locale.ROOT);
        if (!DashboardService.TABLES.containsKey(key))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Unknown service");
        return key;
    }

    static void validateCity(String city,String state) {
        if (city.isBlank() || city.length()>120 || state.length()>120 || city.indexOf(0)>=0 || state.indexOf(0)>=0)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
    }

    private static Scope scope(String city, String state, String service) {
        validateCity(city,state);
        String key = cityKey(city);
        return new Scope(OMERGA.contains(key) ? OMERGA : Set.of(key),region(state),
                service==null ? null : serviceKey(service));
    }

    static boolean matchesCity(String city, String state, Map<String,String> fields) {
        return matchesCity(scope(city,state,null),fields);
    }

    private static boolean matchesCity(Scope scope, Map<String,String> fields) {
        if (!scope.names().contains(normalize(fields.getOrDefault("City / village","")))) return false;
        String actualState = region(fields.getOrDefault("State",""));
        return scope.state().isEmpty() || actualState.isEmpty() || actualState.equals(scope.state());
    }

    boolean usesCompactListings() {
        return postgres;
    }

    // Explore, the cart and profile details use the same publication and privacy rules.
    static String listingName(String service, Map<String,String> f) {
        String city = f.getOrDefault("City / village","").strip();
        if (city.isEmpty() || !Boolean.parseBoolean(f.getOrDefault("Active","true"))) return null;
        boolean anchor = service.equals("EVENT_ANCHORS");
        String name = anchor ? f.getOrDefault("Stage name","") : f.getOrDefault("Business name","");
        if (name.isBlank()) name = f.getOrDefault(anchor ? "Anchor name" : "Venue name","");
        return name.isBlank() ? null : name.strip();
    }

    static Listing listing(String service, UUID id, boolean demo, Data data) {
        return listing(service,id,demo,data,false,0,0);
    }

    private static Listing listing(String service, UUID id, boolean demo, Data data, boolean compact,
                                   double rating, int reviewCount) {
        Map<String,String> f=data.fields();
        String name=listingName(service,f);
        if (name==null) return null;
        String city=f.get("City / village").strip();
        boolean anchor=service.equals("EVENT_ANCHORS");
        ExploreCard card=ExploreCard.from(service,demo,data,compact);
        Point pin = point(f,anchor);
        // Feed caches are shared across viewers. Contact details belong only to approved detail responses.
        return new Listing(id, service, ContactMask.text(name), ContactMask.text(city),
            ContactMask.text(f.getOrDefault(anchor ? "Public service point" : "Address","").strip()),
            card.offerings().stream().map(ContactMask::text).toList(),
            Boolean.parseBoolean(f.get("Verified")),demo,
            pin == null ? null : pin.lat(),pin == null ? null : pin.lng(),card.cover(),card.avatar(),card.packageCount(),
            !compact || (data.albums()!=null && f.containsKey("Package count")), rating, reviewCount);
    }

    @Transactional(readOnly=true, isolation=Isolation.REPEATABLE_READ)
    public Feed feed(String city, String state) {
        return feed(city,state,null);
    }

    // The revision and rows must come from the same database snapshot. A committed move,
    // edit or deletion invalidates cached copies on every application instance.
    @Transactional(readOnly=true, isolation=Isolation.REPEATABLE_READ)
    public Feed feed(String city, String state, String service) {
        Scope scope = scope(city,state,service);
        if (!postgres) return encode(scope);
        List<Revision> revisions = jdbc.query(CITY_VERSIONS, Map.of("names",scope.names()),
                (row,i) -> new Revision(row.getString(1),row.getLong(2)));
        synchronized (recent) {
            Cached cached = recent.get(scope);
            if (cached!=null && cached.revisions().equals(revisions)) return cached.feed();
        }
        Feed feed = encode(scope);
        if (feed.size() <= MAX_BYTES) {
            synchronized (recent) {
                Cached replaced = recent.put(scope,new Cached(revisions,feed));
                if (replaced!=null) retainedBytes -= replaced.feed().size();
                retainedBytes += feed.size();
                while (recent.size()>MAX_ENTRIES || retainedBytes>MAX_BYTES) {
                    retainedBytes -= recent.remove(recent.keySet().iterator().next()).feed().size();
                }
            }
        }
        return feed;
    }

    private Feed encode(Scope scope) {
        // Keep availability alongside the cached feed. Opening search doesn't have
        // to deserialize every listing or build the full text index.
        var cards=listings(scope);
        Map<String,Integer> counts=new HashMap<>();
        for(Listing card:cards)counts.merge(card.service(),1,Integer::sum);
        return Feed.encode(json.writeValueAsBytes(cards),counts);
    }

    @Transactional(readOnly=true)
    public List<Listing> inCity(String city, String state) {
        return listings(scope(city,state,null));
    }

    private List<Listing> listings(Scope scope) {
        Set<String> names = scope.names();
        List<Listing> listings = new ArrayList<>();
        String sql = postgres ? LISTINGS.formatted("explore_listings","c.city_key IN (:names)")
                : LISTINGS.formatted(TEST_LISTINGS,"1=1");
        Map<String,Object> parameters = new HashMap<>();
        parameters.put("names",names);
        if (scope.service()!=null) {
            sql += " AND c.service = :service";
            parameters.put("service",scope.service());
        }
        jdbc.query(sql+" GROUP BY c.service,c.id,c.demo,c.profile_data ORDER BY c.service,c.id", parameters, (RowCallbackHandler) row -> {
            Data data = json.readValue(row.getString("profile_data"), Data.class);
            if (!matchesCity(scope,data.fields())) return;
            String service=row.getString("service");
            // PostgreSQL triggers maintain compact public cards. H2 reads original profiles.
            if (!postgres) data=PublicProfileData.publish(service,data);
            Listing card = listing(service,row.getObject("id",UUID.class),row.getBoolean("demo"),data,postgres,
                    row.getDouble("rating"),row.getInt("review_count"));
            if (card!=null) listings.add(card);
        });
        return listings;
    }
}
