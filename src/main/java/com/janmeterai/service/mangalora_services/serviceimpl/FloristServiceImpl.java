package com.janmeterai.service.mangalora_services.serviceimpl;

import com.janmeterai.service.mangalora_services.model.FloristProfile;
import com.janmeterai.service.mangalora_services.model.FloristDelta;
import com.janmeterai.service.mangalora_services.repository.FloristRepository;
import com.janmeterai.service.mangalora_services.service.FloristService;
import com.janmeterai.service.shared.FloristEntity;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;
import static org.springframework.http.HttpStatus.*;

@Service
@Transactional(readOnly = true)
public class FloristServiceImpl implements FloristService {
    private final FloristRepository profiles;
    private final ObjectMapper json;

    private final FloristOptions options;
    public FloristServiceImpl(FloristRepository profiles, ObjectMapper json, FloristOptions options) {
        this.options=options;
        this.profiles = profiles;
        this.json = json;
    }

    private FloristProfile view(FloristEntity row) {
        return new FloristProfile(row.getId(), row.getVersion(), row.isDemo(),
                json.readValue(row.getData(), FloristProfile.Data.class));
    }

    private static void require(boolean condition) {
        if (!condition) throw new ResponseStatusException(BAD_REQUEST);
    }

    private String encode(FloristProfile.Data data) {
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
        if(!f.getOrDefault("Advance (%)","").isBlank())
            require(decimal(f.get("Advance (%)")).compareTo(java.math.BigDecimal.valueOf(100))<=0);
        Set<String> ids=new HashSet<>(),offerings=new HashSet<>();
        for(String kind:List.of("Loose flowers","Floral products")){
            for(String id:a.getOrDefault(kind,List.of())){
                require(!f.getOrDefault(id+"/Type","").isBlank());
                listing(data,id,ids,offerings);
                for(String variant:a.getOrDefault(id+"/Variants",List.of())){
                    require(id.equals(f.get(variant+"/Parent")));
                    listing(data,variant,ids,offerings);
                }
            }
        }
        for(String id:a.getOrDefault("Packages",List.of())){
            String k=id+"/";
            require(!id.isBlank()&&!id.contains("/")&&ids.add(id)&&!f.getOrDefault(k+"Name","").isBlank());
            require(amount(f.get(k+"Price")).signum()>0);
            var items=a.getOrDefault(k+"Items",List.of());
            require(!items.isEmpty()&&offerings.containsAll(items)&&new HashSet<>(items).size()==items.size());
            for(String item:items)quantity(f,item,f.get(k+item+"/Qty"));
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

    private static java.math.BigDecimal decimal(String value){
        require(value!=null&&value.matches("[0-9]{1,9}([.][0-9]{1,3})?"));
        return new java.math.BigDecimal(value).stripTrailingZeros();
    }

    private static java.math.BigDecimal quantity(Map<String,String> f,String id,String raw){
        var q=decimal(raw);
        require(q.signum()>0);
        checkUnit(f,id,q);
        String min=f.getOrDefault(id+"/Minimum","");
        if(!min.isBlank())require(q.compareTo(decimal(min))>=0);
        return q;
    }

    private static void checkUnit(Map<String,String> f,String id,java.math.BigDecimal q){
        require(q.scale()<=0||List.of("kg","gram","metre","foot").contains(f.getOrDefault(id+"/Unit","")));
    }

    private static void listing(FloristProfile.Data data,String id,Set<String> ids,Set<String> offerings){
        var f=data.fields();
        String k=id+"/";
        require(!id.isBlank()&&!id.contains("/")&&ids.add(id)&&!f.getOrDefault(k+"Name","").isBlank());
        offerings.add(id);
        String mode=f.getOrDefault(k+"Mode","");
        require(List.of("Fixed","Daily","Seasonal","Price on request","Starting price","Bulk").contains(mode));
        require(List.of("kg","gram","100 gm","piece","dozen","bunch","bundle","metre","foot","pair","set","basket").contains(f.getOrDefault(k+"Unit","")));
        for(String field:List.of("Stock","Minimum"))
            if(!f.getOrDefault(k+field,"").isBlank())checkUnit(f,id,decimal(f.get(k+field)));
        if(!f.getOrDefault(k+"Until","").isBlank())require(f.getOrDefault(k+"From","").compareTo(f.get(k+"Until"))<=0);
        if(!mode.equals("Price on request")){
            var price=amount(f.get(k+"Price"));
            require(price.signum()>0);
            if(!f.getOrDefault(k+"MRP","").isBlank())require(amount(f.get(k+"MRP")).compareTo(price)>=0);
        }
        if(mode.equals("Bulk")){
            Set<java.math.BigDecimal> thresholds=new HashSet<>();
            for(String row:data.albums().getOrDefault(k+"Bulk",List.of())){
                require(!row.isBlank()&&!row.contains("/")&&ids.add(row));
                require(thresholds.add(quantity(f,id,f.get(row+"/From")))&&amount(f.get(row+"/Price")).signum()>0);
            }
            require(!thresholds.isEmpty());
        }
    }

    private FloristEntity find(UUID id) {
        return profiles.findById(id).orElseThrow(() -> new ResponseStatusException(NOT_FOUND));
    }

    @Override public List<FloristProfile> list() {
        return profiles.findAll().stream().map(this::view)
                .sorted(Comparator.comparing(p -> p.data().fields().get("Business name"), String.CASE_INSENSITIVE_ORDER)).toList();
    }

    // Read only IDs and versions on a cache hit. Fetch the large JSON graphs in one bounded query.
    @Override public FloristDelta sync(Map<UUID,Long> known) {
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
        List<FloristProfile> rows = changes.isEmpty() ? List.of()
                : profiles.findAllById(changes).stream().map(this::view).toList();
        return new FloristDelta(rows,List.copyOf(removed),more);
    }

    @Override public FloristProfile get(UUID id) { return view(find(id)); }

    @Override @Transactional
    public FloristProfile create(FloristProfile profile) {
        require(profile.id() != null && profile.version() == null && !profile.demo());
        if (profiles.existsById(profile.id())) throw new ResponseStatusException(CONFLICT);
        return persist(profile,null);
    }

    @Override @Transactional
    public FloristProfile update(UUID id, FloristProfile profile) {
        require(id.equals(profile.id()));
        var row = find(id);
        if (!row.getVersion().equals(profile.version())) throw new ResponseStatusException(CONFLICT);
        return persist(profile,row);
    }

    private FloristProfile persist(FloristProfile profile, FloristEntity row) {
        encode(profile.data());
        var alignment=options.align(profile.data());
        String content=encode(alignment.apply(profile.data()));
        if(row==null)row=new FloristEntity(profile.id(),content);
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
