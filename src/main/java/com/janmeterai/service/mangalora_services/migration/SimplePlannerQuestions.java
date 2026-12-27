package com.janmeterai.service.mangalora_services.migration;

import java.sql.SQLException;
import java.util.Map;
import java.util.Set;
import liquibase.change.custom.CustomTaskChange;
import liquibase.database.Database;
import liquibase.database.jvm.JdbcConnection;
import liquibase.exception.CustomChangeException;
import liquibase.exception.ValidationErrors;
import liquibase.resource.ResourceAccessor;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/** Rewrite only seed prompts that still match their original form, key, type and wording. */
public final class SimplePlannerQuestions implements CustomTaskChange {
    private record Prompt(String type,String original,String updated) {}

    private static Map.Entry<String,Prompt> prompt(String key,String type,String original,String updated){
        return Map.entry(key,new Prompt(type,original,updated));
    }

    private static final Set<String> OPTIONAL_ESTIMATES=Set.of(
            "transportation.km","cakes.weight","printing_services.quantity");
    private static final Prompt THEME=new Prompt("TEXT","Is there a theme or colour palette you would like?",
            "Any colours or theme you like, such as pink and gold?");
    private static final Prompt STYLE=new Prompt("SINGLE","How would you like the celebration to feel?",
            "What style would you like for your event?");
    private static final Map<String,Prompt> PROMPTS=Map.ofEntries(
            prompt("wedding.ceremonies","MULTI","Which ceremonies are part of your wedding day?",
                    "Which events will you have on the wedding day?"),
            Map.entry("wedding.style",STYLE),
            prompt("engagement.setup","MULTI","What would you like to include?",
                    "What would you like to do at the engagement?"),
            Map.entry("engagement.theme",THEME),
            prompt("reception.format","SINGLE","How would you like to welcome guests?",
                    "What kind of reception would you like?"),
            prompt("haldi.setup","MULTI","Which areas need a setup?",
                    "Which areas should we set up for the Haldi?"),
            Map.entry("haldi.theme",THEME),
            prompt("mehendi_function.activities","MULTI","Which activities are you planning?",
                    "What would you like to do at the Mehendi?"),
            Map.entry("mehendi_function.theme",THEME),
            prompt("sangeet.performances","MULTI","What is on the programme?",
                    "What music or dancing are you planning for the Sangeet?"),
            Map.entry("sangeet.theme",THEME),
            prompt("birthday.age","SINGLE","Who are you celebrating?",
                    "Which age group is the birthday for?"),
            Map.entry("birthday.theme",THEME),
            prompt("anniversary.years","NUMBER","Which anniversary is it?",
                    "How many years are you celebrating?"),
            Map.entry("anniversary.style",STYLE),
            prompt("baby_shower.activities","MULTI","What would you like to include?",
                    "What would you like to do at the baby shower?"),
            Map.entry("baby_shower.theme",THEME),
            prompt("naming_ceremony.ceremony","SINGLE","What kind of ceremony are you planning?",
                    "How would you like to celebrate the naming ceremony?"),
            prompt("naming_ceremony.notes","TEXT","What else should your providers know?",
                    "Anything else to plan for, like a quiet space for the baby?"),
            prompt("munja.rituals","MULTI","Which arrangements do you need?",
                    "What will you need at the venue for the Munja?"),
            prompt("munja.notes","TEXT","What else should your providers know?",
                    "Anything else to plan for, like seats for older guests?"),
            prompt("religious.occasion","TEXT","What is the occasion?",
                    "Which occasion are you planning, such as a puja or a festival?"),
            prompt("religious.arrangement","MULTI","What should the venue provide?",
                    "What will you need at the venue?"),
            prompt("corporate.event","SINGLE","What are you organising?",
                    "What kind of work event are you planning?"),
            prompt("corporate.equipment","MULTI","Which facilities do you need?",
                    "What do you need at the venue for your team or guests?"),
            Map.entry("custom.style",STYLE),
            prompt("custom.notes","TEXT","What else should your providers know?",
                    "Anything else we should plan for?"),
            prompt("hall.setting","SINGLE","Which setting would you prefer?",
                    "Would you like an indoor space, an outdoor space or both?"),
            prompt("hall.amenities","MULTI","Which venue features would you like?",
                    "What would you like at the venue, such as parking or AC?"),
            prompt("photographer.coverage","MULTI","What would you like captured?",
                    "What kinds of photos or videos would you like?"),
            prompt("photographer.delivery","SINGLE","What would you like to receive?",
                    "Would you like digital photos, a printed album or both?"),
            prompt("mehendi.guests","NUMBER","How many people want Mehendi?",
                    "About how many people would like mehendi?"),
            prompt("mehendi.design","MULTI","Which styles do you like?",
                    "Which mehendi styles do you like?"),
            prompt("decorators.areas","MULTI","Where do you need decoration?",
                    "Which parts of the venue would you like decorated?"),
            Map.entry("decorators.theme",THEME),
            prompt("caterers.food","SINGLE","Which food preference should the caterer accommodate?",
                    "What kind of food should the caterer serve?"),
            prompt("caterers.meals","MULTI","Which meals do you need for your guests?",
                    "Which meals or snacks would you like to serve?"),
            prompt("caterers.diet","TEXT","Any dietary needs or allergies to discuss with the caterer?",
                    "Any food allergies or special diets the caterer should know about?"),
            prompt("makeup_artist.guests","NUMBER","How many people need makeup?",
                    "About how many people need makeup?"),
            prompt("makeup_artist.style","SINGLE","What look would you like?",
                    "What kind of makeup would you like?"),
            prompt("bridal_services.guests","NUMBER","How many people need styling?",
                    "About how many people need help getting ready?"),
            prompt("bridal_services.needs","MULTI","Which services would you like?",
                    "What would you like help with when getting ready?"),
            prompt("dj.hours","NUMBER","How many hours of music do you need?",
                    "About how many hours should the DJ play?"),
            prompt("dj.music","MULTI","Which music styles would you like?",
                    "What music would you like the DJ to play?"),
            prompt("tent.type","SINGLE","What kind of setup are you planning?",
                    "What kind of tent or cover would you like?"),
            prompt("tent.needs","MULTI","What should be included?",
                    "What should come with the tent or canopy?"),
            prompt("furniture.quantity","NUMBER","How many pieces of furniture do you need?",
                    "About how many pieces of furniture do you need?"),
            prompt("furniture.items","MULTI","Which furniture would you like?",
                    "What furniture are you looking for?"),
            prompt("transportation.km","NUMBER","How many kilometres will each vehicle travel, including the return journey?",
                    "Do you know the round-trip distance per vehicle in km? You can choose a travel package instead."),
            prompt("transportation.passengers","NUMBER","How many passengers will travel together?",
                    "About how many people will travel together?"),
            prompt("accommodation.guests","NUMBER","How many guests need accommodation?",
                    "About how many people need a place to stay?"),
            prompt("cakes.weight","NUMBER","How many kilograms of cake do you need?",
                    "Do you have a cake size in mind (in kg)? You can go with the bakery’s available sizes."),
            prompt("cakes.flavour","TEXT","What flavour and design would you like?",
                    "Any cake flavour or design you like, such as chocolate with flowers?"),
            prompt("desserts.guests","NUMBER","How many guests will have dessert?",
                    "About how many people will have dessert?"),
            prompt("desserts.items","MULTI","Which desserts would you enjoy?",
                    "What would you like to serve for dessert?"),
            prompt("printing_services.quantity","NUMBER","How many copies are required?",
                    "How many copies do you need? A rough number is fine."),
            prompt("firecracker_services.venue","SINGLE","Has the venue approved a professional display?",
                    "Has the venue approved a professional fireworks display?"),
            prompt("firecracker_services.restrictions","TEXT","Which venue restrictions should the provider know about?",
                    "Any venue rules for fireworks, such as a time or noise limit?"));

