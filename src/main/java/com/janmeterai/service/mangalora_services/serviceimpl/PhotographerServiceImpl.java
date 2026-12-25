package com.janmeterai.service.mangalora_services.serviceimpl;

import com.janmeterai.service.mangalora_services.model.PhotographerProfile;
import com.janmeterai.service.mangalora_services.model.PhotographerDelta;
import com.janmeterai.service.mangalora_services.repository.PhotographerRepository;
import com.janmeterai.service.mangalora_services.service.PhotographerService;
import com.janmeterai.service.shared.PhotographerEntity;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;
import static org.springframework.http.HttpStatus.*;

@Service
@Transactional(readOnly = true)
public class PhotographerServiceImpl implements PhotographerService {
    private final PhotographerRepository photographers;
    private final ObjectMapper json;

    private final PhotographerOptions options;
    public PhotographerServiceImpl(PhotographerRepository photographers, ObjectMapper json, PhotographerOptions options) {
        this.options=options;
        this.photographers = photographers;
        this.json = json;
    }

    private PhotographerProfile view(PhotographerEntity row) {
        return new PhotographerProfile(row.getId(), row.getVersion(), row.isDemo(),
                json.readValue(row.getData(), PhotographerProfile.Data.class));
    }

    private static void require(boolean condition) {
        if (!condition) throw new ResponseStatusException(BAD_REQUEST);
    }

    private String encode(PhotographerProfile.Data data) {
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
        require(f.getOrDefault("Years of experience","").matches("[0-9]{1,2}"));
        require(!a.getOrDefault("Shoot services",List.of()).isEmpty());
        var ids = new HashSet<String>();
        for (String group : List.of("Shoot services","Products","Equipment","Team members",
                "Portfolio albums","Additional charges","Packages")) {
            for (String id : a.getOrDefault(group,List.of())) {
                require(!id.isBlank() && ids.add(id) && !f.getOrDefault(id+"/Name","").isBlank());
                if (group.equals("Equipment")) require(positive(f.get(id+"/Quantity")));
                if (List.of("Shoot services","Products","Additional charges","Packages").contains(group)) {
                    var price = amount(f.get(id+"/Price"));
                    require(price.signum()>0);
                    if (!group.equals("Packages")) continue;
                    String discount = f.getOrDefault(id+"/Discount","");
                    require(discount.isEmpty() || price.compareTo(amount(discount))>0);
                    require(!a.getOrDefault(id+"/Shoot services",List.of()).isEmpty());
                    for (String kind : List.of("Shoot services","Products","Equipment","Events")) {
                        for (String child : a.getOrDefault(id+"/"+kind,List.of())) {
                            require(a.getOrDefault(kind,List.of()).contains(child));
                            if (!kind.equals("Events") && !Boolean.parseBoolean(f.get(id+"/Hidden")))
                                require(!Boolean.parseBoolean(f.get(child+"/Hidden")));
                        }
                    }
                }
            }
        }
        String encoded = json.writeValueAsString(data);
        if (encoded.length() > 500000) throw new ResponseStatusException(CONTENT_TOO_LARGE);
        return encoded;
    }

    private static java.math.BigDecimal amount(String value) {
        require(value != null && value.matches("[0-9]{1,9}([.][0-9]{1,2})?"));
        return new java.math.BigDecimal(value);
    }

    private static boolean positive(String value) {
        return value != null && value.matches("[1-9][0-9]{0,8}");
    }

    private PhotographerEntity find(UUID id) {
        return photographers.findById(id).orElseThrow(() -> new ResponseStatusException(NOT_FOUND));
    }

    @Override public List<PhotographerProfile> list() {
        return photographers.findAll().stream().map(this::view)
                .sorted(Comparator.comparing(p -> p.data().fields().get("Business name"), String.CASE_INSENSITIVE_ORDER)).toList();
    }

    // Read only IDs and versions on a cache hit. Fetch the large JSON graphs in one bounded query.
    @Override public PhotographerDelta sync(Map<UUID,Long> known) {
        int batchSize = 6;
        List<UUID> changes = new ArrayList<>(batchSize);
        Set<UUID> removed = new LinkedHashSet<>(known.keySet());
        boolean more = false;
        for (var row : photographers.revisions()) {
            UUID id = row.getId();
            removed.remove(id);
            if (row.getVersion().equals(known.get(id))) continue;
            if (changes.size() < batchSize) changes.add(id);
            else more = true;
        }
        List<PhotographerProfile> rows = changes.isEmpty() ? List.of()
                : photographers.findAllById(changes).stream().map(this::view).toList();
        return new PhotographerDelta(rows,List.copyOf(removed),more);
    }

    @Override public PhotographerProfile get(UUID id) { return view(find(id)); }

    @Override @Transactional
    public PhotographerProfile create(PhotographerProfile profile) {
        require(profile.id() != null && profile.version() == null && !profile.demo());
        if (photographers.existsById(profile.id())) throw new ResponseStatusException(CONFLICT);
        return persist(profile,null);
    }

    @Override @Transactional
    public PhotographerProfile update(UUID id, PhotographerProfile profile) {
        require(id.equals(profile.id()));
        var row = find(id);
        if (!row.getVersion().equals(profile.version())) throw new ResponseStatusException(CONFLICT);
        return persist(profile,row);
    }

    private PhotographerProfile persist(PhotographerProfile profile, PhotographerEntity row) {
        encode(profile.data());
        var alignment=options.align(profile.data());
        String content=encode(alignment.apply(profile.data()));
        if(row==null)row=new PhotographerEntity(profile.id(),content);
        else row.update(content);
        var saved=photographers.saveAndFlush(row);
        alignment.link(saved.getId());
        return view(saved);
    }

    @Override @Transactional
    public void delete(UUID id, long version) {
        var row = find(id);
        if (row.getVersion() != version) throw new ResponseStatusException(CONFLICT);
        photographers.delete(row);
        photographers.flush();
    }
}
