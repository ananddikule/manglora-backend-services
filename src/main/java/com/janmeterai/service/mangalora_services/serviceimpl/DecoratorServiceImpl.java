package com.janmeterai.service.mangalora_services.serviceimpl;

import com.janmeterai.service.mangalora_services.model.DecoratorProfile;
import com.janmeterai.service.mangalora_services.model.DecoratorDelta;
import com.janmeterai.service.mangalora_services.repository.DecoratorRepository;
import com.janmeterai.service.mangalora_services.service.DecoratorService;
import com.janmeterai.service.shared.DecoratorEntity;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;
import static org.springframework.http.HttpStatus.*;

@Service
@Transactional(readOnly = true)
public class DecoratorServiceImpl implements DecoratorService {
    private final DecoratorRepository decorators;
    private final ObjectMapper json;

    private final DecoratorOptions options;
    public DecoratorServiceImpl(DecoratorRepository decorators, ObjectMapper json, DecoratorOptions options) {
        this.options=options;
        this.decorators = decorators;
        this.json = json;
    }

    private DecoratorProfile view(DecoratorEntity row) {
        return new DecoratorProfile(row.getId(), row.getVersion(), row.isDemo(),
                json.readValue(row.getData(), DecoratorProfile.Data.class));
    }

    private static void require(boolean condition) {
        if (!condition) throw new ResponseStatusException(BAD_REQUEST);
    }

    private String encode(DecoratorProfile.Data data) {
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
        require(a.getOrDefault("Event type",List.of()).stream().anyMatch(v->!v.isBlank()));
        var stock=new HashSet<>(a.getOrDefault("Inventory",List.of()));
        var designs=new HashSet<>(a.getOrDefault("Designs",List.of()));
        require(!stock.isEmpty()||!designs.isEmpty());
        Set<String> ids=new HashSet<>();
        for(String kind:List.of("Themes","Inventory","Designs","Packages","Event packages")){
            for(String id:a.getOrDefault(kind,List.of())){
                String k=id+"/";
                require(!id.isBlank()&&ids.add(id)&&!f.getOrDefault(k+"Name","").isBlank());
                if(kind.equals("Themes"))continue;
                for(String field:List.of("Deposit","Installation","Extra"))
                    if(!f.getOrDefault(k+field,"").isBlank())amount(f.get(k+field));
                if(kind.equals("Inventory")){
                    String mode=f.getOrDefault(k+"Mode","");
                    require(Set.of("Rental","Sale","Both").contains(mode)&&f.getOrDefault(k+"Stock","").matches("[0-9]{1,9}"));
                    if(!mode.equals("Sale"))require(amount(f.get(k+"Rent")).signum()>0&&positive(f.get(k+"Days")));
                    if(!mode.equals("Rental"))require(amount(f.get(k+"Price")).signum()>0);
                    continue;
                }
                require(amount(f.get(k+"Price")).signum()>0);
                if(kind.equals("Designs"))require(a.getOrDefault("Themes",List.of()).containsAll(a.getOrDefault(k+"Theme",List.of())));
                if(kind.equals("Event packages")){
                    var rows=a.getOrDefault(k+"Functions",List.of());
                    require(!rows.isEmpty());
                    for(String row:rows){
                        require(ids.add(row)&&!f.getOrDefault(row+"/Name","").isBlank());
                        if(!f.getOrDefault(row+"/Price","").isBlank())require(amount(f.get(row+"/Price")).signum()>0);
                        lines(data,row,stock,designs,true);
                    }
                }else lines(data,id,stock,kind.equals("Designs")?Set.of():designs,kind.equals("Packages"));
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

    private static void lines(DecoratorProfile.Data data,String parent,Set<String> stock,Set<String> designs,boolean required){
        var items=data.albums().getOrDefault(parent+"/Items",List.of());
        require(!required||!items.isEmpty());
        require(new HashSet<>(items).size()==items.size());
        for(String child:items){
            String prefix=parent+"/"+child+"/";
            require((stock.contains(child)||designs.contains(child))&&positive(data.fields().get(prefix+"Qty")));
            if(!data.fields().getOrDefault(prefix+"Extra","").isBlank())amount(data.fields().get(prefix+"Extra"));
        }
    }

    private static boolean positive(String value) {
        return value != null && value.matches("[1-9][0-9]{0,8}");
    }

    private DecoratorEntity find(UUID id) {
        return decorators.findById(id).orElseThrow(() -> new ResponseStatusException(NOT_FOUND));
    }

    @Override public List<DecoratorProfile> list() {
        return decorators.findAll().stream().map(this::view)
                .sorted(Comparator.comparing(p -> p.data().fields().get("Business name"), String.CASE_INSENSITIVE_ORDER)).toList();
    }

    // Read only IDs and versions on a cache hit. Fetch the large JSON graphs in one bounded query.
    @Override public DecoratorDelta sync(Map<UUID,Long> known) {
        int batchSize = 6;
        List<UUID> changes = new ArrayList<>(batchSize);
        Set<UUID> removed = new LinkedHashSet<>(known.keySet());
        boolean more = false;
        for (var row : decorators.revisions()) {
            UUID id = row.getId();
            removed.remove(id);
            if (row.getVersion().equals(known.get(id))) continue;
            if (changes.size() < batchSize) changes.add(id);
            else more = true;
        }
        List<DecoratorProfile> rows = changes.isEmpty() ? List.of()
                : decorators.findAllById(changes).stream().map(this::view).toList();
        return new DecoratorDelta(rows,List.copyOf(removed),more);
    }

    @Override public DecoratorProfile get(UUID id) { return view(find(id)); }

    @Override @Transactional
    public DecoratorProfile create(DecoratorProfile profile) {
        require(profile.id() != null && profile.version() == null && !profile.demo());
        if (decorators.existsById(profile.id())) throw new ResponseStatusException(CONFLICT);
        return persist(profile,null);
    }

    @Override @Transactional
    public DecoratorProfile update(UUID id, DecoratorProfile profile) {
        require(id.equals(profile.id()));
        var row = find(id);
        if (!row.getVersion().equals(profile.version())) throw new ResponseStatusException(CONFLICT);
        return persist(profile,row);
    }

    private DecoratorProfile persist(DecoratorProfile profile, DecoratorEntity row) {
        encode(profile.data());
        var alignment=options.align(profile.data());
        String content=encode(alignment.apply(profile.data()));
        if(row==null)row=new DecoratorEntity(profile.id(),content);
        else row.update(content);
        var saved=decorators.saveAndFlush(row);
        alignment.link(saved.getId());
        return view(saved);
    }

    @Override @Transactional
    public void delete(UUID id, long version) {
        var row = find(id);
        if (row.getVersion() != version) throw new ResponseStatusException(CONFLICT);
        decorators.delete(row);
        decorators.flush();
    }
}
