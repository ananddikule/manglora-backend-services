package com.janmeterai.service.mangalora_services.serviceimpl;

import java.util.*;
import java.util.regex.Pattern;
import com.janmeterai.service.mangalora_services.serviceimpl.Questionnaires.Form;
import com.janmeterai.service.mangalora_services.serviceimpl.Questionnaires.Question;

/** One event's menu and option constraints, shared by the app, inference and quote validation. */
public record PlannerScope(List<String> services, List<String> aliases,
                           Map<String,List<String>> options, Set<String> hidden) {
    private static final Map<String,List<String>> NAMES=Map.ofEntries(
            Map.entry("birthday",List.of("Birthday","Birthday Party","Bday","B'day","वाढदिवस","जन्मदिन")),
            Map.entry("anniversary",List.of("Anniversary","Wedding Anniversary","Marriage Anniversary","लग्नाचा वाढदिवस")),
            Map.entry("wedding",List.of("Wedding","Marriage","Wedding ceremony","लग्न","शादी")),
            Map.entry("engagement",List.of("Engagement","Ring ceremony","साखरपुडा","सगाई")),
            Map.entry("reception",List.of("Reception","Wedding reception","Marriage reception","स्वागत समारंभ")),
            Map.entry("haldi",List.of("Haldi","Haldi ceremony","हळद","हल्दी")),
            Map.entry("mehendi_function",List.of("Mehendi","Mehendi function","Mehandi","Mehndi","मेंदी","मेहंदी")),
            Map.entry("sangeet",List.of("Sangeet","Sangeet ceremony","संगीत")),
            Map.entry("baby_shower",List.of("Baby Shower","Dohale Jevan","डोहाळे जेवण","गोद भराई")),
            Map.entry("naming_ceremony",List.of("Naming Ceremony","Namkaran","बारसे","नामकरण")),
            Map.entry("munja",List.of("Munja","Thread ceremony","Upanayan","मुंज")),
            Map.entry("religious",List.of("Religious Function","Religious event","Pooja","Puja","पूजा")),
            Map.entry("corporate",List.of("Corporate Event","Corporate","Conference","Product Launch","Award Ceremony",
                    "Awards","Team Gathering","Training","Corporate Party","Company Event","Office Party","कॉर्पोरेट इव्हेंट"))
    );

    private static final Pattern SEPARATORS=Pattern.compile("[-_\\s]+");
    private static final Map<String,String> BY_NAME=new HashMap<>();
    static {
        NAMES.forEach((id,labels)->labels.forEach(label->BY_NAME.put(label.toLowerCase(Locale.ROOT),id)));
    }
    static String occasion(String label){
        if(label==null || label.isBlank())return "";
        return BY_NAME.getOrDefault(SEPARATORS.matcher(label.strip().toLowerCase(Locale.ROOT)).replaceAll(" "),"");
    }

    static String primaryAnchorEvent(String id){
        if("munja".equals(id))return "Religious Function";
        if("birthday".equals(id))return "Birthday Party";
        var names=NAMES.get(id);
        return names==null?"":names.get(0);
    }

    private static List<String> relatedServices(Form form){
        if("SERVICE".equals(form.kind()))return form.services();
        if("wedding".equals(form.id()))return DashboardService.TABLES.keySet().stream().sorted().toList();
        // New admin-created functions use their own explicitly linked categories.
        if(!NAMES.containsKey(form.id()) && !"custom".equals(form.id()) && !form.services().isEmpty())
            return form.services();
        List<String> related=new ArrayList<>(List.of("HALL","CATERERS","DECORATORS","PHOTOGRAPHER",
                "EVENT_ANCHORS","FLORISTS","DESSERTS","PRINTING_SERVICES","TENT"));
        switch(form.id()){
            case "engagement","reception","haldi","mehendi_function","sangeet" ->
                    related.addAll(List.of("DJ","CAKES","MAKEUP_ARTIST","MEHENDI","BRIDAL_SERVICES","ACCOMMODATION","TRANSPORTATION"));
            case "birthday","baby_shower","naming_ceremony" -> related.addAll(List.of("CAKES","DJ"));
            case "anniversary" -> related.addAll(List.of("CAKES","DJ","MAKEUP_ARTIST","TRANSPORTATION","ACCOMMODATION"));
            case "religious","munja" -> related.addAll(List.of("ACCOMMODATION","TRANSPORTATION"));
            case "corporate","custom" -> related.addAll(List.of("CAKES","DJ","ACCOMMODATION","TRANSPORTATION"));
            default -> { }
        }
        return related;
    }

    private static List<String> anchorChoices(String id,List<String> offered){
        List<String> wanted=switch(id){
            case "wedding" -> List.of("Wedding","Engagement","Haldi","Mehendi","Sangeet","Reception");
            case "corporate" -> List.of("Corporate Event","Award Ceremony","Product Launch");
            default -> {
                String primary=primaryAnchorEvent(id);
                yield primary.isEmpty()?List.of("Other Events"):List.of(primary);
            }
        };
        List<String> choices=new ArrayList<>();
        for(String name:wanted)for(String value:offered)
            if(name.equalsIgnoreCase(value) || name.equals("Birthday Party") && value.equalsIgnoreCase("Birthday")){
                choices.add(value);
                break;
            }
        return choices;
    }

    public static PlannerScope of(Form event,List<Form> active){
        if("SERVICE".equals(event.kind()))return new PlannerScope(event.services(),List.of(),Map.of(),Set.of());
        Set<String> allowed=new LinkedHashSet<>(relatedServices(event));
        Set<String> enabled=new HashSet<>();
        Map<String,List<String>> options=new LinkedHashMap<>();
        Set<String> hidden=new LinkedHashSet<>();
        boolean ceremony=Set.of("wedding","engagement","reception","haldi","mehendi_function","sangeet","munja","religious")
                .contains(event.id());
        boolean hasTheme=event.questions().stream().anyMatch(q->q.key().equals("theme"));
        for(Form part:active){
            if(!"SERVICE".equals(part.kind()) || !part.active())continue;
            String category=part.services().get(0);
            enabled.add(category);
            if(!allowed.contains(category))continue;
            for(Question q:part.questions()){
                String key=part.id()+"."+q.key();
                if(key.equals("event_anchors.event")){
                    var values=anchorChoices(event.id(),q.options());
                    if(values.isEmpty())allowed.remove(category);
                    else options.put(key,values);
                }else if(!ceremony && (key.equals("decorators.areas") || key.equals("tent.type"))){
                    var values=q.options().stream().filter(v->!v.equalsIgnoreCase("Mandap")).toList();
                    if(!values.isEmpty())options.put(key,values);
                }else if(hasTheme && key.equals("decorators.theme") && !q.required()){
                    hidden.add(key);
                }
            }
        }
        allowed.retainAll(enabled);
        var aliases=new LinkedHashSet<>(NAMES.getOrDefault(event.id(),List.of()));
        if("corporate".equals(event.id())){
            for(Question question:event.questions())if("event".equals(question.key()))aliases.addAll(question.options());
        }
        return new PlannerScope(List.copyOf(allowed),List.copyOf(aliases),options,hidden);
    }

    Question constrain(String key,Question q){
        if(hidden.contains(key))return null;
        var values=options.get(key);
        return values==null?q:new Question(q.key(),q.label(),q.type(),q.required(),values,q.priced());
    }
}
