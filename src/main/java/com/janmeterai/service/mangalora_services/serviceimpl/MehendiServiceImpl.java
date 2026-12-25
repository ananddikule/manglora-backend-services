package com.janmeterai.service.mangalora_services.serviceimpl;

import com.janmeterai.service.mangalora_services.model.MehendiProfile;
import com.janmeterai.service.mangalora_services.model.MehendiDelta;
import com.janmeterai.service.mangalora_services.repository.MehendiRepository;
import com.janmeterai.service.mangalora_services.service.MehendiService;
import com.janmeterai.service.shared.MehendiEntity;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;
import static org.springframework.http.HttpStatus.*;

@Service
@Transactional(readOnly = true)
public class MehendiServiceImpl implements MehendiService {
    private final MehendiRepository mehendis;
    private final ObjectMapper json;

    private final MehendiOptions options;
    public MehendiServiceImpl(MehendiRepository mehendis, ObjectMapper json, MehendiOptions options) {
        this.options=options;
        this.mehendis = mehendis;
        this.json = json;
    }

    private MehendiProfile view(MehendiEntity row) {
        return new MehendiProfile(row.getId(), row.getVersion(), row.isDemo(),
                json.readValue(row.getData(), MehendiProfile.Data.class));
    }

    private static void require(boolean condition) {
        if (!condition) throw new ResponseStatusException(BAD_REQUEST);
    }

    private String encode(MehendiProfile.Data data) {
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
        require(!a.getOrDefault("Customer",List.of()).isEmpty());
        Set<String> ids=new HashSet<>(), offerings=new HashSet<>();
        for(String kind:List.of("Designs","Group services","Hourly services","Artists","Products","Packages")){
            for(String id:a.getOrDefault(kind,List.of())){
                String k=id+"/";
                require(!id.isBlank() && ids.add(id) && !f.getOrDefault(k+"Name","").isBlank());
                if(!kind.equals("Artists")||!f.getOrDefault(k+"Price","").isEmpty())require(amount(f.get(k+"Price")).signum()>0);
                if(kind.equals("Products"))require(positive(f.get(k+"Minimum")) && f.getOrDefault(k+"Stock","").matches("[0-9]{1,9}"));
                if(kind.equals("Designs")){
                    offerings.add(id);
                    for(String v:a.getOrDefault(k+"Variants",List.of())){
                        require(ids.add(v)&&!f.getOrDefault(v+"/Name","").isBlank()&&amount(f.get(v+"/Price")).signum()>0);
                        offerings.add(v);
                    }
                }
                if(kind.equals("Hourly services")){
                    offerings.add(id);
                    require(positive(f.get(k+"Artists")) && positive(f.get(k+"Minimum hours")) && number(f.get(k+"Hours"))>=number(f.get(k+"Minimum hours")));
                }
                if(kind.equals("Group services")||kind.equals("Packages")){
                    int min=number(f.get(k+"Minimum")),max=number(f.get(k+"Maximum"));
                    require(max==0||max>=min);
                    if(kind.equals("Group services")){
                        offerings.add(id);
                        require(min>0);
                        var slabs=new ArrayList<>(a.getOrDefault(k+"Slabs",List.of()));
                        slabs.sort(Comparator.comparingInt(v->number(f.get(v+"/Minimum"))));
                        int last=0;
                        for(String v:slabs){
                            int lo=number(f.get(v+"/Minimum")),hi=number(f.get(v+"/Maximum"));
                            require(ids.add(v)&&lo>last&&lo>=min&&(hi==0||hi>=lo)&&(max==0||(lo<=max&&hi<=max))&&amount(f.get(v+"/Price")).signum()>0);
                            last=hi==0?Integer.MAX_VALUE:hi;
                        }
                    }else{
                        var items=a.getOrDefault(k+"Items",List.of());
                        require(!items.isEmpty()&&offerings.containsAll(items)&&new HashSet<>(items).size()==items.size());
                        for(String child:items){
                            int qty=number(f.get(k+child+"/Qty"));
                            require(qty>0);
                            if(a.getOrDefault("Group services",List.of()).contains(child)){
                                int limit=number(f.get(child+"/Maximum"));
                                require(qty>=number(f.get(child+"/Minimum"))&&(limit==0||qty<=limit));
                            }
                            if("Per hour".equals(f.get(child+"/Unit")))require(qty>=number(f.get(child+"/Minimum hours")));
                        }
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

    private static boolean positive(String value) {
        return value != null && value.matches("[1-9][0-9]{0,8}");
    }

    private MehendiEntity find(UUID id) {
        return mehendis.findById(id).orElseThrow(() -> new ResponseStatusException(NOT_FOUND));
    }

    @Override public List<MehendiProfile> list() {
        return mehendis.findAll().stream().map(this::view)
                .sorted(Comparator.comparing(p -> p.data().fields().get("Business name"), String.CASE_INSENSITIVE_ORDER)).toList();
    }

    // Read only IDs and versions on a cache hit. Fetch the large JSON graphs in one bounded query.
    @Override public MehendiDelta sync(Map<UUID,Long> known) {
        int batchSize = 6;
        List<UUID> changes = new ArrayList<>(batchSize);
        Set<UUID> removed = new LinkedHashSet<>(known.keySet());
        boolean more = false;
        for (var row : mehendis.revisions()) {
            UUID id = row.getId();
            removed.remove(id);
            if (row.getVersion().equals(known.get(id))) continue;
            if (changes.size() < batchSize) changes.add(id);
            else more = true;
        }
        List<MehendiProfile> rows = changes.isEmpty() ? List.of()
                : mehendis.findAllById(changes).stream().map(this::view).toList();
        return new MehendiDelta(rows,List.copyOf(removed),more);
    }

    @Override public MehendiProfile get(UUID id) { return view(find(id)); }

    @Override @Transactional
    public MehendiProfile create(MehendiProfile profile) {
        require(profile.id() != null && profile.version() == null && !profile.demo());
        if (mehendis.existsById(profile.id())) throw new ResponseStatusException(CONFLICT);
        return persist(profile,null);
    }

    @Override @Transactional
    public MehendiProfile update(UUID id, MehendiProfile profile) {
        require(id.equals(profile.id()));
        var row = find(id);
        if (!row.getVersion().equals(profile.version())) throw new ResponseStatusException(CONFLICT);
        return persist(profile,row);
    }

    private MehendiProfile persist(MehendiProfile profile, MehendiEntity row) {
        encode(profile.data());
        var alignment=options.align(profile.data());
        String content=encode(alignment.apply(profile.data()));
        if(row==null)row=new MehendiEntity(profile.id(),content);
        else row.update(content);
        var saved=mehendis.saveAndFlush(row);
        alignment.link(saved.getId());
        return view(saved);
    }

    @Override @Transactional
    public void delete(UUID id, long version) {
        var row = find(id);
        if (row.getVersion() != version) throw new ResponseStatusException(CONFLICT);
        mehendis.delete(row);
        mehendis.flush();
    }
}
