package com.janmeterai.service.mangalora_services.serviceimpl;

import com.janmeterai.service.mangalora_services.model.MakeupProfile;
import com.janmeterai.service.mangalora_services.model.MakeupDelta;
import com.janmeterai.service.mangalora_services.repository.MakeupRepository;
import com.janmeterai.service.mangalora_services.service.MakeupService;
import com.janmeterai.service.shared.MakeupEntity;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;
import static org.springframework.http.HttpStatus.*;

@Service
@Transactional(readOnly = true)
public class MakeupServiceImpl implements MakeupService {
    private final MakeupRepository makeups;
    private final ObjectMapper json;

    private final MakeupOptions options;
    public MakeupServiceImpl(MakeupRepository makeups, ObjectMapper json, MakeupOptions options) {
        this.options=options;
        this.makeups = makeups;
        this.json = json;
    }

    private MakeupProfile view(MakeupEntity row) {
        return new MakeupProfile(row.getId(), row.getVersion(), row.isDemo(),
                json.readValue(row.getData(), MakeupProfile.Data.class));
    }

    private static void require(boolean condition) {
        if (!condition) throw new ResponseStatusException(BAD_REQUEST);
    }

    private String encode(MakeupProfile.Data data) {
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
        require(a.getOrDefault("For",List.of()).stream().anyMatch(v->!v.isBlank()));
        require(number(f.get("Advance (%)"))<=100);
        Set<String> ids=new HashSet<>(),offerings=new HashSet<>();
        for(String kind:List.of("Services","Makeup looks","Artists","Packages")){
            for(String id:a.getOrDefault(kind,List.of())){
                String k=id+"/";
                require(!id.isBlank()&&ids.add(id)&&!f.getOrDefault(k+"Name","").isBlank());
                if(!kind.equals("Artists")||!f.getOrDefault(k+"Price","").isBlank())
                    require(amount(f.get(k+"Price")).signum()>0);
                for(String fee:List.of("Trial fee","Additional person"))
                    if(!f.getOrDefault(k+fee,"").isBlank())amount(f.get(k+fee));
                if(kind.equals("Makeup looks"))
                    require(a.getOrDefault(k+"For",List.of()).stream().anyMatch(v->!v.isBlank()));
                if(kind.equals("Services")||kind.equals("Makeup looks"))offerings.add(id);
                if(kind.equals("Packages")){
                    require(number(f.get(k+"Days"))>0&&number(f.get(k+"Artists"))>0);
                    var items=a.getOrDefault(k+"Items",List.of());
                    require(!items.isEmpty()&&offerings.containsAll(items)&&new HashSet<>(items).size()==items.size());
                    for(String item:items)require(number(f.get(k+item+"/Qty"))>0);
                }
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

    private MakeupEntity find(UUID id) {
        return makeups.findById(id).orElseThrow(() -> new ResponseStatusException(NOT_FOUND));
    }

    @Override public List<MakeupProfile> list() {
        return makeups.findAll().stream().map(this::view)
                .sorted(Comparator.comparing(p -> p.data().fields().get("Business name"), String.CASE_INSENSITIVE_ORDER)).toList();
    }

    // Read only IDs and versions on a cache hit. Fetch the large JSON graphs in one bounded query.
    @Override public MakeupDelta sync(Map<UUID,Long> known) {
        int batchSize = 6;
        List<UUID> changes = new ArrayList<>(batchSize);
        Set<UUID> removed = new LinkedHashSet<>(known.keySet());
        boolean more = false;
        for (var row : makeups.revisions()) {
            UUID id = row.getId();
            removed.remove(id);
            if (row.getVersion().equals(known.get(id))) continue;
            if (changes.size() < batchSize) changes.add(id);
            else more = true;
        }
        List<MakeupProfile> rows = changes.isEmpty() ? List.of()
                : makeups.findAllById(changes).stream().map(this::view).toList();
        return new MakeupDelta(rows,List.copyOf(removed),more);
    }

    @Override public MakeupProfile get(UUID id) { return view(find(id)); }

    @Override @Transactional
    public MakeupProfile create(MakeupProfile profile) {
        require(profile.id() != null && profile.version() == null && !profile.demo());
        if (makeups.existsById(profile.id())) throw new ResponseStatusException(CONFLICT);
        return persist(profile,null);
    }

    @Override @Transactional
    public MakeupProfile update(UUID id, MakeupProfile profile) {
        require(id.equals(profile.id()));
        var row = find(id);
        if (!row.getVersion().equals(profile.version())) throw new ResponseStatusException(CONFLICT);
        return persist(profile,row);
    }

    private MakeupProfile persist(MakeupProfile profile, MakeupEntity row) {
        encode(profile.data());
        var alignment=options.align(profile.data());
        String content=encode(alignment.apply(profile.data()));
        if(row==null)row=new MakeupEntity(profile.id(),content);
        else row.update(content);
        var saved=makeups.saveAndFlush(row);
        alignment.link(saved.getId());
        return view(saved);
    }

    @Override @Transactional
    public void delete(UUID id, long version) {
        var row = find(id);
        if (row.getVersion() != version) throw new ResponseStatusException(CONFLICT);
        makeups.delete(row);
        makeups.flush();
    }
}
