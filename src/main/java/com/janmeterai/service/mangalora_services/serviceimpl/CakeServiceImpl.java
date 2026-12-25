package com.janmeterai.service.mangalora_services.serviceimpl;

import com.janmeterai.service.mangalora_services.model.CakeProfile;
import com.janmeterai.service.mangalora_services.model.CakeDelta;
import com.janmeterai.service.mangalora_services.repository.CakeRepository;
import com.janmeterai.service.mangalora_services.service.CakeService;
import com.janmeterai.service.shared.CakeEntity;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;
import static org.springframework.http.HttpStatus.*;

@Service
@Transactional(readOnly = true)
public class CakeServiceImpl implements CakeService {
    private final CakeRepository profiles;
    private final ObjectMapper json;

    private final CakeOptions options;
    public CakeServiceImpl(CakeRepository profiles, ObjectMapper json, CakeOptions options) {
        this.options=options;
        this.profiles = profiles;
        this.json = json;
    }

    private CakeProfile view(CakeEntity row) {
        return new CakeProfile(row.getId(), row.getVersion(), row.isDemo(),
                json.readValue(row.getData(), CakeProfile.Data.class));
    }

    private static void require(boolean condition) {
        if (!condition) throw new ResponseStatusException(BAD_REQUEST);
    }

    private String encode(CakeProfile.Data data) {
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
        var designs=a.getOrDefault("Cake designs",List.of());
        require(!designs.isEmpty());
        for(String design:designs){
            named(ids,f,design);
            Set<String> sizes=new HashSet<>();
            for(String weight:a.getOrDefault(design+"/Weights",List.of())){
                named(ids,f,weight);
                require(sizes.add(f.get(weight+"/Name").strip().replaceAll("\\s+"," ").toLowerCase(Locale.ROOT)));
                price(f,weight+"/Price");
            }
            for(String flavour:a.getOrDefault(design+"/Flavours",List.of()))price(f,design+"/fee/"+flavour);
        }
        for(String addon:a.getOrDefault("Add-ons",List.of())){
            named(ids,f,addon);
            price(f,addon+"/Price");
        }
        for(String pack:a.getOrDefault("Packages",List.of())){
            named(ids,f,pack);
            var regular=price(f,pack+"/Price");
            var discount=price(f,pack+"/Discount");
            if(discount!=null)require(regular!=null&&discount.compareTo(regular)<=0);
            for(String group:List.of("Cake designs","Add-ons")){
                var selected=a.getOrDefault(pack+"/"+group,List.of());
                require(a.getOrDefault(group,List.of()).containsAll(selected)&&new HashSet<>(selected).size()==selected.size());
            }
        }
        String encoded = json.writeValueAsString(data);
        if (encoded.length() > 500000) throw new ResponseStatusException(CONTENT_TOO_LARGE);
        return encoded;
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

    private CakeEntity find(UUID id) {
        return profiles.findById(id).orElseThrow(() -> new ResponseStatusException(NOT_FOUND));
    }

    @Override public List<CakeProfile> list() {
        return profiles.findAll().stream().map(this::view)
                .sorted(Comparator.comparing(p -> p.data().fields().get("Business name"), String.CASE_INSENSITIVE_ORDER)).toList();
    }

    // Read only IDs and versions on a cache hit. Fetch the large JSON graphs in one bounded query.
    @Override public CakeDelta sync(Map<UUID,Long> known) {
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
        List<CakeProfile> rows = changes.isEmpty() ? List.of()
                : profiles.findAllById(changes).stream().map(this::view).toList();
        return new CakeDelta(rows,List.copyOf(removed),more);
    }

    @Override public CakeProfile get(UUID id) { return view(find(id)); }

    @Override @Transactional
    public CakeProfile create(CakeProfile profile) {
        require(profile.id() != null && profile.version() == null && !profile.demo());
        if (profiles.existsById(profile.id())) throw new ResponseStatusException(CONFLICT);
        return persist(profile,null);
    }

    @Override @Transactional
    public CakeProfile update(UUID id, CakeProfile profile) {
        require(id.equals(profile.id()));
        var row = find(id);
        if (!row.getVersion().equals(profile.version())) throw new ResponseStatusException(CONFLICT);
        return persist(profile,row);
    }

    private CakeProfile persist(CakeProfile profile, CakeEntity row) {
        encode(profile.data());
        var alignment=options.align(profile.data());
        String content=encode(alignment.apply(profile.data()));
        if(row==null)row=new CakeEntity(profile.id(),content);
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
