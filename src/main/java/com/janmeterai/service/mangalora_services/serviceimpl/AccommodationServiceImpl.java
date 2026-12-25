package com.janmeterai.service.mangalora_services.serviceimpl;

import com.janmeterai.service.mangalora_services.model.AccommodationProfile;
import com.janmeterai.service.mangalora_services.model.AccommodationDelta;
import com.janmeterai.service.mangalora_services.repository.AccommodationRepository;
import com.janmeterai.service.mangalora_services.service.AccommodationService;
import com.janmeterai.service.shared.AccommodationEntity;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;
import static org.springframework.http.HttpStatus.*;

@Service
@Transactional(readOnly = true)
public class AccommodationServiceImpl implements AccommodationService {
    private final AccommodationRepository profiles;
    private final ObjectMapper json;

    private final AccommodationOptions options;
    public AccommodationServiceImpl(AccommodationRepository profiles, ObjectMapper json, AccommodationOptions options) {
        this.options=options;
        this.profiles = profiles;
        this.json = json;
    }

    private AccommodationProfile view(AccommodationEntity row) {
        return new AccommodationProfile(row.getId(), row.getVersion(), row.isDemo(),
                json.readValue(row.getData(), AccommodationProfile.Data.class));
    }

    private static void require(boolean condition) {
        if (!condition) throw new ResponseStatusException(BAD_REQUEST);
    }

    private String encode(AccommodationProfile.Data data) {
        require(data != null && data.fields() != null && data.albums() != null
                && data.services() != null && data.images() != null);
        var f = data.fields();
        var a = data.albums();
        require(f.values().stream().noneMatch(Objects::isNull));
        require(a.values().stream().allMatch(list -> list != null && list.stream().noneMatch(Objects::isNull)));
        require(data.images().stream().noneMatch(Objects::isNull) && data.services().stream().noneMatch(Objects::isNull));
        for (String key : List.of("Business name","Contact person","Mobile number","WhatsApp number"))
            require(!f.getOrDefault(key, "").isBlank());
        for (String key : List.of("Mobile number","WhatsApp number")) {
            String phone = f.get(key).replaceAll("[ ()-]","");
            require(phone.matches("[+]?[0-9]{7,15}"));
        }
        Set<String> ids=new HashSet<>();
        require(!f.getOrDefault("Property type","").isBlank());
        String stars=f.getOrDefault("Star rating","");
        require(stars.isBlank()||stars.matches("[1-5]"));
        for(String key:List.of("Check-in","Checkout")){
            String time=f.getOrDefault(key,"");
            require(time.isEmpty()||(time.matches("[0-9]{1,4}")&&Integer.parseInt(time)<1440));
        }
        if(!f.getOrDefault("Whole price","").isBlank())positive(f.get("Whole price"));
        var rooms=a.getOrDefault("Rooms",List.of());
        require(!rooms.isEmpty());
        for(String room:rooms){
            named(ids,f,room);
            count(f.get(room+"/Count"));
            count(f.get(room+"/Guests"));
            if(!f.getOrDefault(room+"/Price","").isBlank())positive(f.get(room+"/Price"));
        }
        for(String pack:a.getOrDefault("Packages",List.of())){
            named(ids,f,pack);
            String k=pack+"/";
            if(!f.getOrDefault(k+"Price","").isBlank())positive(f.get(k+"Price"));
            var selected=a.getOrDefault(k+"Rooms",List.of());
            require(rooms.containsAll(selected)&&new HashSet<>(selected).size()==selected.size());
            var pool=new ArrayList<>(selected.isEmpty()?rooms:selected);
            pool.sort(Comparator.comparingInt((String r)->count(f.get(r+"/Guests"))).reversed());
            long available=pool.stream().mapToLong(r->count(f.get(r+"/Count"))).sum();
            long remaining=f.getOrDefault(k+"Count","").isBlank()?available:count(f.get(k+"Count"));
            require(remaining<=available);
            long capacity=0;
            for(String room:pool){
                long used=Math.min(remaining,count(f.get(room+"/Count")));
                capacity+=used*count(f.get(room+"/Guests"));
                remaining-=used;
            }
            if(!f.getOrDefault(k+"Guests","").isBlank())require(count(f.get(k+"Guests"))<=capacity);
        }
        String advance=f.getOrDefault("Advance (%)","");
        if(!advance.isBlank())require(advance.matches("[0-9]{1,3}([.][0-9]{1,2})?")&&Double.parseDouble(advance)<=100);
        String encoded = json.writeValueAsString(data);
        if (encoded.length() > 500000) throw new ResponseStatusException(CONTENT_TOO_LARGE);
        return encoded;
    }

