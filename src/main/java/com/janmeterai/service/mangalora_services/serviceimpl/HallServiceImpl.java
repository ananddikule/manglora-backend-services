package com.janmeterai.service.mangalora_services.serviceimpl;

import com.janmeterai.service.mangalora_services.model.HallProfile;
import com.janmeterai.service.mangalora_services.model.HallDelta;
import com.janmeterai.service.mangalora_services.repository.HallRepository;
import com.janmeterai.service.mangalora_services.service.HallService;
import com.janmeterai.service.shared.HallEntity;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;
import static org.springframework.http.HttpStatus.*;

@Service
@Transactional(readOnly = true)
public class HallServiceImpl implements HallService {
    private final HallRepository halls;
    private final ObjectMapper json;

    private final HallOptions options;

    public HallServiceImpl(HallRepository halls, ObjectMapper json, HallOptions options) {
        this.options=options;
        this.halls = halls;
        this.json = json;
    }

    private HallProfile view(HallEntity row) {
        return new HallProfile(row.getId(), row.getVersion(), row.isDemo(),
                json.readValue(row.getData(), HallProfile.Data.class));
    }

    private static void require(boolean condition) {
        if (!condition) throw new ResponseStatusException(BAD_REQUEST);
    }

    private String encode(HallProfile.Data data) {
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
        for (String key : List.of("Venue types","Cover image","Spaces"))
            require(!a.getOrDefault(key, List.of()).isEmpty());
        var spaces = a.get("Spaces");
        require(spaces.stream().anyMatch(id -> !Boolean.parseBoolean(f.get(id+"/Hidden"))
                && !f.getOrDefault(id+"/Name","").isBlank()
                && (positive(f.get(id+"/Seats")) || positive(f.get(id+"/Floating")))));
        for (String pack : a.getOrDefault("Packages",List.of())) {
            if (Boolean.parseBoolean(f.get(pack+"/Hidden"))) continue;
            var selected = a.getOrDefault(pack+"/Spaces",List.of());
            require(!f.getOrDefault(pack+"/Name","").isBlank() && positive(f.get(pack+"/Days")));
            require(!selected.isEmpty() && spaces.containsAll(selected));
            var areas = new HashSet<>(selected);
            for (String kind : List.of("Dining areas","Kitchens","Parking areas","Rooms","Furniture","Stages","Technical facilities")) {
                var picked = a.getOrDefault(pack+"/"+kind,List.of());
                require(a.getOrDefault(kind,List.of()).containsAll(picked));
                if (kind.equals("Dining areas") || kind.equals("Kitchens")) areas.addAll(picked);
            }
            for (String event : a.getOrDefault(pack+"/Functions",List.of())) {
                String prefix = pack+"/"+event+"/";
                var assigned = a.getOrDefault(prefix+"Areas",List.of());
                require(!assigned.isEmpty() && areas.containsAll(assigned));
                require(positive(f.get(prefix+"Day")) && Integer.parseInt(f.get(prefix+"Day")) <= Integer.parseInt(f.get(pack+"/Days")));
            }
        }
        String encoded = json.writeValueAsString(data);
        if (encoded.length() > 500000) throw new ResponseStatusException(CONTENT_TOO_LARGE);
        return encoded;
    }

    private static boolean positive(String value) {
        return value != null && value.matches("[1-9][0-9]{0,8}");
    }

    private HallEntity find(UUID id) {
        return halls.findById(id).orElseThrow(() -> new ResponseStatusException(NOT_FOUND));
    }

    @Override public List<HallProfile> list() {
        return halls.findAll().stream().map(this::view)
                .sorted(Comparator.comparing(p -> p.data().fields().get("Business name"), String.CASE_INSENSITIVE_ORDER)).toList();
    }

    // Read only IDs and versions on a cache hit. Fetch the large JSON graphs in one bounded query.
    @Override public HallDelta sync(Map<UUID,Long> known) {
        int batchSize = 6;
        List<UUID> changes = new ArrayList<>(batchSize);
        Set<UUID> removed = new LinkedHashSet<>(known.keySet());
        boolean more = false;
        for (var row : halls.revisions()) {
            UUID id = row.getId();
            removed.remove(id);
            if (row.getVersion().equals(known.get(id))) continue;
            if (changes.size() < batchSize) changes.add(id);
            else more = true;
        }
        List<HallProfile> rows = changes.isEmpty() ? List.of()
                : halls.findAllById(changes).stream().map(this::view).toList();
        return new HallDelta(rows,List.copyOf(removed),more);
    }

    @Override public HallProfile get(UUID id) { return view(find(id)); }

    @Override @Transactional
    public HallProfile create(HallProfile profile) {
        require(profile.id() != null && profile.version() == null && !profile.demo());
        if (halls.existsById(profile.id())) throw new ResponseStatusException(CONFLICT);
        return persist(profile,null);
    }

    @Override @Transactional
    public HallProfile update(UUID id, HallProfile profile) {
        require(id.equals(profile.id()));
        var row = find(id);
        if (!row.getVersion().equals(profile.version())) throw new ResponseStatusException(CONFLICT);
        return persist(profile,row);
    }

    private HallProfile persist(HallProfile profile, HallEntity row) {
        encode(profile.data());
        var alignment=options.align(profile.data());
        String content=encode(alignment.apply(profile.data()));
        if(row==null)row=new HallEntity(profile.id(),content);
        else row.update(content);
        var saved=halls.saveAndFlush(row);
        alignment.link(saved.getId());
        return view(saved);
    }

    @Override @Transactional
    public void delete(UUID id, long version) {
        var row = find(id);
        if (row.getVersion() != version) throw new ResponseStatusException(CONFLICT);
        halls.delete(row);
        halls.flush();
    }
}
