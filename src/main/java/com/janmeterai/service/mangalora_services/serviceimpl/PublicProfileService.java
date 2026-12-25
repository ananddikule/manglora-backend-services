package com.janmeterai.service.mangalora_services.serviceimpl;

import com.janmeterai.service.mangalora_services.model.HallProfile.Data;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;
import static org.springframework.http.HttpStatus.NOT_FOUND;

@Service
@Transactional(readOnly=true)
public class PublicProfileService {
    public record Profile(UUID id, String service, boolean demo, Data data, boolean contactVisible,
                          double rating, int reviewCount, boolean canReview, boolean reviewed) {}

    private static final Map<String,String> HALL_LINKS = Map.of(
            "Caterers","CATERERS", "Decorators","DECORATORS", "Photographers","PHOTOGRAPHER",
            "DJ & Sound","DJ", "Florists","FLORISTS", "Makeup artists","MAKEUP_ARTIST",
            "Accommodation","ACCOMMODATION", "Transportation","TRANSPORTATION",
            "Tent providers","TENT", "Furniture","FURNITURE");

    private final JdbcTemplate db;
    private final ObjectMapper json;
    private final ExploreService explore;
    private final ProviderReviews reviews;

    public PublicProfileService(JdbcTemplate db, ObjectMapper json, ExploreService explore, ProviderReviews reviews) {
        this.db=db;
        this.json=json;
        this.explore=explore;
        this.reviews=reviews;
    }

    public Profile profile(String service, UUID id) {
        return profile(service,id,null,"",null);
    }

    public Profile profile(String service, UUID id, String city, String state, UUID viewer) {
        String kind=ExploreService.serviceKey(service);
        Key key=new Key(kind,id);
        Profile profile=load(kind,id,city,state,false,approved(viewer,Set.of(key)).contains(key));
        var summary=reviews.summary(kind,id,viewer);
        return new Profile(id,kind,profile.demo(),profile.data(),profile.contactVisible(),summary.rating(),
                summary.count(),summary.canReview(),summary.reviewed());
    }

    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public ProviderReviews.Page reviews(String service,UUID id,UUID viewer,int offset){
        String kind=ExploreService.serviceKey(service);
        requirePublished(kind,id,false);
        return reviews.page(kind,id,viewer,offset);
    }

    @Transactional
    public ProviderReviews.Page addReview(String service,UUID id,UUID viewer,int rating,String comment){
        String kind=ExploreService.serviceKey(service);
        requirePublished(kind,id,true);
        return reviews.add(kind,id,viewer,rating,comment);
    }

    private void requirePublished(String kind,UUID id,boolean lock){
        // The PostgreSQL projection includes only active, published profiles. Check its
        // indexed key without rebuilding the whole gallery and vendor list on every page.
        if(explore.usesCompactListings()){
            String sql="SELECT 1 FROM explore_listings WHERE service=? AND id=?"+(lock?" FOR SHARE":"");
            if(db.queryForList(sql,Integer.class,kind,id).isEmpty())throw new ResponseStatusException(NOT_FOUND);
        }else{
            load(kind,id,null,"",lock,false);
        }
    }

    // Hold the profile stable until the new cart selection has been recorded.
    Profile forSelection(String service, UUID id) {
        return load(ExploreService.serviceKey(service),id,null,"",true,false);
    }

    private Profile load(String kind, UUID id, String city, String state, boolean lock,boolean contactVisible) {
        String table=DashboardService.TABLES.get(kind)+"_profiles";
        String suffix=lock ? (explore.usesCompactListings() ? " FOR SHARE" : " FOR UPDATE") : "";
        Profile result=db.query("SELECT demo,profile_data FROM "+table+" WHERE id=?"+suffix, row -> {
            if (!row.next()) return null;
            Data data=json.readValue(row.getString("profile_data"), Data.class);
            if (city!=null && !ExploreService.matchesCity(city,state,data.fields())) return null;
            return publish(kind,id,row.getBoolean("demo"),data,contactVisible);
        },id);
        if (result==null) throw new ResponseStatusException(NOT_FOUND);
        if ("HALL".equals(kind)) resolveVendorNames(List.of(result.data()));
        return result;
    }

    private static Profile publish(String kind, UUID id, boolean demo, Data data,boolean contactVisible) {
        if (ExploreService.listingName(kind,data.fields())==null) return null;
        Data published=PublicProfileData.publish(kind,data);
        return new Profile(id,kind,demo,contactVisible?published:ContactMask.mask(published),contactVisible,
                0,0,false,false);
    }

    record Key(String service, UUID id) {}

