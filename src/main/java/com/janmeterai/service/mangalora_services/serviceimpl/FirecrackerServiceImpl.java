package com.janmeterai.service.mangalora_services.serviceimpl;

import com.janmeterai.service.mangalora_services.model.FirecrackerProfile;
import com.janmeterai.service.mangalora_services.model.FirecrackerDelta;
import com.janmeterai.service.mangalora_services.repository.FirecrackerRepository;
import com.janmeterai.service.mangalora_services.service.FirecrackerService;
import com.janmeterai.service.shared.FirecrackerEntity;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;
import static org.springframework.http.HttpStatus.*;

@Service
@Transactional(readOnly = true)
public class FirecrackerServiceImpl implements FirecrackerService {
    private final FirecrackerRepository profiles;
    private final ObjectMapper json;

    private final FirecrackerOptions options;
    public FirecrackerServiceImpl(FirecrackerRepository profiles, ObjectMapper json, FirecrackerOptions options) {
        this.options=options;
        this.profiles = profiles;
        this.json = json;
    }

    private FirecrackerProfile view(FirecrackerEntity row) {
        return new FirecrackerProfile(row.getId(), row.getVersion(), row.isDemo(),
                json.readValue(row.getData(), FirecrackerProfile.Data.class));
    }

    private static void require(boolean condition) {
        if (!condition) throw new ResponseStatusException(BAD_REQUEST);
    }

    private String encode(FirecrackerProfile.Data data) {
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
        require(data.services().stream().noneMatch(String::isBlank));
        Set<String> ids=new HashSet<>(), categories=new HashSet<>();
        for(String group:List.of("Categories","Services","Products")){
            for(String id:a.getOrDefault(group,List.of())){
                require(id.matches("[a-zA-Z0-9_-]{1,80}")&&ids.add(id));
                String prefix=id+"/";
                String name=f.getOrDefault(prefix+"Name","").strip();
                require(!name.isEmpty());
                if(group.equals("Categories")){
                    require(categories.add(name.toLowerCase(java.util.Locale.ROOT)));
                    continue;
                }
                if(!Boolean.parseBoolean(f.get(prefix+"Quote"))){
                    String price=f.getOrDefault(prefix+"Price","");
                    require(price.matches("[0-9]{1,10}([.][0-9]{1,2})?")&&new java.math.BigDecimal(price).signum()>0);
                }
                checkDate(f.get(prefix+"Until"));
                if(group.equals("Products")){
                    require(a.getOrDefault("Categories",List.of()).contains(f.getOrDefault(prefix+"Category","")));
                    require(a.getOrDefault(prefix+"Cover",List.of()).stream().anyMatch(v->!v.isBlank()));
                }
            }
        }
        checkDate(f.get("Licence expiry"));
        String encoded = json.writeValueAsString(data);
        if (encoded.length() > 500000) throw new ResponseStatusException(CONTENT_TOO_LARGE);
        return encoded;
    }

    private static void checkDate(String value){
        if(value==null||value.isEmpty())return;
        try{java.time.LocalDate.parse(value);}
        catch(java.time.format.DateTimeParseException e){throw new ResponseStatusException(BAD_REQUEST);}
    }

    private FirecrackerEntity find(UUID id) {
        return profiles.findById(id).orElseThrow(() -> new ResponseStatusException(NOT_FOUND));
    }

    @Override public List<FirecrackerProfile> list() {
        return profiles.findAll().stream().map(this::view)
                .sorted(Comparator.comparing(p -> p.data().fields().get("Business name"), String.CASE_INSENSITIVE_ORDER)).toList();
    }

    // Read only IDs and versions on a cache hit. Fetch the large JSON graphs in one bounded query.
    @Override public FirecrackerDelta sync(Map<UUID,Long> known) {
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
        List<FirecrackerProfile> rows = changes.isEmpty() ? List.of()
                : profiles.findAllById(changes).stream().map(this::view).toList();
        return new FirecrackerDelta(rows,List.copyOf(removed),more);
    }

    @Override public FirecrackerProfile get(UUID id) { return view(find(id)); }

    @Override @Transactional
    public FirecrackerProfile create(FirecrackerProfile profile) {
        require(profile.id() != null && profile.version() == null && !profile.demo());
        if (profiles.existsById(profile.id())) throw new ResponseStatusException(CONFLICT);
        return persist(profile,null);
    }

    @Override @Transactional
    public FirecrackerProfile update(UUID id, FirecrackerProfile profile) {
        require(id.equals(profile.id()));
        var row = find(id);
        if (!row.getVersion().equals(profile.version())) throw new ResponseStatusException(CONFLICT);
        return persist(profile,row);
    }

    private FirecrackerProfile persist(FirecrackerProfile profile, FirecrackerEntity row) {
        encode(profile.data());
        var alignment=options.align(profile.data());
        String content=encode(alignment.apply(profile.data()));
        if(row==null)row=new FirecrackerEntity(profile.id(),content);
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
