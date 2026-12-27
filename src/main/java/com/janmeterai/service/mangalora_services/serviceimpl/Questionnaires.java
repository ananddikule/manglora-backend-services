package com.janmeterai.service.mangalora_services.serviceimpl;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.regex.Pattern;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;
import static org.springframework.http.HttpStatus.*;

@Service
public class Questionnaires {
    public record Question(String key,String label,String type,boolean required,List<String> options,Boolean priced) {
        public Question { priced=Boolean.TRUE.equals(priced); }
    }
    public record Form(String id,String kind,String name,List<String> services,List<Question> questions,boolean active,int version) {
        Form at(int revision){return new Form(id,kind,name,services,questions,active,revision);}
    }
    private static final Pattern KEY=Pattern.compile("[a-z0-9_-]{1,64}");
    private final JdbcTemplate db;
    private final ObjectMapper json;

    public Questionnaires(JdbcTemplate db,ObjectMapper json){this.db=db;this.json=json;}

    // A backup restored after the printing migration can still contain the earlier
    // single-choice definition. Serve and validate the same product list in both flows.
    private Form readForm(String definition){
        Form form=json.readValue(definition,Form.class);
        if(!"printing_services".equals(form.id()) || !"SERVICE".equals(form.kind())
                || !List.of("PRINTING_SERVICES").equals(form.services()))return form;
        for(int i=0;i<form.questions().size();i++){
            Question q=form.questions().get(i);
            if(!q.priced() || !"product".equals(q.key()) || !"SINGLE".equals(q.type()))continue;
            var questions=new ArrayList<>(form.questions());
            questions.set(i,new Question(q.key(),q.label(),"MULTI",q.required(),q.options(),true));
            return new Form(form.id(),form.kind(),form.name(),form.services(),questions,form.active(),form.version());
        }
        return form;
    }

    public List<Form> list(boolean activeOnly){
        return db.query("SELECT definition FROM planner_questionnaires ORDER BY id",
                (rs,n)->readForm(rs.getString(1))).stream()
                .filter(f->!activeOnly || f.active()).toList();
    }

    static void check(boolean ok){
        if(!ok)throw new ResponseStatusException(BAD_REQUEST,"Invalid planning details");
    }

    static boolean text(String value,int limit){
        return value!=null && !value.isBlank() && value.length()<=limit && value.indexOf(0)<0;
    }
    private static void services(List<String> list){
        check(list!=null && list.size()<=DashboardService.TABLES.size()
                && new HashSet<>(list).size()==list.size());
        for(String service:list)check(service!=null && DashboardService.TABLES.containsKey(service));
    }

    private static Map<String,Question> priced(Form form){
        Map<String,Question> keys=new HashMap<>();
        if(form!=null)for(Question q:form.questions())if(q.priced())keys.put(q.key(),q);
        return keys;
    }

    private static void validate(Form f,Form before){
        check(f!=null && f.id()!=null && KEY.matcher(f.id()).matches() && text(f.name(),100));
        check("FUNCTION".equals(f.kind()) || "SERVICE".equals(f.kind()));
        services(f.services());
        boolean service=f.kind().equals("SERVICE");
        if(service)check(f.services().size()==1);
        if(before!=null){
            check(before.kind().equals(f.kind()) && (!service || before.services().equals(f.services())));
        }
        check(f.questions()!=null && !f.questions().isEmpty() && f.questions().size()<=40);
        Set<String> seen=new HashSet<>();
        Map<String,Question> locked=priced(before);
        for(Question q:f.questions()){
            check(q!=null && q.key()!=null && KEY.matcher(q.key()).matches() && seen.add(q.key()));
            check(text(q.label(),160) && q.type()!=null && Set.of("SINGLE","MULTI","NUMBER","TEXT").contains(q.type()));
            boolean choice=q.type().equals("SINGLE") || q.type().equals("MULTI");
            check(q.options()!=null && (choice?q.options().size()>=2 && q.options().size()<=40:q.options().isEmpty()));
            Set<String> options=new HashSet<>();
            for(String option:q.options())check(text(option,100) && options.add(option.strip().toLowerCase(Locale.ROOT)));
            if(q.priced()){
                Question old=locked.remove(q.key());
                check(old!=null && old.type().equals(q.type()) && old.options().equals(q.options()));
            }
        }
        check(locked.isEmpty());
    }

    public Form create(Form input){
        validate(input,null);
        check(input.version()==0);
        Form form=input.at(1);
        try{
            db.update("INSERT INTO planner_questionnaires(id,definition) VALUES(?,?)",form.id(),json.writeValueAsString(form));
        }catch(DuplicateKeyException e){throw new ResponseStatusException(CONFLICT);}
        return form;
    }

