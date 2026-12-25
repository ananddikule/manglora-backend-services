package com.janmeterai.service.mangalora_services;

import java.util.*;
import java.time.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.hamcrest.Matchers.*;

@SpringBootTest
@Transactional
class DashboardTests {
    @Autowired WebApplicationContext context;
    @Autowired ObjectMapper json;

    @Test void summaryAndBookingLifecycle() throws Exception {
        var api=MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        var admin=user("staff").roles("ADMIN");
        var owner=user("owner").roles("SUPER_ADMIN");
        String path="/api/dashboard",list=path+"/bookings";
        api.perform(get(path)).andExpect(status().isUnauthorized());
        api.perform(get(path).with(user("client").roles("APP_USER"))).andExpect(status().isForbidden());
        UUID id=UUID.randomUUID();
        var day=LocalDate.now(ZoneId.of("Asia/Kolkata"));
        var body=json.writeValueAsString(Map.of("id",id,"day",day,"event","Reception","client","Test client","service","HALL","status","PENDING"));
        api.perform(post(list).with(admin).contentType("application/json").content(body)).andExpect(status().isCreated());
        api.perform(post(list).with(admin).contentType("application/json").content(body)).andExpect(status().isConflict());
        api.perform(post(list).with(admin).contentType("application/json").content(body.replace("HALL","UNKNOWN"))).andExpect(status().isBadRequest());
        var url=list+"/"+id+"/status";
        var change=json.writeValueAsString(Map.of("expected","PENDING","status","CONFIRMED"));
        api.perform(put(url).with(admin).contentType("application/json").content(change)).andExpect(status().isForbidden());
        api.perform(put(url).with(owner).contentType("application/json").content(change)).andExpect(status().isOk());
        api.perform(put(url).with(owner).contentType("application/json").content(change)).andExpect(status().isConflict());
        api.perform(get(path).with(admin)).andExpect(status().isOk())
            .andExpect(jsonPath("$.profiles.*",hasSize(18))).andExpect(jsonPath("$.totals.demos",greaterThan(0)))
            .andExpect(jsonPath("$.totals.TODAY").value(1)).andExpect(jsonPath("$.totals.WEEK").value(1))
            .andExpect(jsonPath("$.bookings.HALL").value(1)).andExpect(jsonPath("$.upcoming[0].id").value(id.toString()));
        for(String filter:List.of("TODAY","WEEK","ALL","HALL","CONFIRMED","UPCOMING"))
            api.perform(get(list).param("filter",filter).with(admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.rows",hasSize(1))).andExpect(jsonPath("$.more").value(false));
        api.perform(get(list).param("filter","UNKNOWN").with(admin)).andExpect(status().isBadRequest());
        api.perform(put(url).with(owner).contentType("application/json").content(json.writeValueAsString(
            Map.of("expected","CONFIRMED","status","COMPLETED")))).andExpect(status().isOk());
        api.perform(get(path).with(owner)).andExpect(jsonPath("$.totals.COMPLETED").value(1))
            .andExpect(jsonPath("$.upcoming").isEmpty());
    }
}
