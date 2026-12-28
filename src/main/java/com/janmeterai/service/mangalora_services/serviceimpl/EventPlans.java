package com.janmeterai.service.mangalora_services.serviceimpl;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.janmeterai.service.mangalora_services.serviceimpl.PlanOptimizer.*;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;
import static org.springframework.http.HttpStatus.*;
import static com.janmeterai.service.mangalora_services.serviceimpl.Questionnaires.check;

@Service
public class EventPlans {
    public record Plan(UUID id,Request request,Option option,boolean saved,boolean inCart,Instant createdAt) {}
    public record Selection(Request request,Option option,boolean inCart) {}
    public record Flags(Boolean saved,Boolean inCart) {}
    public record Recommendations(List<Option> options,String message,boolean aiUsed,int aiCount,String explanation,
                                  @JsonInclude(JsonInclude.Include.NON_EMPTY) List<Issue> issues,boolean hasMore,
                                  @JsonInclude(JsonInclude.Include.NON_NULL) String nextCursor) {
        public Recommendations { issues=issues==null?List.of():List.copyOf(issues); }
    }

    private final JdbcTemplate db;
    private final ObjectMapper json;
    private final Questionnaires forms;
    private final PlanOptimizer optimizer;
    private final PlannerAi ai;
    private final RowMapper<Plan> row;
    private static final String SELECT="SELECT id,request_data,option_data,saved,in_cart,created_at FROM customer_event_plans WHERE user_id=?";

    public EventPlans(JdbcTemplate db,ObjectMapper json,Questionnaires forms,PlanOptimizer optimizer,PlannerAi ai){
        this.db=db;
        this.json=json;
        this.forms=forms;
        this.optimizer=optimizer;
        this.ai=ai;
        row=(rs,n)->new Plan(rs.getObject(1,UUID.class),json.readValue(rs.getString(2),Request.class),
                json.readValue(rs.getString(3),Option.class),rs.getBoolean(4),rs.getBoolean(5),rs.getTimestamp(6).toInstant());
    }

    // Inference must not hold a database connection or a provider lock.
    public Recommendations generate(Request input){
        check(input!=null);
        boolean paged=input.pageSize()!=null;
        check(paged ? input.pageSize()==PlanCursor.SIZE : input.cursor()==null);
        Request request=input.event();
        var active=forms.validateRequest(request);
        Market market=optimizer.market(request,ai.enabled());
        if(market.problem()!=null){
            if(input.cursor()!=null)throw new ResponseStatusException(CONFLICT);
            Result issue=market.fallback(request);
            return new Recommendations(List.of(),issue.message(),false,0,"",issue.issues(),false,null);
        }
        PlanCursor cursor=paged?new PlanCursor(json,request,market,input.cursor()):null;
        List<List<Line>> previous=paged?cursor.previous():List.of();
        var seen=new HashSet<>(previous);
        // Ask only for this page. The price-ranked queue looks one item ahead so even an
        // exact multiple of five ends without requiring a final empty network request.
        int size=request.planCount();
        Result fallback=PlanCombinations.rank(market.groups(),request,previous.size()+size+(paged?1:0));
        var remaining=fallback.options().stream().filter(o->!seen.contains(o.items())).toList();
        // The model only accepts affordable combinations. When none exist, return the
        // closest complete catalogue estimates immediately, in increasing price order.
        List<List<Line>> proposals=market.hasAffordablePlan(request)
                ?ai.compose(request,active,market,previous):List.of();
        var plans=new LinkedHashMap<List<Line>,Option>();
        if(PlanCombinations.savingsFirst(request)){
            for(Option option:remaining){
                if(plans.size()==size || !proposals.contains(option.items()))break;
                plans.put(option.items(),option);
            }
        }else{
            for(var items:proposals){
                if(plans.size()==size)break;
                if(!seen.contains(items))plans.put(items,option(market,items));
            }
        }
        int generated=plans.size();
        for(Option option:remaining){
            if(plans.size()>=size)break;
            plans.putIfAbsent(option.items(),option);
        }
        List<Option> page=List.copyOf(plans.values());
        String next=paged && remaining.stream().anyMatch(o->!plans.containsKey(o.items()))?cursor.append(page):null;
        String explanation=generated==0?"":"This plan covers all your choices and leaves ₹"
                +request.budget().subtract(page.get(0).total()).stripTrailingZeros().toPlainString()
                +" in your budget.";
        return new Recommendations(page,fallback.message(),generated>0,generated,explanation,
                fallback.issues(),next!=null,next);
    }