    private static void named(Set<String> ids,Map<String,String> fields,String id){
        require(!id.isBlank()&&!id.contains("/")&&ids.add(id)&&!fields.getOrDefault(id+"/Name","").isBlank());
    }

    private static java.math.BigDecimal positive(String raw){
        require(raw!=null&&raw.matches("[0-9]{1,9}([.][0-9]{1,2})?"));
        var value=new java.math.BigDecimal(raw);
        require(value.signum()>0);
        return value;
    }

    private static int count(String raw){
        require(raw!=null&&raw.matches("[0-9]{1,5}")&&Integer.parseInt(raw)>0);
        return Integer.parseInt(raw);
    }

    private AccommodationEntity find(UUID id) {
        return profiles.findById(id).orElseThrow(() -> new ResponseStatusException(NOT_FOUND));
    }

    @Override public List<AccommodationProfile> list() {
        return profiles.findAll().stream().map(this::view)
                .sorted(Comparator.comparing(p -> p.data().fields().get("Business name"), String.CASE_INSENSITIVE_ORDER)).toList();
    }

    // Read only IDs and versions on a cache hit. Fetch the large JSON graphs in one bounded query.
    @Override public AccommodationDelta sync(Map<UUID,Long> known) {
        int batchSize = 6;
        List<UUID> changes = new ArrayList<>(batchSize);
        Set<UUID> removed = new LinkedHashSet<>(known.keySet());
        boolean more = false;
        for (var row : profiles.revisions()) {
            UUID id = row.getId();
            removed.remove(id);
            if (row.getVersion().equals(known.get(id))) continue;
            if (changes.size() < batchSize) changes.add(id);
            else more = true;
        }
        List<AccommodationProfile> rows = changes.isEmpty() ? List.of()
                : profiles.findAllById(changes).stream().map(this::view).toList();
        return new AccommodationDelta(rows,List.copyOf(removed),more);
    }

    @Override public AccommodationProfile get(UUID id) { return view(find(id)); }

    @Override @Transactional
    public AccommodationProfile create(AccommodationProfile profile) {
        require(profile.id() != null && profile.version() == null && !profile.demo());
        if (profiles.existsById(profile.id())) throw new ResponseStatusException(CONFLICT);
        return persist(profile,null);
    }

    @Override @Transactional
    public AccommodationProfile update(UUID id, AccommodationProfile profile) {
        require(id.equals(profile.id()));
        var row = find(id);
        if (!row.getVersion().equals(profile.version())) throw new ResponseStatusException(CONFLICT);
        return persist(profile,row);
    }

    private AccommodationProfile persist(AccommodationProfile profile, AccommodationEntity row) {
        encode(profile.data());
        var alignment=options.align(profile.data());
        String content=encode(alignment.apply(profile.data()));
        if(row==null)row=new AccommodationEntity(profile.id(),content);
        else row.update(content);
        var saved=profiles.saveAndFlush(row);
        alignment.link(saved.getId());
        return view(saved);
    }

    @Override @Transactional
    public void delete(UUID id, long version) {
        var row = find(id);
        if (row.getVersion() != version) throw new ResponseStatusException(CONFLICT);
        profiles.delete(row);
        profiles.flush();
    }
}
