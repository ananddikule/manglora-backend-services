package com.janmeterai.service.mangalora_services.serviceimpl;

import com.janmeterai.service.mangalora_services.model.TransportProfile;
import com.janmeterai.service.mangalora_services.model.TransportDelta;
import com.janmeterai.service.mangalora_services.repository.TransportRepository;
import com.janmeterai.service.mangalora_services.service.TransportService;
import com.janmeterai.service.shared.TransportEntity;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;
import static org.springframework.http.HttpStatus.*;

@Service
@Transactional(readOnly = true)
public class TransportServiceImpl implements TransportService {
    private final TransportRepository profiles;
    private final ObjectMapper json;

    private final TransportOptions options;
    public TransportServiceImpl(TransportRepository profiles, ObjectMapper json, TransportOptions options) {
        this.options=options;
        this.profiles = profiles;
        this.json = json;
    }

    private TransportProfile view(TransportEntity row) {
        return new TransportProfile(row.getId(), row.getVersion(), row.isDemo(),
                json.readValue(row.getData(), TransportProfile.Data.class));
    }

    private static void require(boolean condition) {
        if (!condition) throw new ResponseStatusException(BAD_REQUEST);
    }

    private String encode(TransportProfile.Data data) {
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
        var models=a.getOrDefault("Vehicle models",List.of());
        require(!models.isEmpty());
        for(String model:models){
            named(ids,f,model);
            require(!f.getOrDefault(model+"/Category","").isBlank());
            positive(f.get(model+"/Rate"));
            count(f.get(model+"/Seats"));
            var vehicles=a.getOrDefault(model+"/Vehicles",List.of());
            require(!vehicles.isEmpty());
            for(String vehicle:vehicles){
                named(ids,f,vehicle);
                if(!f.getOrDefault(vehicle+"/Rate","").isBlank())positive(f.get(vehicle+"/Rate"));
            }
        }
        for(String pack:a.getOrDefault("Packages",List.of())){
            named(ids,f,pack);
            String k=pack+"/";
            var price=positive(f.get(k+"Price"));
            if(!f.getOrDefault(k+"Discount","").isBlank())
                require(positive(f.get(k+"Discount")).compareTo(price)<=0);
            var selected=a.getOrDefault(k+"Vehicle models",List.of());
            require(!selected.isEmpty()&&models.containsAll(selected)&&new HashSet<>(selected).size()==selected.size());
            for(String model:selected){
                String line=k+model+"/";
                require(count(f.get(line+"Qty"))<=a.get(model+"/Vehicles").size());
                count(f.get(line+"Km"));
                if(!f.getOrDefault(line+"Extra","").isBlank())positive(f.get(line+"Extra"));
            }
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

    private TransportEntity find(UUID id) {
        return profiles.findById(id).orElseThrow(() -> new ResponseStatusException(NOT_FOUND));
    }

    @Override public List<TransportProfile> list() {
        return profiles.findAll().stream().map(this::view)
                .sorted(Comparator.comparing(p -> p.data().fields().get("Business name"), String.CASE_INSENSITIVE_ORDER)).toList();
    }

    // Read only IDs and versions on a cache hit. Fetch the large JSON graphs in one bounded query.
    @Override public TransportDelta sync(Map<UUID,Long> known) {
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
        List<TransportProfile> rows = changes.isEmpty() ? List.of()
                : profiles.findAllById(changes).stream().map(this::view).toList();
        return new TransportDelta(rows,List.copyOf(removed),more);
    }

    @Override public TransportProfile get(UUID id) { return view(find(id)); }

    @Override @Transactional
    public TransportProfile create(TransportProfile profile) {
        require(profile.id() != null && profile.version() == null && !profile.demo());
        if (profiles.existsById(profile.id())) throw new ResponseStatusException(CONFLICT);
        return persist(profile,null);
    }

    @Override @Transactional
    public TransportProfile update(UUID id, TransportProfile profile) {
        require(id.equals(profile.id()));
        var row = find(id);
        if (!row.getVersion().equals(profile.version())) throw new ResponseStatusException(CONFLICT);
        return persist(profile,row);
    }

    private TransportProfile persist(TransportProfile profile, TransportEntity row) {
        encode(profile.data());
        var alignment=options.align(profile.data());
        String content=encode(alignment.apply(profile.data()));
        if(row==null)row=new TransportEntity(profile.id(),content);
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