    public Form update(String id,Form input){
        check(input!=null && id.equals(input.id()) && input.version()>0);
        Form before=db.query("SELECT definition FROM planner_questionnaires WHERE id=?",
                (rs,n)->readForm(rs.getString(1)),id).stream().findFirst()
                .orElseThrow(()->new ResponseStatusException(NOT_FOUND));
        if(before.version()!=input.version())throw new ResponseStatusException(CONFLICT);
        validate(input,before);
        Form next=input.at(input.version()+1);
        if(db.update("UPDATE planner_questionnaires SET definition=?,version=? WHERE id=? AND version=?",
                json.writeValueAsString(next),next.version(),id,input.version())!=1)throw new ResponseStatusException(CONFLICT);
        return next;
    }

    public void remove(String id,int version){
        if(db.update("DELETE FROM planner_questionnaires WHERE id=? AND version=?",id,version)!=1)
            throw new ResponseStatusException(CONFLICT);
    }

    static Form selected(List<Form> forms,String id){
        return forms.stream().filter(f->f.id().equals(id)).findFirst()
                .orElseThrow(()->new ResponseStatusException(CONFLICT,"Questionnaire has changed"));
    }

    static Map<String,Question> applicable(List<Form> forms,Form chosen,List<String> services){
        PlannerScope scope=PlannerScope.of(chosen,forms);
        Map<String,Question> questions=new LinkedHashMap<>();
        for(Form form:forms){
            if(form.id().equals(chosen.id()) || ("FUNCTION".equals(chosen.kind()) && "SERVICE".equals(form.kind())
                    && services.contains(form.services().get(0)))){
                for(Question q:form.questions()){
                    String key=form.id()+"."+q.key();
                    Question relevant=scope.constrain(key,q);
                    if(relevant!=null)questions.put(key,relevant);
                }
            }
        }
        return questions;
    }

    static boolean validAnswer(Question question,List<String> values){
        if(values==null || values.isEmpty() || values.size()>40 || values.size()!=new HashSet<>(values).size())return false;
        if(!"MULTI".equals(question.type()) && values.size()!=1)return false;
        if(values.size()>1 && (values.contains("No preference")
                || question.key().equals("setting") && values.contains("Indoor + outdoor")
                || question.key().equals("delivery") && values.contains("Both")))return false;
        for(String value:values){
            if(!text(value,500))return false;
            if(!question.options().isEmpty() && !question.options().contains(value))return false;
            if(question.type().equals("NUMBER") && (!value.matches("[0-9]{1,7}(?:[.][0-9]{1,3})?")
                    || new BigDecimal(value).signum()<=0))return false;
        }
        return true;
    }

    public List<Form> validateRequest(PlanOptimizer.Request request){
        check(request!=null && text(request.name(),100) && text(request.city(),100));
        check(request.planCount()>=1 && request.planCount()<=PlanOptimizer.Request.MAX_COUNT);
        check(request.eventName()==null || ("custom".equals(request.questionnaireId()) && text(request.eventName(),100)));
        check(request.state()!=null && request.state().length()<=100 && request.state().indexOf(0)<0);
        var pin=request.eventPin();
        if(pin!=null)check(PlanOptimizer.EventPin.validCoordinates(pin.latitude(),pin.longitude()) && text(pin.address(),1000));
        check(request.date()!=null && !request.date().isBefore(LocalDate.now(ZoneId.of("Asia/Kolkata")))
                && request.date().getYear()<=9999);
        check(request.guests()>=1 && request.guests()<=100000);
        check(request.budget()!=null && request.budget().signum()>0 && request.budget().scale()<=2
                && request.budget().compareTo(new BigDecimal("9999999999.99"))<=0);
        check(request.description()==null || request.description().length()<=1000 && request.description().indexOf(0)<0);
        services(request.services());
        check(!request.services().isEmpty() && request.answers()!=null);
        List<Form> active=list(true);
        Form chosen=selected(active,request.questionnaireId());
        if(chosen.kind().equals("SERVICE"))check(chosen.services().equals(request.services()));
        check(PlannerScope.of(chosen,active).services().containsAll(request.services()));
        var questions=applicable(active,chosen,request.services());
        var products=request.answers().get("printing_services.product");
        if(products!=null && products.size()>1){
            // Whitelist precisely one quantity field per validated product. A single count
            // must never be applied to both a run of cards and an individual design or board.
            Question product=questions.get("printing_services.product");
            check(product!=null && product.priced() && validAnswer(product,products));
            Question copies=questions.remove("printing_services.quantity");
            check(copies!=null && copies.priced() && "NUMBER".equals(copies.type()));
            for(String name:products)questions.put(PlanRates.printQuantityKey(products,name),copies);
        }
        check(questions.keySet().containsAll(request.answers().keySet()));
        questions.forEach((key,q)->{
            if(q.required() || request.answers().containsKey(key))check(validAnswer(q,request.answers().get(key)));
        });
        return active;
    }
}
