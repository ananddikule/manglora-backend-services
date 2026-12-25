package com.janmeterai.service.mangalora_services.serviceimpl;

import com.janmeterai.service.mangalora_services.model.BrideGroomProfile;
import com.janmeterai.service.mangalora_services.model.BrideGroomDelta;
import com.janmeterai.service.mangalora_services.repository.BrideGroomRepository;
import com.janmeterai.service.mangalora_services.service.BrideGroomService;
import com.janmeterai.service.shared.BrideGroomEntity;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;
import static org.springframework.http.HttpStatus.*;

@Service
@Transactional(readOnly = true)
public class BrideGroomServiceImpl implements BrideGroomService {
    private final BrideGroomRepository profiles;
    private final ObjectMapper json;

    private final BrideGroomOptions options;
    public BrideGroomServiceImpl(BrideGroomRepository profiles, ObjectMapper json, BrideGroomOptions options) {
        this.options=options;
        this.profiles = profiles;
        this.json = json;
    }

    private BrideGroomProfile view(BrideGroomEntity row) {
        return new BrideGroomProfile(row.getId(), row.getVersion(), row.isDemo(),
                json.readValue(row.getData(), BrideGroomProfile.Data.class));
    }

    private static void require(boolean condition) {
        if (!condition) throw new ResponseStatusException(BAD_REQUEST);
    }

    private String encode(BrideGroomProfile.Data data) {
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
        for(String kind:List.of("Styling services","Products","Packages")){
            for(String id:a.getOrDefault(kind,List.of())){
                String k=id+"/";
                require(!id.isBlank()&&!id.contains("/")&&ids.add(id)&&!f.getOrDefault(k+"Name","").isBlank());
                if(kind.equals("Products")){
                    String mode=f.getOrDefault(k+"Mode","");
                    require(List.of("Sale","Rental","Both").contains(mode));
                    require(!f.getOrDefault(k+"Type","").isBlank()&&!f.getOrDefault(k+"Stock","").isBlank());
                    number(f.get(k+"Stock"));
                    if(!mode.equals("Sale")){
                        require(amount(f.get(k+"Rent")).signum()>0&&number(f.get(k+"Days"))>0);
                        if(!f.getOrDefault(k+"Deposit","").isBlank())amount(f.get(k+"Deposit"));
                    }
                    if(!mode.equals("Rental"))require(amount(f.get(k+"Price")).signum()>0);
                }else require(amount(f.get(k+"Price")).signum()>0);
                if(!kind.equals("Packages"))offerings.add(id);
                else {
                    var items=a.getOrDefault(k+"Items",List.of());
                    require(!items.isEmpty()&&offerings.containsAll(items)&&new HashSet<>(items).size()==items.size());
                    for(String item:items){
                        require(number(f.get(k+item+"/Qty"))>0);
                        if("Both".equals(f.get(item+"/Mode")))
                            require(List.of("Sale","Rental").contains(f.getOrDefault(k+item+"/Mode","Sale")));
                    }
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

    private BrideGroomEntity find(UUID id) {
        return profiles.findById(id).orElseThrow(() -> new ResponseStatusException(NOT_FOUND));
    }

    @Override public List<BrideGroomProfile> list() {
        return profiles.findAll().stream().map(this::view)
                .sorted(Comparator.comparing(p -> p.data().fields().get("Business name"), String.CASE_INSENSITIVE_ORDER)).toList();
    }

    // Read only IDs and versions on a cache hit. Fetch the large JSON graphs in one bounded query.
    @Override public BrideGroomDelta sync(Map<UUID,Long> known) {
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
        List<BrideGroomProfile> rows = changes.isEmpty() ? List.of()
                : profiles.findAllById(changes).stream().map(this::view).toList();
        return new BrideGroomDelta(rows,List.copyOf(removed),more);
    }

    @Override public BrideGroomProfile get(UUID id) { return view(find(id)); }

    @Override @Transactional
    public BrideGroomProfile create(BrideGroomProfile profile) {
        require(profile.id() != null && profile.version() == null && !profile.demo());
        if (profiles.existsById(profile.id())) throw new ResponseStatusException(CONFLICT);
        return persist(profile,null);
    }

    @Override @Transactional
    public BrideGroomProfile update(UUID id, BrideGroomProfile profile) {
        require(id.equals(profile.id()));
        var row = find(id);
        if (!row.getVersion().equals(profile.version())) throw new ResponseStatusException(CONFLICT);
        return persist(profile,row);
    }

    private BrideGroomProfile persist(BrideGroomProfile profile, BrideGroomEntity row) {
        encode(profile.data());
        var alignment=options.align(profile.data());
        String content=encode(alignment.apply(profile.data()));
        if(row==null)row=new BrideGroomEntity(profile.id(),content);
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