    // Query once for the entire cart. Never derive access from a display name, a phone number,
    // a cart selection or the provider account (one account may manage several businesses).
    private Set<Key> approved(UUID viewer,Set<Key> requested) {
        if (viewer==null || requested.isEmpty()) return Set.of();
        Set<Key> approved=new HashSet<>();
        new NamedParameterJdbcTemplate(db).query("""
                SELECT DISTINCT p.service,p.profile_id
                FROM dashboard_bookings b
                JOIN provider_links p ON p.id=b.link_id AND p.service=b.service
                JOIN app_users u ON u.id=b.client_id
                WHERE b.client_id=:viewer AND u.active AND u.role='APP_USER'
                  AND b.status IN ('CONFIRMED','COMPLETED') AND p.user_id IS NOT NULL AND p.profile_id IN (:ids)
                """,Map.of("viewer",viewer,"ids",requested.stream().map(Key::id).distinct().toList()),
                (RowCallbackHandler) row->approved.add(new Key(row.getString(1),row.getObject(2,UUID.class))));
        return approved;
    }

    // Fetch each selected provider once, regardless of how many packages it has in the cart.
    Map<Key,Profile> batch(Set<Key> keys,UUID viewer) {
        Map<Key,Profile> result=new HashMap<>();
        if (keys.isEmpty()) return result;
        Set<Key> approved=approved(viewer,keys);
        Map<String,List<UUID>> ids=new LinkedHashMap<>();
        for (Key key:keys)
            ids.computeIfAbsent(ExploreService.serviceKey(key.service()),k->new ArrayList<>()).add(key.id());
        StringJoiner sql=new StringJoiner(" UNION ALL ");
        ids.keySet().forEach(kind->sql.add("SELECT '"+kind+"' AS kind,id,demo,profile_data FROM "
                +DashboardService.TABLES.get(kind)+"_profiles WHERE id IN (:"+kind+")"));
        List<Data> halls=new ArrayList<>();
        new NamedParameterJdbcTemplate(db).query(sql.toString(),ids,(RowCallbackHandler) row->{
            String kind=row.getString("kind");
            UUID id=row.getObject("id",UUID.class);
            Key key=new Key(kind,id);
            Profile profile=publish(kind,id,row.getBoolean("demo"),
                    json.readValue(row.getString("profile_data"),Data.class),approved.contains(key));
            if (profile==null) return;
            result.put(key,profile);
            if ("HALL".equals(kind)) halls.add(profile.data());
        });
        resolveVendorNames(halls);
        return result;
    }

    private record Vendors(Data hall, Map<String,List<UUID>> byCategory) {}

    // Remove raw supplier UUIDs from every venue. Physical furniture has its own item details.
    private Vendors extractVendors(Data data) {
        Map<String,List<UUID>> refs=new LinkedHashMap<>();
        for (String key:HALL_LINKS.keySet()) {
            List<String> values=data.albums().remove(key);
            if (values==null) continue;
            List<String> furniture=new ArrayList<>();
            for (String value:values) {
                if ("Furniture".equals(key) && data.fields().containsKey(value+"/Name")) {
                    furniture.add(value);
                    continue;
                }
                try {
                    UUID id=UUID.fromString(value);
                    refs.computeIfAbsent(key,k->new ArrayList<>()).add(id);
                } catch (IllegalArgumentException ignored) { /* Discard stale links. */ }
            }
            if (!furniture.isEmpty()) data.albums().put("Furniture",furniture);
        }
        return new Vendors(data,refs);
    }

    // Resolve linked business names for every requested venue with one bound query.
    private void resolveVendorNames(List<Data> halls) {
        if (halls.isEmpty()) return;
        List<Vendors> venues=halls.stream().map(this::extractVendors).toList();
        Map<String,Set<UUID>> refs=new LinkedHashMap<>();
        for (Vendors venue:venues) venue.byCategory().forEach((key,ids)->
                refs.computeIfAbsent(key,k->new LinkedHashSet<>()).addAll(ids));
        if (refs.isEmpty()) return;

        StringJoiner sql=new StringJoiner(" UNION ALL ");
        Map<String,Object> parameters=new HashMap<>();
        refs.forEach((key,ids)->{
            String service=HALL_LINKS.get(key);
            String table=explore.usesCompactListings() ? "explore_listings"
                    : DashboardService.TABLES.get(service)+"_profiles";
            String clause=explore.usesCompactListings() ? " AND service='"+service+"'" : "";
            sql.add("SELECT '"+service+"' AS kind,id,demo,profile_data FROM "+table
                    +" WHERE id IN (:"+service+")"+clause);
            parameters.put(service,ids);
        });
        Map<String,String> names=new HashMap<>();
        new NamedParameterJdbcTemplate(db).query(sql.toString(),parameters,(RowCallbackHandler) row->{
            String service=row.getString("kind");
            UUID id=row.getObject("id",UUID.class);
            String name=ExploreService.listingName(service,json.readValue(row.getString("profile_data"),Data.class).fields());
            if (name!=null) names.put(service+id,ContactMask.text(name));
        });
        for (Vendors venue:venues) venue.byCategory().forEach((key,ids)->{
            List<String> labels=ids.stream().map(id->names.get(HALL_LINKS.get(key)+id))
                    .filter(Objects::nonNull).distinct().toList();
            if (!labels.isEmpty()) venue.hall().albums().put("Furniture".equals(key)?"Furniture/Linked providers":key,labels);
        });
    }
}
