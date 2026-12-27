package com.janmeterai.service.mangalora_services.migration;

import java.sql.SQLException;
import java.util.Locale;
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

/** Permit combinations of compatible choices while retaining the original answer values for saved plans. */
public final class PlannerMultipleChoices implements CustomTaskChange {
    private record Change(String key,boolean priced,String previous,String updated,Set<String> choices) {}

    private static final Change STYLE=new Change("style",false,
            "What style would you like for your event?","Which styles do you like for your event?",
            Set.of("Simple","Traditional","Contemporary","Premium","No preference"));
    private static final Map<String,Change> CHANGES=Map.ofEntries(
            Map.entry("wedding",STYLE),Map.entry("anniversary",STYLE),Map.entry("custom",STYLE),
            Map.entry("corporate",new Change("event",false,"What kind of work event are you planning?",
                    "What will your work event include?",
                    Set.of("Conference","Team gathering","Awards","Training","Product launch"))),
            Map.entry("naming_ceremony",new Change("ceremony",false,"How would you like to celebrate the naming ceremony?",
                    "What would you like to include in the naming ceremony?",
                    Set.of("Traditional","Modern","Family gathering"))),
            Map.entry("reception",new Change("format",false,"What kind of reception would you like?",
                    "What would you like to include in the reception?",
                    Set.of("Stage greetings","Cocktail reception","Seated dinner","Informal gathering"))),
            Map.entry("hall",new Change("setting",true,"Would you like an indoor space, an outdoor space or both?",
                    "Which spaces would you like at the venue?",
                    Set.of("Indoor","Outdoor","Indoor + outdoor","No preference"))),
            Map.entry("photographer",new Change("delivery",false,"Would you like digital photos, a printed album or both?",
                    "What would you like to receive?",Set.of("Digital gallery","Printed album","Both"))),
            Map.entry("caterers",new Change("food",true,"What kind of food should the caterer serve?",
                    "Which food options should be available to your guests?",
                    Set.of("Vegetarian","Non-vegetarian","Jain","No preference"))),
            Map.entry("tent",new Change("type",false,"What kind of tent or cover would you like?",
                    "Which tents or covered areas would you like?",
                    Set.of("Tent","Mandap","Covered dining","Open canopy"))),
            Map.entry("makeup_artist",new Change("style",false,"What kind of makeup would you like?",
                    "Which makeup styles do you like?",Set.of("Natural","Traditional","Glam","No preference"))));
    private static final Set<String> SERVICES=Set.of("hall","photographer","caterers","tent","makeup_artist");

    static String upgrade(String id,String definition,int version){
        Change change=CHANGES.get(id);
        if(change==null)return null;
        var json=JsonMapper.shared();
        if(!(json.readTree(definition) instanceof ObjectNode form) || !id.equals(form.path("id").asString("")))return null;
        boolean service=SERVICES.contains(id);
        if(!(service?"SERVICE":"FUNCTION").equals(form.path("kind").asString("")))return null;
        if(service && !id.toUpperCase(Locale.ROOT).equals(form.path("services").path(0).asString("")))return null;

        for(var node:form.path("questions")){
            if(!(node instanceof ObjectNode q) || !change.key().equals(q.path("key").asString(""))
                    || !"SINGLE".equals(q.path("type").asString(""))
                    || change.priced()!=q.path("priced").asBoolean(false))continue;
            // Unpriced questions are editable. A reused key with a different label and unrelated
            // choices may be an entirely new question created by an administrator.
            boolean original=change.previous().equals(q.path("label").asString(""));
            if(!original && !change.priced()){
                int matching=0;
                for(var option:q.path("options"))if(change.choices().contains(option.asString("")))matching++;
                if(matching<2)continue;
            }
            q.put("type","MULTI");
            if(original)q.put("label",change.updated());
            form.put("version",version+1);
            return json.writeValueAsString(form);
        }
        return null;
    }

    @Override public void execute(Database database) throws CustomChangeException {
        var connection=((JdbcConnection)database.getConnection()).getWrappedConnection();
        try(var select=connection.prepareStatement("SELECT definition, version FROM planner_questionnaires WHERE id=? FOR UPDATE");
            var update=connection.prepareStatement("""
                    UPDATE planner_questionnaires SET definition=?, version=version+1 WHERE id=? AND version=?
                    """)){
            for(String id:CHANGES.keySet()){
                select.setString(1,id);
                try(var row=select.executeQuery()){
                    if(!row.next())continue;
                    int version=row.getInt("version");
                    String next=upgrade(id,row.getString("definition"),version);
                    if(next==null)continue;
                    update.setString(1,next);
                    update.setString(2,id);
                    update.setInt(3,version);
                    if(update.executeUpdate()!=1)throw new CustomChangeException("Questionnaire changed during migration: "+id);
                }
            }
        }catch(SQLException | RuntimeException failure){
            throw new CustomChangeException("Could not upgrade multiple-choice planner questions",failure);
        }
    }

    @Override public String getConfirmationMessage(){return "Updated multiple-choice planner questions";}
    @Override public ValidationErrors validate(Database database){return new ValidationErrors();}
    @Override public void setUp(){}
    @Override public void setFileOpener(ResourceAccessor resources){}
}
