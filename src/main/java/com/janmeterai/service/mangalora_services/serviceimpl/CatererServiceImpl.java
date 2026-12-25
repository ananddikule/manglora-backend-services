package com.janmeterai.service.mangalora_services.serviceimpl;

import com.janmeterai.service.mangalora_services.model.CatererProfile;
import com.janmeterai.service.mangalora_services.model.CatererDelta;
import com.janmeterai.service.mangalora_services.repository.CatererRepository;
import com.janmeterai.service.mangalora_services.service.CatererService;
import com.janmeterai.service.shared.CatererEntity;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;
import static org.springframework.http.HttpStatus.*;

@Service
@Transactional(readOnly = true)
public class CatererServiceImpl implements CatererService {
    private final CatererRepository caterers;
    private final ObjectMapper json;

    private final CatererOptions options;
    public CatererServiceImpl(CatererRepository caterers, ObjectMapper json, CatererOptions options) {
        this.options=options;
        this.caterers = caterers;
        this.json = json;
    }

    private CatererProfile view(CatererEntity row) {
        return new CatererProfile(row.getId(), row.getVersion(), row.isDemo(),
                json.readValue(row.getData(), CatererProfile.Data.class));
    }

    private static void require(boolean condition) {
        if (!condition) throw new ResponseStatusException(BAD_REQUEST);
    }

    private String encode(CatererProfile.Data data) {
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
        require(a.getOrDefault("Catering type",List.of()).stream().anyMatch(v->!v.isBlank()));
        require(!(Boolean.parseBoolean(f.get("Free food tasting"))&&Boolean.parseBoolean(f.get("Paid food tasting"))));
        require(number(f.get("Advance (%)"))<=100);
        range(f,"",0);
        Set<String> ids=new HashSet<>();
        for(String kind:List.of("Food menu","Live counters","Labour","Plate packages","Event packages")){
            for(String id:a.getOrDefault(kind,List.of())){
                String k=id+"/";
                require(!id.isBlank()&&ids.add(id)&&!f.getOrDefault(k+"Name","").isBlank());
                if(!kind.equals("Food menu")||!f.getOrDefault(k+"Price","").isEmpty())
                    require(amount(f.get(k+"Price")).signum()>0);
                if(kind.equals("Food menu"))require(!f.getOrDefault(k+"Category","").isBlank());
                if(kind.equals("Live counters"))require(a.getOrDefault("Food menu",List.of()).containsAll(a.getOrDefault(k+"Items",List.of())));
                if(kind.equals("Plate packages"))validatePlate(data,id);
                if(kind.equals("Event packages")){
                    var rows=a.getOrDefault(k+"Meals",List.of());
                    require(!rows.isEmpty());
                    for(String row:rows){
                        String menu=f.get(row+"/Menu");
                        require(ids.add(row)&&!f.getOrDefault(row+"/Event","").isBlank()&&!f.getOrDefault(row+"/Meal","").isBlank());
                        require(menu!=null&&a.getOrDefault("Plate packages",List.of()).contains(menu));
                        int guests=number(f.get(row+"/Guests"));
                        require(guests>0);
                        range(f,"",guests);
                        range(f,menu+"/",guests);
                        if(!f.getOrDefault(row+"/Rate","").isEmpty())require(amount(f.get(row+"/Rate")).signum()>0);
                    }
                }
            }
        }
        require(!ids.isEmpty());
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

    private static void range(Map<String,String> f,String prefix,int guests){
        int min=number(f.get(prefix+"Minimum guests")),max=number(f.get(prefix+"Maximum guests"));
        require(max==0||max>=min);
        require(guests==0||(guests>=min&&(max==0||guests<=max)));
    }

    private static void validatePlate(CatererProfile.Data data,String plate){
        var a=data.albums();
        var f=data.fields();
        range(f,plate+"/",0);
        var items=a.getOrDefault(plate+"/Items",List.of());
        require(!items.isEmpty()&&new HashSet<>(items).size()==items.size());
        Map<String,Integer> counts=new HashMap<>(),mandatory=new HashMap<>();
        for(String child:items){
            boolean counter=a.getOrDefault("Live counters",List.of()).contains(child);
            require(counter||a.getOrDefault("Food menu",List.of()).contains(child));
            String category=counter?"Live counters":f.get(child+"/Category");
            counts.merge(category,1,Integer::sum);
            if(Boolean.parseBoolean(f.get(plate+"/"+child+"/Required")))mandatory.merge(category,1,Integer::sum);
        }
        if(!"Customisable".equals(f.get(plate+"/Mode")))return;
        counts.forEach((category,size)->{
            String rule=CatererOptions.rule(plate,category);
            int min=number(f.get(rule+"/Min"));
            int max=f.getOrDefault(rule+"/Max","").isBlank()?size:number(f.get(rule+"/Max"));
            require(max>0&&max<=size&&min<=max&&mandatory.getOrDefault(category,0)<=max);
        });
    }

    private CatererEntity find(UUID id) {
        return caterers.findById(id).orElseThrow(() -> new ResponseStatusException(NOT_FOUND));
    }

    @Override public List<CatererProfile> list() {
        return caterers.findAll().stream().map(this::view)
                .sorted(Comparator.comparing(p -> p.data().fields().get("Business name"), String.CASE_INSENSITIVE_ORDER)).toList();
    }

    // Read only IDs and versions on a cache hit. Fetch the large JSON graphs in one bounded query.
    @Override public CatererDelta sync(Map<UUID,Long> known) {
        int batchSize = 6;
        List<UUID> changes = new ArrayList<>(batchSize);
        Set<UUID> removed = new LinkedHashSet<>(known.keySet());
        boolean more = false;
        for (var row : caterers.revisions()) {
            UUID id = row.getId();
            removed.remove(id);
            if (row.getVersion().equals(known.get(id))) continue;
            if (changes.size() < batchSize) changes.add(id);
            else more = true;
        }
        List<CatererProfile> rows = changes.isEmpty() ? List.of()
                : caterers.findAllById(changes).stream().map(this::view).toList();
        return new CatererDelta(rows,List.copyOf(removed),more);
    }

    @Override public CatererProfile get(UUID id) { return view(find(id)); }

    @Override @Transactional
    public CatererProfile create(CatererProfile profile) {
        require(profile.id() != null && profile.version() == null && !profile.demo());
        if (caterers.existsById(profile.id())) throw new ResponseStatusException(CONFLICT);
        return persist(profile,null);
    }

    @Override @Transactional
    public CatererProfile update(UUID id, CatererProfile profile) {
        require(id.equals(profile.id()));
        var row = find(id);
        if (!row.getVersion().equals(profile.version())) throw new ResponseStatusException(CONFLICT);
        return persist(profile,row);
    }

    private CatererProfile persist(CatererProfile profile, CatererEntity row) {
        encode(profile.data());
        var alignment=options.align(profile.data());
        String content=encode(alignment.apply(profile.data()));
        if(row==null)row=new CatererEntity(profile.id(),content);
        else row.update(content);
        var saved=caterers.saveAndFlush(row);
        alignment.link(saved.getId());
        return view(saved);
    }

    @Override @Transactional
    public void delete(UUID id, long version) {
        var row = find(id);
        if (row.getVersion() != version) throw new ResponseStatusException(CONFLICT);
        caterers.delete(row);
        caterers.flush();
    }
}