    private static Option option(Market market,List<Line> items){
        var base=market.groups().stream().map(g->g.get(0)).toList();
        return new Option(PlanCombinations.title(base,items),items.stream().map(Line::amount)
                .reduce(java.math.BigDecimal.ZERO,java.math.BigDecimal::add),List.copyOf(items));
    }

    public List<Plan> list(UUID user,boolean cartOnly){
        return db.query(SELECT+(cartOnly?" AND in_cart":"")+" ORDER BY created_at DESC,id",row,user);
    }

    public int cartCount(UUID user){
        return db.queryForObject("SELECT count(*) FROM customer_event_plans WHERE user_id=? AND in_cart",Integer.class,user);
    }

    // Android JSON may drop trailing zeroes. Compare prices numerically, keep server values only.
    private boolean matches(Option trusted,Option received){
        if(received==null || received.total()==null || trusted.total().compareTo(received.total())!=0
                || received.items()==null || received.items().size()!=trusted.items().size())return false;
        for(int i=0;i<trusted.items().size();i++){
            Line a=trusted.items().get(i),b=received.items().get(i);
            if(b==null || b.amount()==null || b.quantity()==null || a.amount().compareTo(b.amount())!=0
                    || a.quantity().compareTo(b.quantity())!=0 || !Objects.equals(a.service(),b.service())
                    || !Objects.equals(a.id(),b.id()) || !Objects.equals(a.group(),b.group())
                    || !Objects.equals(a.itemId(),b.itemId()) || !Objects.equals(a.variantId(),b.variantId())
                    || !Objects.equals(a.unit(),b.unit()) || !Objects.equals(a.label(),b.label())
                    || !Objects.equals(a.provider(),b.provider())
                    || (!b.details().isEmpty() && !a.details().equals(b.details()))
                    || !Objects.equals(a.distanceMetres(),b.distanceMetres()))return false;
        }
        return true;
    }

    private Option confirmed(Request request,Option proposed){
        forms.validateRequest(request);
        Market market=optimizer.market(request,false);
        var conflict=new ResponseStatusException(CONFLICT,"Prices or availability changed. Recalculate your plan.");
        if(market.problem()!=null || proposed.items()==null || proposed.items().size()!=market.groups().size())throw conflict;
        // An AI combination may never appear in the deterministic shortlist. Verify each submitted
        // slot against its live provider, package and variant without running inference again.
        List<Line> current=new ArrayList<>();
        for(int i=0;i<market.groups().size();i++){
            Line item=proposed.items().get(i);
            if(item==null)throw conflict;
            current.add(market.groups().get(i).stream().filter(line->line.id().equals(item.id())
                    && line.group().equals(item.group()) && line.itemId().equals(item.itemId())
                    && line.variantId().equals(item.variantId())).findFirst().orElseThrow(()->conflict));
        }
        Option live=option(market,current);
        if(!matches(live,proposed))throw conflict;
        if(live.total().compareTo(request.budget())>0 && market.hasAffordablePlan(request))throw conflict;
        if(live.title().equals(proposed.title()))return live;
        return market.fallback(request).options().stream().filter(o->o.items().equals(current)).findFirst().orElse(live);
    }

