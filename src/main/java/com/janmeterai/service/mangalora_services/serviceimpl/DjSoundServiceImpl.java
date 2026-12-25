package com.janmeterai.service.mangalora_services.serviceimpl;

import com.janmeterai.service.mangalora_services.model.DjSoundProfile;
import com.janmeterai.service.mangalora_services.model.DjSoundDelta;
import com.janmeterai.service.mangalora_services.repository.DjSoundRepository;
import com.janmeterai.service.mangalora_services.service.DjSoundService;
import com.janmeterai.service.shared.DjSoundEntity;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;
import static org.springframework.http.HttpStatus.*;

@Service
@Transactional(readOnly = true)
public class DjSoundServiceImpl implements DjSoundService {
    static final List<String> KINDS=List.of("DJ artists", "Sound equipment", "Lighting", "DJ vehicles", "Dance floors", "Special effects");
    private final DjSoundRepository profiles;
    private final ObjectMapper json;

    private final DjSoundOptions options;
    public DjSoundServiceImpl(DjSoundRepository profiles, ObjectMapper json, DjSoundOptions options) {
        this.options=options;
        this.profiles = profiles;
        this.json = json;
    }

    private DjSoundProfile view(DjSoundEntity row) {
        return new DjSoundProfile(row.getId(), row.getVersion(), row.isDemo(),
                json.readValue(row.getData(), DjSoundProfile.Data.class));
    }

    private static void require(boolean condition) {
        if (!condition) throw new ResponseStatusException(BAD_REQUEST);
    }

    private String encode(DjSoundProfile.Data data) {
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
        require(a.getOrDefault("Services",List.of()).stream().anyMatch(v->!v.isBlank()));
        require(number(f.get("Advance (%)"))<=100);
        Set<String> ids=new HashSet<>(),offerings=new HashSet<>();
        for(String kind:KINDS){
            for(String id:a.getOrDefault(kind,List.of())){
                String k=id+"/";
                require(!id.isBlank()&&!id.contains("/")&&ids.add(id)&&!f.getOrDefault(k+"Name","").isBlank());
                require(amount(f.get(k+"Price")).signum()>0&&!f.getOrDefault(k+"Stock","").isBlank());
                int stock=number(f.get(k+"Stock"));
                String unit=f.getOrDefault(k+"Unit","");
                require(List.of("Per event","Per hour","Per day","Per piece").contains(unit));
                if(kind.equals("DJ artists"))require(stock==1&&!unit.equals("Per piece"));
                offerings.add(id);
            }
        }
        for(String id:a.getOrDefault("Packages",List.of())){
            String k=id+"/";
            require(!id.isBlank()&&!id.contains("/")&&ids.add(id)&&!f.getOrDefault(k+"Name","").isBlank());
            require(amount(f.get(k+"Price")).signum()>0&&number(f.get(k+"Days"))>0&&amount(f.get(k+"Hours")).signum()>0);
            var items=a.getOrDefault(k+"Items",List.of());
            require(!items.isEmpty()&&offerings.containsAll(items)&&new HashSet<>(items).size()==items.size());
            for(String item:items){
                int qty=number(f.get(k+item+"/Qty"));
                require(qty>0);
                if(a.getOrDefault("DJ artists",List.of()).contains(item))require(qty==1);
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

    private DjSoundEntity find(UUID id) {
        return profiles.findById(id).orElseThrow(() -> new ResponseStatusException(NOT_FOUND));
    }

    @Override public List<DjSoundProfile> list() {
        return profiles.findAll().stream().map(this::view)
                .sorted(Comparator.comparing(p -> p.data().fields().get("Business name"), String.CASE_INSENSITIVE_ORDER)).toList();
    }

    // Read only IDs and versions on a cache hit. Fetch the large JSON graphs in one bounded query.
    @Override public DjSoundDelta sync(Map<UUID,Long> known) {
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
        List<DjSoundProfile> rows = changes.isEmpty() ? List.of()
                : profiles.findAllById(changes).stream().map(this::view).toList();
        return new DjSoundDelta(rows,List.copyOf(removed),more);
    }

    @Override public DjSoundProfile get(UUID id) { return view(find(id)); }

    @Override @Transactional
    public DjSoundProfile create(DjSoundProfile profile) {
        require(profile.id() != null && profile.version() == null && !profile.demo());
        if (profiles.existsById(profile.id())) throw new ResponseStatusException(CONFLICT);
        return persist(profile,null);
    }

    @Override @Transactional
    public DjSoundProfile update(UUID id, DjSoundProfile profile) {
        require(id.equals(profile.id()));
        var row = find(id);
        if (!row.getVersion().equals(profile.version())) throw new ResponseStatusException(CONFLICT);
        return persist(profile,row);
    }

    private DjSoundProfile persist(DjSoundProfile profile, DjSoundEntity row) {
        encode(profile.data());
        var alignment=options.align(profile.data());
        String content=encode(alignment.apply(profile.data()));
        if(row==null)row=new DjSoundEntity(profile.id(),content);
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
