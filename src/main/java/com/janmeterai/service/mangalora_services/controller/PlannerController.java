package com.janmeterai.service.mangalora_services.controller;

import com.janmeterai.service.mangalora_services.serviceimpl.*;
import com.janmeterai.service.mangalora_services.serviceimpl.Questionnaires.Form;
import com.janmeterai.service.shared.UserEntity;
import java.util.*;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping("/api/planner")
public class PlannerController {
    private final Questionnaires forms;
    private final EventPlans plans;
    private final PlannerAi ai;
    private final ExploreService explore;
    private final PlannerInventory inventory;
    public PlannerController(Questionnaires forms,EventPlans plans,PlannerAi ai,ExploreService explore,PlannerInventory inventory){
        this.inventory=inventory;
        this.explore=explore;
        this.forms=forms;this.plans=plans;this.ai=ai;
    }

    record CustomerForm(@JsonUnwrapped Form form, PlannerScope scope) {}

    @GetMapping("/questionnaires")
    List<?> questionnaires(Authentication auth){
        boolean customer=auth.getAuthorities().stream().anyMatch(a->"ROLE_APP_USER".equals(a.getAuthority()));
        List<Form> entries=forms.list(customer);
        if(!customer)return entries;
        return entries.stream().map(form->new CustomerForm(form,PlannerScope.of(form,entries))).toList();
    }

    @PostMapping("/questionnaires")
    @ResponseStatus(CREATED)
    Form create(@RequestBody Form form){return forms.create(form);}

    @PutMapping("/questionnaires/{id}")
    Form update(@PathVariable String id,@RequestBody Form form){return forms.update(id,form);}

    @DeleteMapping("/questionnaires/{id}")
    @ResponseStatus(NO_CONTENT)
    void remove(@PathVariable String id,@RequestParam int version){forms.remove(id,version);}

    record Coverage(List<String> services) {}
    record CustomEvent(String eventName,String city,String state,java.time.LocalDate date,int guests) {}

    // A typed title can contain a person's name, so keep it out of URLs.
    @PostMapping("/inventory")
    Coverage customInventory(@RequestBody CustomEvent event){
        return new Coverage(inventory.custom(event.eventName(),event.city(),event.state(),event.date(),event.guests()));
    }

    // Only public category keys cross the wire. A listing isn't a quote or a date reservation.
    @GetMapping("/coverage")
    Coverage coverage(@RequestParam String city,@RequestParam(defaultValue="") String state){
        var counts=explore.feed(city,state).categoryCounts();
        return new Coverage(counts.keySet().stream().sorted().toList());
    }

    @GetMapping("/inventory")
    Coverage inventory(@RequestParam String questionnaireId,@RequestParam String city,
                       @RequestParam(defaultValue="") String state,@RequestParam java.time.LocalDate date,
                       @RequestParam int guests){
        return new Coverage(inventory.available(questionnaireId,city,state,date,guests));
    }

    @PostMapping("/chat")
    PlannerAi.Reply chat(@RequestBody PlannerAi.Turn turn){
        return ai.chat(turn,forms.list(true));
    }

    @PostMapping("/interpret")
    PlannerAi.Suggestions interpret(@RequestBody PlannerAi.Brief brief){return ai.interpret(brief,forms.list(true));}

    @PostMapping("/generate")
    EventPlans.Recommendations generate(@RequestBody PlanOptimizer.Request request){return plans.generate(request);}

    @GetMapping("/plans")
    List<EventPlans.Plan> list(@AuthenticationPrincipal UserEntity user){return plans.list(user.getId(),false);}

    @PostMapping("/plans")
    EventPlans.Plan store(@AuthenticationPrincipal UserEntity user,@RequestBody EventPlans.Selection selection){
        return plans.store(user.getId(),selection);
    }

    @PutMapping("/plans/{id}")
    EventPlans.Plan update(@AuthenticationPrincipal UserEntity user,@PathVariable UUID id,@RequestBody EventPlans.Flags flags){
        return plans.change(user.getId(),id,flags);
    }
}