    private String fingerprint(Request r,Option option){
        Request canonical=new Request(r.questionnaireId(),r.name(),r.city(),r.state(),r.date(),r.guests(),
                r.budget().setScale(2),r.services(),new TreeMap<>(r.answers()),Objects.toString(r.description(),""),r.eventPin(),
                r.name().equals(r.eventName())?null:r.eventName());
        try{
            // A different number of comparison results does not create a second cart entry.
            var event=json.valueToTree(canonical).asObject();
            event.remove("planCount");
            event.put("budget",canonical.budget());
            // Keep existing saved/cart identities stable across the addition of display details.
            var pricedItems=option.items().stream().map(line->line.withDetails(null)).toList();
            byte[] data=json.writeValueAsBytes(List.of(event,pricedItems));
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        }catch(NoSuchAlgorithmException impossible){throw new IllegalStateException(impossible);}
    }

    @Transactional
    public Plan store(UUID user,Selection selection){
        check(selection!=null && selection.option()!=null && selection.request()!=null);
        Request request=selection.request().event();
        Option option=confirmed(request,selection.option());
        String key=fingerprint(request,option);
        // Serialize only the short insert/merge for this owner, including double taps.
        db.queryForObject("SELECT id FROM app_users WHERE id=? FOR UPDATE",UUID.class,user);
        var existing=db.query(SELECT+" AND fingerprint=? FOR UPDATE",row,user,key);
        if(!existing.isEmpty()){
            Plan old=existing.get(0);
            // A fresh, confirmed selection can supply item details missing on older saves.
            if(!request.planCount().equals(old.request().planCount()) || !old.option().items().equals(option.items())){
                db.update("UPDATE customer_event_plans SET request_data=?,option_data=? WHERE id=? AND user_id=?",
                        json.writeValueAsString(request),json.writeValueAsString(option),old.id(),user);
                old=new Plan(old.id(),request,option,old.saved(),old.inCart(),old.createdAt());
            }
            return flags(user,old,old.saved() || !selection.inCart(),old.inCart() || selection.inCart());
        }
        UUID id=UUID.randomUUID();
        db.update("""
            INSERT INTO customer_event_plans(id,user_id,fingerprint,request_data,option_data,saved,in_cart)
            VALUES(?,?,?,?,?,?,?)
            """,id,user,key,json.writeValueAsString(request),json.writeValueAsString(option),!selection.inCart(),selection.inCart());
        return db.queryForObject(SELECT+" AND id=?",row,user,id);
    }

    @Transactional
    public Plan change(UUID user,UUID id,Flags flags){
        check(flags!=null && flags.saved()!=null && flags.inCart()!=null);
        Plan plan=db.query(SELECT+" AND id=? FOR UPDATE",row,user,id).stream().findFirst()
                .orElseThrow(()->new ResponseStatusException(NOT_FOUND));
        if(flags.inCart() && !plan.inCart()){
            try{
                Option live=confirmed(plan.request(),plan.option());
                if(!live.items().equals(plan.option().items())){
                    db.update("UPDATE customer_event_plans SET option_data=? WHERE id=? AND user_id=?",
                            json.writeValueAsString(live),id,user);
                    plan=new Plan(id,plan.request(),live,plan.saved(),plan.inCart(),plan.createdAt());
                }
            }
            catch(ResponseStatusException error){
                if(error.getStatusCode()==BAD_REQUEST)throw new ResponseStatusException(CONFLICT,"Review the plan before adding it");
                throw error;
            }
        }
        return flags(user,plan,flags.saved(),flags.inCart());
    }

    private Plan flags(UUID user,Plan plan,boolean saved,boolean cart){
        if(!saved && !cart)db.update("DELETE FROM customer_event_plans WHERE id=? AND user_id=?",plan.id(),user);
        else db.update("UPDATE customer_event_plans SET saved=?,in_cart=? WHERE id=? AND user_id=?",saved,cart,plan.id(),user);
        return new Plan(plan.id(),plan.request(),plan.option(),saved,cart,plan.createdAt());
    }
}
