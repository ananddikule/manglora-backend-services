package com.janmeterai.service.mangalora_services.serviceimpl;

import com.janmeterai.service.mangalora_services.model.DessertProfile;
import com.janmeterai.service.mangalora_services.model.DessertDelta;
import com.janmeterai.service.mangalora_services.repository.DessertRepository;
import com.janmeterai.service.mangalora_services.service.DessertService;
import com.janmeterai.service.shared.DessertEntity;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;
import static org.springframework.http.HttpStatus.*;

@Service
@Transactional(readOnly = true)
public class DessertServiceImpl implements DessertService {
    private final DessertRepository profiles;
    private final ObjectMapper json;

    private final DessertOptions options;
    public DessertServiceImpl(DessertRepository profiles, ObjectMapper json, DessertOptions options) {
        this.options=options;
        this.profiles = profiles;
        this.json = json;
    }

    private DessertProfile view(DessertEntity row) {
        return new DessertProfile(row.getId(), row.getVersion(), row.isDemo(),
                json.readValue(row.getData(), DessertProfile.Data.class));
    }

    private static void require(boolean condition) {
        if (!condition) throw new ResponseStatusException(BAD_REQUEST);
    }

    private String encode(DessertProfile.Data data) {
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
        boolean offered=!data.services().isEmpty();
        for(String kind:List.of("Counters","Packages"))for(String id:a.getOrDefault(kind,List.of())){
            named(ids,f,id);
            if(kind.equals("Packages")&&!a.getOrDefault(id+"/Includes",List.of()).isEmpty())offered=true;
        }
        require(offered);
        for(String key:f.keySet()){
            if(key.endsWith("/Price")||key.endsWith("/Extra")||key.endsWith("/Duration"))price(f,key);
        }
        int min=guests(f.get("Minimum guests"));
        if(!f.getOrDefault("Maximum guests","").isBlank())require(guests(f.get("Maximum guests"))>=min);
        String encoded = json.writeValueAsString(data);
        if (encoded.length() > 500000) throw new ResponseStatusException(CONTENT_TOO_LARGE);
        return encoded;
    }

    private static int guests(String raw){
        if(raw==null||raw.isBlank())return 0;
        require(raw.matches("[0-9]{1,9}"));
        return Integer.parseInt(raw);
    }

    private static void named(Set<String> ids,Map<String,String> fields,String id){
        require(!id.isBlank()&&!id.contains("/")&&ids.add(id)&&!fields.getOrDefault(id+"/Name","").isBlank());
    }

    private static java.math.BigDecimal price(Map<String,String> fields,String key){
        String raw=fields.getOrDefault(key,"");
        if(raw.isEmpty())return null;
        require(raw.matches("[0-9]{1,9}([.][0-9]{1,2})?"));
        return new java.math.BigDecimal(raw);
    }

    private DessertEntity find(UUID id) {
        return profiles.findById(id).orElseThrow(() -> new ResponseStatusException(NOT_FOUND));
    }

    @Override public List<DessertProfile> list() {
        return profiles.findAll().stream().map(this::view)
                .sorted(Comparator.comparing(p -> p.data().fields().get("Business name"), String.CASE_INSENSITIVE_ORDER)).toList();
    }

    // Read only IDs and versions on a cache hit. Fetch the large JSON graphs in one bounded query.
    @Override public DessertDelta sync(Map<UUID,Long> known) {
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
        List<DessertProfile> rows = changes.isEmpty() ? List.of()
                : profiles.findAllById(changes).stream().map(this::view).toList();
        return new DessertDelta(rows,List.copyOf(removed),more);
    }

    @Override public DessertProfile get(UUID id) { return view(find(id)); }

    @Override @Transactional
    public DessertProfile create(DessertProfile profile) {
        require(profile.id() != null && profile.version() == null && !profile.demo());
        if (profiles.existsById(profile.id())) throw new ResponseStatusException(CONFLICT);
        return persist(profile,null);
    }

    @Override @Transactional
    public DessertProfile update(UUID id, DessertProfile profile) {
        require(id.equals(profile.id()));
        var row = find(id);
        if (!row.getVersion().equals(profile.version())) throw new ResponseStatusException(CONFLICT);
        return persist(profile,row);
    }

    private DessertProfile persist(DessertProfile profile, DessertEntity row) {
        encode(profile.data());
        var alignment=options.align(profile.data());
        String content=encode(alignment.apply(profile.data()));
        if(row==null)row=new DessertEntity(profile.id(),content);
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
