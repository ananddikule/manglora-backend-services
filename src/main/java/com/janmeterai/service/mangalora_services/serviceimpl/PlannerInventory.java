package com.janmeterai.service.mangalora_services.serviceimpl;

import com.janmeterai.service.mangalora_services.serviceimpl.PlanOptimizer.Line;
import com.janmeterai.service.mangalora_services.serviceimpl.PlanOptimizer.Request;
import com.janmeterai.service.mangalora_services.serviceimpl.PublicProfileService.Key;
import com.janmeterai.service.mangalora_services.serviceimpl.PublicProfileService.Profile;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** Limit the service chips using what is known before service-specific questions are asked.
 * This is a feasibility check. Final pricing and availability are recalculated on comparison. */
@Service
public class PlannerInventory {
    // A group or product with a minimum order can be available even if a one-person
    // quote fails. Check these providers' dates now, and price the actual choice later.
    private static final Set<String> NEEDS_ANSWERS=Set.of("MEHENDI","MAKEUP_ARTIST","BRIDAL_SERVICES",
            "DESSERTS","TRANSPORTATION");
    private final Questionnaires forms;
    private final ExploreService explore;
    private final PublicProfileService profiles;
    private final PlanOptimizer optimizer;

    public PlannerInventory(Questionnaires forms, ExploreService explore, PublicProfileService profiles,
                            PlanOptimizer optimizer){
        this.forms=forms;
        this.explore=explore;
        this.profiles=profiles;
        this.optimizer=optimizer;
    }

    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public List<String> available(String questionnaireId,String city,String state,LocalDate date,int guests){
        return available(questionnaireId,null,city,state,date,guests);
    }

    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public List<String> custom(String name,String city,String state,LocalDate date,int guests){
        Questionnaires.check(Questionnaires.text(name,100));
        return available("custom",name.strip(),city,state,date,guests);
    }

    private List<String> available(String questionnaireId,String eventName,String city,String state,LocalDate date,int guests){
        Questionnaires.check(Questionnaires.text(questionnaireId,64) && Questionnaires.text(city,100));
        if(state==null)state="";
        Questionnaires.check(state.length()<=100 && state.indexOf(0)<0);
        Questionnaires.check(date!=null && !date.isBefore(LocalDate.now(ZoneId.of("Asia/Kolkata")))
                && date.getYear()<=9999 && guests>=1 && guests<=100000);
        var active=forms.list(true);
        var event=Questionnaires.selected(active,questionnaireId);
        var allowed=PlannerScope.of(event,active).services();
        var questions=Questionnaires.applicable(active,event,allowed);
        Map<String,List<String>> answers=new HashMap<>();
        // A single offered meal, printed product or ceremony is enough at this stage. Smaller parties
        // staying overnight and cakes sold in grams also need to remain discoverable.
        for(String key:List.of("caterers.meals","event_anchors.event","printing_services.product")){
            var q=questions.get(key);
            if(q!=null && !q.options().isEmpty())answers.put(key,q.options());
        }
        answers.put("accommodation.guests",List.of("1"));
        // Empty services means no outside-vendor policies constrain the venue yet.
        Request probe=new Request(event.id(),event.name(),city,state,date,guests,BigDecimal.ZERO,List.of(),answers,"",null,eventName);
        Set<String> found=new HashSet<>();
        Set<Key> batch=new HashSet<>();
        for(var card:explore.inCity(city,state)){
            if(!allowed.contains(card.service()) || found.contains(card.service()))continue;
            batch.add(new Key(card.service(),card.id()));
            if(batch.size()==64){
                inspect(batch,probe,found);
                if(found.size()==allowed.size())break;
                batch.clear();
            }
        }
        if(!batch.isEmpty() && found.size()<allowed.size())inspect(batch,probe,found);
        return allowed.stream().filter(found::contains).toList();
    }

    private void inspect(Set<Key> batch,Request probe,Set<String> found){
        optimizer.removeUnavailable(batch,probe);
        var blocked=optimizer.hallCalendar(batch,probe.date().toString());
        batch.removeIf(key->{
            if(!NEEDS_ANSWERS.contains(key.service()))return false;
            found.add(key.service());
            return true;
        });
        for(Profile profile:profiles.batch(batch,null).values()){
            String service=profile.service();
            if(found.contains(service))continue;
            if(hasOffer(probe,profile,blocked.getOrDefault(profile.id(),Set.of())))found.add(service);
        }
    }

    private static boolean hasOffer(Request probe,Profile profile,Set<String> blocked){
        // A custom occasion may have a vendor-specific name. It is intentionally absent
        // from this early request, so no name-based exclusion can yet be definitive.
        if("custom".equals(probe.questionnaireId()) && probe.eventName()==null){
            if("EVENT_ANCHORS".equals(profile.service()))return true;
            if(profile.data().fields().keySet().stream().anyMatch(k->k.endsWith("/Event")))return true;
            if(profile.data().albums().keySet().stream().anyMatch(k->k.endsWith("/Events")
                    || k.endsWith("/Event type") || k.endsWith("/Event")
                    || Set.of("Events","Events supported","Event type").contains(k)))return true;
        }
        Map<String,List<Line>> groups=new HashMap<>();
        switch(profile.service()){
            case "CATERERS" -> {
                for(String meal:PlanRates.meals(probe))groups.put("CATERERS · "+meal,new ArrayList<>());
            }
            case "EVENT_ANCHORS" -> {
                for(String event:PlanRates.anchorEvents(probe))groups.put(PlanRates.anchorKey(event),new ArrayList<>());
            }
            case "PRINTING_SERVICES" -> PlanRates.printGroups(probe,groups);
            default -> groups.put(profile.service(),new ArrayList<>());
        }
        new PlanRates(probe,profile,null).collect(groups,blocked);
        return groups.values().stream().anyMatch(lines->!lines.isEmpty());
    }
}