    static String upgrade(String id,String definition,int version){
        var json=JsonMapper.shared();
        if(!(json.readTree(definition) instanceof ObjectNode form)
                || !id.equals(form.path("id").asString("")))return null;
        boolean changed=false;
        for(var question:form.path("questions")){
            if(!(question instanceof ObjectNode q))continue;
            String key=id+"."+q.path("key").asString("");
            Prompt prompt=PROMPTS.get(key);
            if(prompt==null || !prompt.type().equals(q.path("type").asString(""))
                    || !prompt.original().equals(q.path("label").asString("")))continue;
            if(OPTIONAL_ESTIMATES.contains(key)){
                if(!q.path("priced").asBoolean(false))continue;
                q.put("required",false);
            }
            q.put("label",prompt.updated());
            changed=true;
        }
        if(!changed)return null;
        form.put("version",version+1);
        return json.writeValueAsString(form);
    }

    @Override public void execute(Database database) throws CustomChangeException {
        var connection=((JdbcConnection)database.getConnection()).getWrappedConnection();
        try(var select=connection.prepareStatement("SELECT id, definition, version FROM planner_questionnaires FOR UPDATE");
            var update=connection.prepareStatement("""
                    UPDATE planner_questionnaires SET definition=?, version=version+1 WHERE id=? AND version=?
                    """);
            var rows=select.executeQuery()){
            while(rows.next()){
                String id=rows.getString("id");
                int version=rows.getInt("version");
                String next=upgrade(id,rows.getString("definition"),version);
                if(next==null)continue;
                update.setString(1,next);
                update.setString(2,id);
                update.setInt(3,version);
                if(update.executeUpdate()!=1)throw new CustomChangeException("Questionnaire changed during migration: "+id);
            }
        }catch(SQLException | RuntimeException failure){
            throw new CustomChangeException("Could not simplify planner questions",failure);
        }
    }

    @Override public String getConfirmationMessage(){return "Updated default planner questions";}
    @Override public ValidationErrors validate(Database database){return new ValidationErrors();}
    @Override public void setUp(){}
    @Override public void setFileOpener(ResourceAccessor resources){}
}
