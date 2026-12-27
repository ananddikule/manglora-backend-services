package com.janmeterai.service.mangalora_services.migration;

import java.sql.SQLException;
import liquibase.change.custom.CustomTaskChange;
import liquibase.database.Database;
import liquibase.database.jvm.JdbcConnection;
import liquibase.exception.CustomChangeException;
import liquibase.exception.ValidationErrors;
import liquibase.resource.ResourceAccessor;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/** Change 069. Patch the saved JSON by question key, preserving admin changes and question order. */
public final class AnchorEventSelection implements CustomTaskChange {
    @Override public void execute(Database database) throws CustomChangeException {
        var connection=((JdbcConnection)database.getConnection()).getWrappedConnection();
        try(var select=connection.prepareStatement(
                    "SELECT definition, version FROM planner_questionnaires WHERE id='event_anchors' FOR UPDATE");
            var row=select.executeQuery()){
            if(!row.next())return;
            int version=row.getInt("version");
            String next=upgrade(row.getString("definition"),version);
            if(next==null)return;
            try(var update=connection.prepareStatement("""
                    UPDATE planner_questionnaires SET definition=?, version=version+1
                    WHERE id='event_anchors' AND version=?
                    """)){
                update.setString(1,next);
                update.setInt(2,version);
                if(update.executeUpdate()!=1)throw new CustomChangeException("Anchor questionnaire changed during migration");
            }
        }catch(SQLException | RuntimeException failure){
            throw new CustomChangeException("Could not upgrade the anchor questionnaire",failure);
        }
    }

    static String upgrade(String definition,int version){
        var json=JsonMapper.shared();
        var form=(ObjectNode)json.readTree(definition);
        if(!"SERVICE".equals(form.path("kind").asString("")) ||
                !"EVENT_ANCHORS".equals(form.path("services").path(0).asString("")))return null;
        boolean changed=false;
        for(var node:form.path("questions")){
            if(!(node instanceof ObjectNode q) || !q.path("priced").asBoolean(false))continue;
            String key=q.path("key").asString("");
            String label=q.path("label").asString("");
            if("event".equals(key) && "SINGLE".equals(q.path("type").asString(""))){
                q.put("type","MULTI");
                if("Which function needs an anchor?".equals(label))
                    q.put("label","Which events need an anchor?");
                changed=true;
            }
            if("hours".equals(key) && "How many hours should the anchor host?".equals(label))
                q.put("label","How many hours should the anchor host each event?");
        }
        if(!changed)return null;
        form.put("version",version+1);
        return json.writeValueAsString(form);
    }

    @Override public String getConfirmationMessage(){return "Updated anchor event selection";}
    @Override public ValidationErrors validate(Database database){return new ValidationErrors();}
    @Override public void setUp(){}
    @Override public void setFileOpener(ResourceAccessor resources){}
}
