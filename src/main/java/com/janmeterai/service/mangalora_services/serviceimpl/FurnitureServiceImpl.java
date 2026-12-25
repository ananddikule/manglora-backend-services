package com.janmeterai.service.mangalora_services.serviceimpl;

import com.janmeterai.service.mangalora_services.model.FurnitureProfile;
import com.janmeterai.service.mangalora_services.model.FurnitureDelta;
import com.janmeterai.service.mangalora_services.repository.FurnitureRepository;
import com.janmeterai.service.mangalora_services.service.FurnitureService;
import com.janmeterai.service.shared.FurnitureEntity;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;
import static org.springframework.http.HttpStatus.*;

@Service
@Transactional(readOnly = true)
public class FurnitureServiceImpl implements FurnitureService {
    private final FurnitureRepository profiles;
    private final ObjectMapper json;

    private final FurnitureOptions options;
    public FurnitureServiceImpl(FurnitureRepository profiles, ObjectMapper json, FurnitureOptions options) {
        this.options=options;
        this.profiles = profiles;
        this.json = json;
    }

    private FurnitureProfile view(FurnitureEntity row) {
        return new FurnitureProfile(row.getId(), row.getVersion(), row.isDemo(),
                json.readValue(row.getData(), FurnitureProfile.Data.class));
    }

    private static void require(boolean condition) {
        if (!condition) throw new ResponseStatusException(BAD_REQUEST);
    }

    private String encode(FurnitureProfile.Data data) {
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
        Set<String> ids=new HashSet<>(),offerings=new HashSet<>();
        for(String product:a.getOrDefault("Catalogue",List.of())){
            require(!f.getOrDefault(product+"/Furniture type","").isBlank());
            List<String> choices=new ArrayList<>(a.getOrDefault(product+"/Variants",List.of()));
            choices.add(product);
            for(String id:choices){
                String k=id+"/";
                require(!id.isBlank()&&!id.contains("/")&&ids.add(id)&&!f.getOrDefault(k+"Name","").isBlank());
                int price=Boolean.parseBoolean(f.get(k+"Request"))?0:number(f.get(k+"Price"));
                require(price>0||Boolean.parseBoolean(f.get(k+"Request")));
                if(!f.getOrDefault(k+"MRP","").isBlank())require(number(f.get(k+"MRP"))>=price);
                number(f.get(k+"Stock"));
                offerings.add(id);
            }
        }
        for(String id:a.getOrDefault("Wedding packages",List.of())){
            String k=id+"/";
            require(!id.isBlank()&&!id.contains("/")&&ids.add(id)&&!f.getOrDefault(k+"Name","").isBlank());
            require(number(f.get(k+"Price"))>0&&!Boolean.parseBoolean(f.get(k+"Request")));
            var items=a.getOrDefault(k+"Items",List.of());
            require(!items.isEmpty()&&offerings.containsAll(items)&&new HashSet<>(items).size()==items.size());
            for(String item:items){
                int qty=number(f.get(k+item+"/Qty"));
                require(qty>0&&qty<=9999);
            }
        }
        require(!offerings.isEmpty());
        String encoded = json.writeValueAsString(data);
        if (encoded.length() > 500000) throw new ResponseStatusException(CONTENT_TOO_LARGE);
        return encoded;
    }

    private static int number(String value){
        if(value==null||value.isBlank())return 0;
        require(value.matches("[0-9]{1,10}")&&Long.parseLong(value)<=Integer.MAX_VALUE);
        return Integer.parseInt(value);
    }

    private FurnitureEntity find(UUID id) {
        return profiles.findById(id).orElseThrow(() -> new ResponseStatusException(NOT_FOUND));
    }

    @Override public List<FurnitureProfile> list() {
        return profiles.findAll().stream().map(this::view)
                .sorted(Comparator.comparing(p -> p.data().fields().get("Business name"), String.CASE_INSENSITIVE_ORDER)).toList();
    }

    // Read only IDs and versions on a cache hit. Fetch the large JSON graphs in one bounded query.
    @Override public FurnitureDelta sync(Map<UUID,Long> known) {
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
        List<FurnitureProfile> rows = changes.isEmpty() ? List.of()
                : profiles.findAllById(changes).stream().map(this::view).toList();
        return new FurnitureDelta(rows,List.copyOf(removed),more);
    }

    @Override public FurnitureProfile get(UUID id) { return view(find(id)); }

    @Override @Transactional
    public FurnitureProfile create(FurnitureProfile profile) {
        require(profile.id() != null && profile.version() == null && !profile.demo());
        if (profiles.existsById(profile.id())) throw new ResponseStatusException(CONFLICT);
        return persist(profile,null);
    }

    @Override @Transactional
    public FurnitureProfile update(UUID id, FurnitureProfile profile) {
        require(id.equals(profile.id()));
        var row = find(id);
        if (!row.getVersion().equals(profile.version())) throw new ResponseStatusException(CONFLICT);
        return persist(profile,row);
    }

    private FurnitureProfile persist(FurnitureProfile profile, FurnitureEntity row) {
        encode(profile.data());
        var alignment=options.align(profile.data());
        String content=encode(alignment.apply(profile.data()));
        if(row==null)row=new FurnitureEntity(profile.id(),content);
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
