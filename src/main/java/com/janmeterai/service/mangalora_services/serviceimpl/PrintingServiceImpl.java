package com.janmeterai.service.mangalora_services.serviceimpl;

import com.janmeterai.service.mangalora_services.model.PrintingProfile;
import com.janmeterai.service.mangalora_services.model.PrintingDelta;
import com.janmeterai.service.mangalora_services.repository.PrintingRepository;
import com.janmeterai.service.mangalora_services.service.PrintingService;
import com.janmeterai.service.shared.PrintingEntity;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;
import static org.springframework.http.HttpStatus.*;

@Service
@Transactional(readOnly = true)
public class PrintingServiceImpl implements PrintingService {
    private final PrintingRepository profiles;
    private final ObjectMapper json;

    private final PrintingOptions options;
    public PrintingServiceImpl(PrintingRepository profiles, ObjectMapper json, PrintingOptions options) {
        this.options=options;
        this.profiles = profiles;
        this.json = json;
    }

    private PrintingProfile view(PrintingEntity row) {
        return new PrintingProfile(row.getId(), row.getVersion(), row.isDemo(),
                json.readValue(row.getData(), PrintingProfile.Data.class));
    }

    private static void require(boolean condition) {
        if (!condition) throw new ResponseStatusException(BAD_REQUEST);
    }

    private String encode(PrintingProfile.Data data) {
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
        require(!data.services().isEmpty());
        require(f.getOrDefault("Years of experience","").matches("[0-9]{0,3}"));
        for(String key:List.of("Opening time","Closing time")){
            String time=f.getOrDefault(key,"");
            require(time.isEmpty() || (time.matches("[0-9]{1,4}")&&Integer.parseInt(time)<1440));
        }
        for(String name:data.services()){
            require(!name.isBlank()&&!name.contains("/"));
            String prefix="service/"+name+"/";
            price(f,prefix+"price");
            require(f.getOrDefault(prefix+"minimum","").matches("[0-9]{0,9}"));
        }
        String encoded = json.writeValueAsString(data);
        if (encoded.length() > 500000) throw new ResponseStatusException(CONTENT_TOO_LARGE);
        return encoded;
    }

    private static java.math.BigDecimal price(Map<String,String> fields,String key){
        String raw=fields.getOrDefault(key,"");
        if(raw.isEmpty())return null;
        require(raw.matches("[0-9]{1,9}([.][0-9]{1,2})?"));
        return new java.math.BigDecimal(raw);
    }

    private PrintingEntity find(UUID id) {
        return profiles.findById(id).orElseThrow(() -> new ResponseStatusException(NOT_FOUND));
    }

    @Override public List<PrintingProfile> list() {
        return profiles.findAll().stream().map(this::view)
                .sorted(Comparator.comparing(p -> p.data().fields().get("Business name"), String.CASE_INSENSITIVE_ORDER)).toList();
    }

    // Read only IDs and versions on a cache hit. Fetch the large JSON graphs in one bounded query.
    @Override public PrintingDelta sync(Map<UUID,Long> known) {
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
        List<PrintingProfile> rows = changes.isEmpty() ? List.of()
                : profiles.findAllById(changes).stream().map(this::view).toList();
        return new PrintingDelta(rows,List.copyOf(removed),more);
    }

    @Override public PrintingProfile get(UUID id) { return view(find(id)); }

    @Override @Transactional
    public PrintingProfile create(PrintingProfile profile) {
        require(profile.id() != null && profile.version() == null && !profile.demo());
        if (profiles.existsById(profile.id())) throw new ResponseStatusException(CONFLICT);
        return persist(profile,null);
    }

    @Override @Transactional
    public PrintingProfile update(UUID id, PrintingProfile profile) {
        require(id.equals(profile.id()));
        var row = find(id);
        if (!row.getVersion().equals(profile.version())) throw new ResponseStatusException(CONFLICT);
        return persist(profile,row);
    }

    private PrintingProfile persist(PrintingProfile profile, PrintingEntity row) {
        encode(profile.data());
        var alignment=options.align(profile.data());
        String content=encode(alignment.apply(profile.data()));
        if(row==null)row=new PrintingEntity(profile.id(),content);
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
