package com.janmeterai.service.mangalora_services.serviceimpl;

import com.janmeterai.service.mangalora_services.model.TentProfile;
import com.janmeterai.service.mangalora_services.model.TentDelta;
import com.janmeterai.service.mangalora_services.repository.TentRepository;
import com.janmeterai.service.mangalora_services.service.TentService;
import com.janmeterai.service.shared.TentEntity;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;
import static org.springframework.http.HttpStatus.*;

@Service
@Transactional(readOnly = true)
public class TentServiceImpl implements TentService {
    private static final List<String> KINDS=List.of("Tents & mandaps","Rental items");
    private final TentRepository profiles;
    private final ObjectMapper json;

    private final TentOptions options;
    public TentServiceImpl(TentRepository profiles, ObjectMapper json, TentOptions options) {
        this.options=options;
        this.profiles = profiles;
        this.json = json;
    }

    private TentProfile view(TentEntity row) {
        return new TentProfile(row.getId(), row.getVersion(), row.isDemo(),
                json.readValue(row.getData(), TentProfile.Data.class));
    }

    private static void require(boolean condition) {
        if (!condition) throw new ResponseStatusException(BAD_REQUEST);
    }

    private String encode(TentProfile.Data data) {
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
        require(a.getOrDefault("Types",List.of()).stream().anyMatch(v->!v.isBlank()));
        require(number(f.get("Advance (%)"))<=100);
        Set<String> ids=new HashSet<>(),offerings=new HashSet<>();
        for(String kind:KINDS){
            for(String id:a.getOrDefault(kind,List.of())){
                String k=id+"/";
                require(!id.isBlank()&&!id.contains("/")&&ids.add(id)&&!f.getOrDefault(k+"Name","").isBlank());
                require(amount(f.get(k+"Price")).signum()>0&&!f.getOrDefault(k+"Stock","").isBlank());
                number(f.get(k+"Stock"));
                require(!f.getOrDefault(k+"Type","").isBlank());
                require(List.of("Per sq. ft.","Per day","Per piece","Per hour","Per event","Fixed price").contains(f.getOrDefault(k+"Unit","")));
                if(kind.equals("Tents & mandaps"))
                    require(amount(f.get(k+"Length")).signum()>0&&amount(f.get(k+"Width")).signum()>0);
                for(String fee:List.of("Override","Minimum area","Extra","Installation","Transportation","Deposit"))
                    if(!f.getOrDefault(k+fee,"").isBlank())amount(f.get(k+fee));
                offerings.add(id);
            }
        }
        for(String id:a.getOrDefault("Packages",List.of())){
            String k=id+"/";
            require(!id.isBlank()&&!id.contains("/")&&ids.add(id)&&!f.getOrDefault(k+"Name","").isBlank());
            require(amount(f.get(k+"Price")).signum()>0&&number(f.get(k+"Days"))>0);
            int min=number(f.get(k+"Min guests"));
            if(!f.getOrDefault(k+"Max guests","").isBlank())require(number(f.get(k+"Max guests"))>=min);
            var items=a.getOrDefault(k+"Items",List.of());
            require(!items.isEmpty()&&offerings.containsAll(items)&&new HashSet<>(items).size()==items.size());
            for(String item:items){
                int qty=number(f.get(k+item+"/Qty"));
                require(qty>0);
                String override=f.getOrDefault(item+"/Override","");
                if("Per hour".equals(f.get(item+"/Unit"))&&(override.isBlank()||amount(override).signum()==0))
                    require(number(f.get(k+item+"/Hours"))>0);
            }
        }
        require(!offerings.isEmpty());
        String encoded = json.writeValueAsString(data);
        if (encoded.length() > 500000) throw new ResponseStatusException(CONTENT_TOO_LARGE);
        return encoded;
    }

    private static java.math.BigDecimal amount(String value) {
        require(value != null && value.matches("[0-9]{1,9}([.][0-9]{1,2})?"));
        return new java.math.BigDecimal(value);
    }

    private static int number(String value){
        if(value==null||value.isBlank())return 0;
        require(value.matches("[0-9]{1,9}"));
        return Integer.parseInt(value);
    }

    private TentEntity find(UUID id) {
        return profiles.findById(id).orElseThrow(() -> new ResponseStatusException(NOT_FOUND));
    }

    @Override public List<TentProfile> list() {
        return profiles.findAll().stream().map(this::view)
                .sorted(Comparator.comparing(p -> p.data().fields().get("Business name"), String.CASE_INSENSITIVE_ORDER)).toList();
    }

    // Read only IDs and versions on a cache hit. Fetch the large JSON graphs in one bounded query.
    @Override public TentDelta sync(Map<UUID,Long> known) {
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
        List<TentProfile> rows = changes.isEmpty() ? List.of()
                : profiles.findAllById(changes).stream().map(this::view).toList();
        return new TentDelta(rows,List.copyOf(removed),more);
    }

    @Override public TentProfile get(UUID id) { return view(find(id)); }

    @Override @Transactional
    public TentProfile create(TentProfile profile) {
        require(profile.id() != null && profile.version() == null && !profile.demo());
        if (profiles.existsById(profile.id())) throw new ResponseStatusException(CONFLICT);
        return persist(profile,null);
    }

    @Override @Transactional
    public TentProfile update(UUID id, TentProfile profile) {
        require(id.equals(profile.id()));
        var row = find(id);
        if (!row.getVersion().equals(profile.version())) throw new ResponseStatusException(CONFLICT);
        return persist(profile,row);
    }

    private TentProfile persist(TentProfile profile, TentEntity row) {
        encode(profile.data());
        var alignment=options.align(profile.data());
        String content=encode(alignment.apply(profile.data()));
        if(row==null)row=new TentEntity(profile.id(),content);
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
