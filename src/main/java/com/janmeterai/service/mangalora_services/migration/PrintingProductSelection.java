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

/** Allow more than one printed product without replacing the shop's existing questionnaire. */
public final class PrintingProductSelection implements CustomTaskChange {
    @Override public void execute(Database database) throws CustomChangeException {
        var connection=((JdbcConnection)database.getConnection()).getWrappedConnection();
        try(var select=connection.prepareStatement(
                    "SELECT definition, version FROM planner_questionnaires WHERE id='printing_services' FOR UPDATE");
            var row=select.executeQuery()){
            if(!row.next())return;
            int version=row.getInt("version");
            String next=upgrade(row.getString("definition"),version);
            if(next==null)return;
            try(var update=connection.prepareStatement("""
                    UPDATE planner_questionnaires SET definition=?, version=version+1
                    WHERE id='printing_services' AND version=?
                    """)){
                update.setString(1,next);
                update.setInt(2,version);
                if(update.executeUpdate()!=1)throw new CustomChangeException("Printing questionnaire changed during migration");
            }
        }catch(SQLException | RuntimeException failure){
            throw new CustomChangeException("Could not upgrade the printing questionnaire",failure);
        }
    }

    static String upgrade(String definition,int version){
        var json=JsonMapper.shared();
        var form=(ObjectNode)json.readTree(definition);
        if(!"printing_services".equals(form.path("id").asString("")) ||
                !"SERVICE".equals(form.path("kind").asString("")) ||
                !"PRINTING_SERVICES".equals(form.path("services").path(0).asString("")))return null;
        for(var node:form.path("questions")){
            if(node instanceof ObjectNode q && q.path("priced").asBoolean(false)
                    && "product".equals(q.path("key").asString("")) && "SINGLE".equals(q.path("type").asString(""))){
                q.put("type","MULTI");
                form.put("version",version+1);
                return json.writeValueAsString(form);
            }
        }
        return null;
    }

    @Override public String getConfirmationMessage(){return "Updated printing product selection";}
    @Override public ValidationErrors validate(Database database){return new ValidationErrors();}
    @Override public void setUp(){}
    @Override public void setFileOpener(ResourceAccessor resources){}
}
