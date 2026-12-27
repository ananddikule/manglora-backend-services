package com.janmeterai.service.mangalora_services.migration;

import java.sql.SQLException;
import liquibase.change.custom.CustomTaskChange;
import liquibase.database.Database;
import liquibase.database.jvm.JdbcConnection;
import liquibase.exception.CustomChangeException;
import liquibase.exception.ValidationErrors;
import liquibase.resource.ResourceAccessor;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/** Replace the old priced item count with one package choice, preserving other florist prompts. */
public final class FloristPackages implements CustomTaskChange {
    @Override public void execute(Database database) throws CustomChangeException {
        var connection=((JdbcConnection)database.getConnection()).getWrappedConnection();
        try(var select=connection.prepareStatement(
                "SELECT definition, version FROM planner_questionnaires WHERE id='florists' FOR UPDATE");
            var row=select.executeQuery()){
            if(!row.next())return;
            int version=row.getInt("version");
            String next=upgrade(row.getString("definition"),version);
            if(next==null)return;
            try(var update=connection.prepareStatement("""
                    UPDATE planner_questionnaires SET definition=?, version=version+1
                    WHERE id='florists' AND version=?
                    """)){
                update.setString(1,next);
                update.setInt(2,version);
                if(update.executeUpdate()!=1)throw new CustomChangeException("Florist questionnaire changed during migration");
            }
        }catch(SQLException | RuntimeException failure){
            throw new CustomChangeException("Could not upgrade the florist questionnaire",failure);
        }
    }

    static String upgrade(String definition,int version){
        var json=JsonMapper.shared();
        if(!(json.readTree(definition) instanceof ObjectNode form)
                || !"SERVICE".equals(form.path("kind").asString(""))
                || !"FLORISTS".equals(form.path("services").path(0).asString(""))
                || !(form.path("questions") instanceof ArrayNode questions))return null;
        ObjectNode count=null;
        for(var question:questions){
            if(!(question instanceof ObjectNode q))continue;
            String key=q.path("key").asString("");
            if("extras".equals(key))return null;
            if("quantity".equals(key) && "NUMBER".equals(q.path("type").asString(""))
                    && q.path("priced").asBoolean(false))count=q;
        }
        if(count==null)return null;
        count.put("key","extras").put("type","SINGLE").put("required",false)
                .put("label","Would you like extra flower sets or just the flowers included in the package?")
                .putArray("options").add("Use package flowers").add("Add extra flower sets");
        form.put("version",version+1);
        return json.writeValueAsString(form);
    }

    @Override public String getConfirmationMessage(){return "Replaced the florist item count with a package choice";}
    @Override public ValidationErrors validate(Database database){return new ValidationErrors();}
    @Override public void setUp(){}
    @Override public void setFileOpener(ResourceAccessor resources){}
}
