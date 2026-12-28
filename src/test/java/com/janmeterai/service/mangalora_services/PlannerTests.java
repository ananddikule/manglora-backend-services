package com.janmeterai.service.mangalora_services;

import com.janmeterai.service.mangalora_services.controller.CartController;
import com.janmeterai.service.mangalora_services.repository.UserRepository;
import com.janmeterai.service.mangalora_services.serviceimpl.*;
import com.janmeterai.service.mangalora_services.serviceimpl.PlanOptimizer.*;
import com.janmeterai.service.shared.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@Transactional
class PlannerTests {
    @Autowired WebApplicationContext context;
    @Autowired UserRepository users;
    @Autowired ObjectMapper json;
    @Autowired Questionnaires forms;

    private MockMvc api;
    private RequestPostProcessor first,other;
    private static final String ROOT="/api/planner",FORMS=ROOT+"/questionnaires",PLANS=ROOT+"/plans";
    private static final String FORM="""
        {"id":"testparty","kind":"FUNCTION","name":"Test party","version":0,"active":false,"services":["HALL"],
        "questions":[{"key":"setup","type":"SINGLE","label":"Setup","options":["Classic","Modern"],"required":false}]}
        """;

    private RequestPostProcessor client(String name,String mobile){
        var user=users.saveAndFlush(new UserEntity(name,name,name+"@example.invalid",mobile,"unused",UserRole.APP_USER));
        return authentication(UsernamePasswordAuthenticationToken.authenticated(user,null,List.of(new SimpleGrantedAuthority("ROLE_APP_USER"))));
    }
    @BeforeEach void setup(){
        api=MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        first=client("planneruno","0000030410");
        other=client("plannerdos","0000030411");
    }

    private Request wedding(){
        return new Request("wedding","Sam's wedding","Omerga","MH",LocalDate.of(2038,6,20),200,new BigDecimal("200000"),
                List.of("HALL","CATERERS","PHOTOGRAPHER","DECORATORS","MEHENDI","MAKEUP_ARTIST"),
                Map.of("caterers.food",List.of("Vegetarian"),"caterers.meals",List.of("Lunch"),
                        "wedding.priority",List.of("Food")),"Prioritise lunch");
    }
    @Test void customerCatalogScopesEveryOccasionAndKeepsStandaloneAnchorChoices()throws Exception{
        var response=api.perform(get(FORMS).with(first)).andExpect(status().isOk()).andReturn();
        var rows=json.readTree(response.getResponse().getContentAsByteArray());
        int functions=0;
        boolean corporate=false,custom=false;
        for(var row:rows){
            String id=row.path("id").asString("");
            assertFalse(id.isEmpty());
            var scope=row.path("scope");
            if(id.equals("event_anchors")){
                assertEquals("MULTI",row.path("questions").get(0).path("type").asString());
                assertTrue(row.path("questions").get(0).path("options").size()>10);
            }
            if(!row.path("kind").asString().equals("FUNCTION"))continue;
            functions++;
            var services=scope.path("services");
            assertTrue(services.size()>0,id);
            for(var linked:row.path("services"))assertTrue(services.toString().contains(linked.toString()),id);
            var anchor=scope.path("options").path("event_anchors.event");
            assertTrue(anchor.size()>0,id);
            if(!id.equals("wedding"))assertFalse(anchor.toString().contains("Wedding"),id);
            if(id.equals("corporate")){
                corporate=true;
                var aliases=json.treeToValue(scope,PlannerScope.class).aliases();
                assertTrue(aliases.containsAll(List.of("Corporate","Corporate Event","Office Party","कॉर्पोरेट इव्हेंट")));
                var subtypes=new ArrayList<String>();
                for(var question:row.path("questions"))if("event".equals(question.path("key").asString()))
                    for(var value:question.path("options"))subtypes.add(value.asString());
                assertTrue(subtypes.containsAll(List.of("Conference","Team gathering","Awards","Training","Product launch")));
                assertTrue(aliases.containsAll(subtypes));
                assertEquals("[\"Corporate Event\",\"Award Ceremony\",\"Product Launch\"]",anchor.toString());
            }
            if(id.equals("custom")){
                custom=true;
                assertEquals("[\"Other Events\"]",anchor.toString());
            }
            if(id.equals("birthday")){
                assertEquals("[\"Birthday Party\"]",anchor.toString());
                assertFalse(services.toString().contains("BRIDAL_SERVICES"));
                assertFalse(services.toString().contains("MEHENDI"));
                assertFalse(scope.path("options").path("decorators.areas").toString().contains("Mandap"));
                assertTrue(scope.path("hidden").toString().contains("decorators.theme"));
            }
        }
        assertTrue(functions>=14);
        assertTrue(corporate && custom);
        api.perform(get(FORMS).with(user("admin").roles("ADMIN"))).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].scope").doesNotExist());
    }

    private EventPlans.Recommendations compare(Request request)throws Exception{
        var generated=api.perform(post(ROOT+"/generate").with(first).contentType("application/json")
                .content(json.writeValueAsString(request))).andExpect(status().isOk()).andReturn();
        return json.readValue(generated.getResponse().getContentAsByteArray(),EventPlans.Recommendations.class);
    }

    private Request snacks(String occasion,List<String> diets,List<String> meals,int budget){
        return new Request(occasion,"Family gathering","Omerga","MH",LocalDate.of(2038,6,20),100,
                BigDecimal.valueOf(budget),List.of("CATERERS"),
                Map.of("caterers.food",diets,"caterers.meals",meals),"");
    }

    @Test void snackPlatesArePricedPerGuestAndKeepTheirDishesThroughCart()throws Exception{
        var request=snacks("caterers",List.of("Vegetarian"),List.of("Snacks"),6000);
        var result=compare(request);
        assertFalse(result.options().isEmpty(),result.message());
        var choice=result.options().get(0);
        assertEquals(1,choice.items().size());
        var plate=choice.items().get(0);
        assertEquals("Plate packages",plate.group());
        assertTrue(plate.label().startsWith("Snacks · "));
        assertEquals("Samosa · Tea",plate.details().get("Dishes"));
        assertEquals(100,plate.quantity().intValueExact());
        assertEquals("plates",plate.unit());
        assertEquals(6000,choice.total().intValueExact());
        assertEquals(choice,compare(snacks("caterers",List.of("Vegetarian"),List.of("Snacks"),5999)).options().get(0));
        api.perform(post(PLANS).with(first).contentType("application/json")
                .content(json.writeValueAsString(new EventPlans.Selection(request,choice,true))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.inCart").value(true))
                .andExpect(jsonPath("$.option.items[0].details.Dishes").value("Samosa · Tea"));
    }

    @Test void snacksCanAccompanyOtherMealsAndRespectDietSelections()throws Exception{
        var party=compare(snacks("birthday",List.of("Vegetarian"),List.of("Lunch","Snacks","Dinner"),100000));
        assertFalse(party.options().isEmpty(),party.message());
        for(var option:party.options()){
            assertEquals(List.of("Lunch","Snacks","Dinner"),option.items().stream()
                    .map(line->line.label().split(" · ")[0]).toList());
        }
        for(var diets:List.of(List.of("Jain"),List.of("Non-vegetarian"),List.of("Vegetarian","Non-vegetarian"))){
            var menus=compare(snacks("caterers",diets,List.of("Snacks"),25000));
            assertFalse(menus.options().isEmpty(),menus.message());
            for(var option:menus.options()){
                var plate=option.items().get(0);
                assertTrue(plate.details().get("Dishes").contains(diets.contains("Jain")?"Jain":"Chicken Tikka"));
                assertEquals(100,plate.quantity().intValueExact());
            }
        }
    }

    private Request flowers(String occasion,String preference,int budget){
        return new Request(occasion,"Flowers","Omerga","MH",LocalDate.of(2038,6,20),200,BigDecimal.valueOf(budget),
                List.of("FLORISTS"),preference.isEmpty()?Map.of():Map.of("florists.extras",List.of(preference)),"");
    }

    @Test void floristPackageAndExplicitExtraUseRealCataloguePricesThroughCart()throws Exception{
        var form=forms.list(true).stream().filter(f->f.id().equals("florists")).findFirst().orElseThrow();
        var question=form.questions().get(0);
        assertEquals("extras",question.key());
        assertTrue(question.priced());
        assertEquals(List.of("Use package flowers","Add extra flower sets"),question.options());
        assertTrue(form.questions().stream().noneMatch(q->q.key().equals("quantity")));
        var included=compare(flowers("wedding","Use package flowers",1900));
        assertEquals(included.options(),compare(flowers("wedding","",1900)).options());
        var line=included.options().get(0).items().get(0);
        assertEquals("Packages",line.group());
        assertEquals("p0",line.itemId());
        assertEquals(BigDecimal.ONE,line.quantity());
        assertTrue(line.label().contains("0.5 kg"));
        assertEquals(0,new BigDecimal("1900").compareTo(line.amount()));
        var extra=flowers("wedding","Add extra flower sets",4300);
        var option=compare(extra).options().get(0);
        assertEquals(2,option.items().size());
        assertEquals(line,option.items().get(0));
        assertEquals("entranceSet",option.items().get(1).itemId());
        assertEquals("set",option.items().get(1).unit());
        assertEquals(0,new BigDecimal("2400").compareTo(option.items().get(1).amount()));
        assertEquals(0,new BigDecimal("4300").compareTo(option.total()));
        assertEquals(option,compare(flowers("wedding","Add extra flower sets",4299)).options().get(0));
        api.perform(post(PLANS).with(first).contentType("application/json")
                .content(json.writeValueAsString(new EventPlans.Selection(extra,option,true))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.option.items.length()").value(2))
                .andExpect(jsonPath("$.inCart").value(true));
        api.perform(post(PLANS).with(first).contentType("application/json")
                .content(json.writeValueAsString(new EventPlans.Selection(flowers("wedding","Use package flowers",5000),option,true))))
                .andExpect(status().isConflict());
    }

    @Test void birthdayUsesReadyDecorationSetsAndNeverWeddingJewellery()throws Exception{
        var single=compare(flowers("birthday","Use package flowers",10000));
        var extra=compare(flowers("birthday","Add extra flower sets",10000));
        assertFalse(single.options().isEmpty());
        assertFalse(extra.options().isEmpty());
        for(Option offer:single.options()){
            assertEquals(1,offer.items().size());
            assertEquals("entranceSet",offer.items().get(0).itemId());
            assertEquals(BigDecimal.ONE,offer.items().get(0).quantity());
        }
        assertEquals(BigDecimal.valueOf(2),extra.options().get(0).items().get(0).quantity());
        assertEquals(0,new BigDecimal("4800").compareTo(extra.options().get(0).total()));
    }

    @Test void mixedVenueAndMenuAndOptionalPreferencesSurviveTheCart()throws Exception{
        var answers=Map.of("wedding.style",List.of("Traditional","Contemporary"),
                "hall.setting",List.of("Indoor","Outdoor"),
                "caterers.food",List.of("Vegetarian","Non-vegetarian"),
                "caterers.meals",List.of("Dinner"),
                "photographer.delivery",List.of("Digital gallery","Printed album"));
        var request=new Request("wedding","Wedding","Omerga","MH",LocalDate.of(2038,6,20),200,
                new BigDecimal("500000"),List.of("HALL","CATERERS","PHOTOGRAPHER"),answers,"");
        var plans=compare(request);
        assertFalse(plans.options().isEmpty(),plans.message());
        var choice=plans.options().get(0);
        assertEquals(3,choice.items().size());
        assertEquals(200,choice.items().get(1).quantity().intValueExact());
        var venue=choice.items().get(0).details();
        assertTrue(venue.get("Spaces").contains("Indoor"));
        assertTrue(venue.get("Spaces").contains("Outdoor"));
        assertTrue(venue.containsKey("Included fees"));
        var menu=choice.items().get(1).details();
        assertTrue(menu.containsKey("Menu choices") || menu.containsKey("Dishes"));
        assertFalse(choice.items().get(2).details().isEmpty());
        var result=api.perform(post(PLANS).with(first).contentType("application/json")
                .content(json.writeValueAsString(new EventPlans.Selection(request,choice,true))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.inCart").value(true))
                .andReturn().getResponse().getContentAsByteArray();
        assertEquals(answers,json.readValue(result,EventPlans.Plan.class).request().answers());
        assertEquals(choice.items(),json.readValue(result,EventPlans.Plan.class).option().items());
        var selection=(ObjectNode)json.valueToTree(new EventPlans.Selection(request,choice,true));
        var lines=selection.get("option").get("items");
        ((ObjectNode)lines.get(0).get("details")).put("Spaces","Forged inclusion");
        api.perform(post(PLANS).with(first).contentType("application/json").content(json.writeValueAsString(selection)))
                .andExpect(status().isConflict());
        // Older Android builds omit details. Reposting must reuse the same trusted quote.
        for(var line:lines)((ObjectNode)line).remove("details");
        api.perform(post(PLANS).with(first).contentType("application/json").content(json.writeValueAsString(selection)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(json.readTree(result).get("id").asString()))
                .andExpect(jsonPath("$.option.items[0].details.Spaces").value(venue.get("Spaces")));
        var invalid=(ObjectNode)json.valueToTree(request);
        ((ObjectNode)invalid.get("answers")).putArray("caterers.food").add("Jain").add("No preference");
        api.perform(post(ROOT+"/generate").with(first).contentType("application/json")
                .content(json.writeValueAsString(invalid))).andExpect(status().isBadRequest());
    }

    private Request printing(String occasion,Map<String,List<String>> answers){
        return new Request(occasion,"Party stationery","Omerga","MH",LocalDate.of(2038,6,20),200,
                new BigDecimal("5000"),List.of("PRINTING_SERVICES"),answers,"");
    }

    @Test void restoredPrintingFormServesAndPricesMultipleProductsInBothFlows()throws Exception{
        var db=context.getBean(org.springframework.jdbc.core.JdbcTemplate.class);
        var original=forms.list(true).stream().filter(f->f.id().equals("printing_services")).findFirst().orElseThrow();
        var stale=json.valueToTree(original);
        ((ObjectNode)stale.get("questions").get(0)).put("type","SINGLE");
        db.update("UPDATE planner_questionnaires SET definition=? WHERE id='printing_services'",json.writeValueAsString(stale));
        var catalogue=api.perform(get(FORMS).with(first)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
        var form=json.readTree(catalogue).valueStream().filter(f->"printing_services".equals(f.path("id").asString()))
                .findFirst().orElseThrow();
        assertEquals("MULTI",form.get("questions").get(0).path("type").asString());
        var products=List.of("Invitation Cards","Welcome Boards");
        for(String id:List.of("printing_services","wedding")){
            var request=printing(id,Map.of("printing_services.product",products,
                    "printing_services.quantity.Invitation Cards",List.of("100"),
                    "printing_services.quantity.Welcome Boards",List.of("2")));
            var choice=compare(request).options().get(0);
            assertEquals(products,choice.items().stream().map(Line::itemId).toList());
            assertEquals(List.of(100,2),choice.items().stream().map(line->line.quantity().intValueExact()).toList());
        }
        assertEquals(original.version()+1,forms.update(original.id(),original).version());
    }

    @Test void printingSelectionsKeepTheirOwnCountsAndStayTogetherInTheCart()throws Exception{
        var products=List.of("Invitation Cards","Digital Invitations","Welcome Boards");
        var answers=Map.of("printing_services.product",products,
                "printing_services.quantity.Invitation Cards",List.of("150"),
                "printing_services.quantity.Digital Invitations",List.of("2"));
        for(String occasion:List.of("printing_services","wedding")){
            var request=printing(occasion,answers);
            var results=compare(request);
            assertFalse(results.options().isEmpty(),results.message());
            for(var option:results.options()){
                assertEquals(products,option.items().stream().map(Line::itemId).toList());
                assertEquals(List.of(150,2,1),option.items().stream().map(line->line.quantity().intValueExact()).toList());
            }
            var choice=results.options().get(0);
            assertEquals(2900,choice.total().intValueExact());
            var response=api.perform(post(PLANS).with(first).contentType("application/json")
                    .content(json.writeValueAsString(new EventPlans.Selection(request,choice,true))))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.inCart").value(true))
                    .andReturn().getResponse().getContentAsByteArray();
            var stored=json.readValue(response,EventPlans.Plan.class);
            assertEquals(answers,stored.request().answers());
            assertEquals(choice.items(),stored.option().items());
        }
        var single=compare(printing("printing_services",Map.of("printing_services.product",List.of("Invitation Cards"),
                "printing_services.quantity",List.of("150"))));
        assertEquals(150,single.options().get(0).items().get(0).quantity().intValueExact());
    }

    @Test void printingRejectsSharedUnselectedAndInvalidCounts()throws Exception{
        for(String key:List.of("printing_services.quantity","printing_services.quantity.Welcome Boards",
                "printing_services.quantity.Invitation Cards")){
            var request=printing("printing_services",Map.of("printing_services.product",List.of("Invitation Cards","Banners"),
                    key,List.of(key.endsWith("Invitation Cards")?"0":"100")));
            api.perform(post(ROOT+"/generate").with(first).contentType("application/json")
                    .content(json.writeValueAsString(request))).andExpect(status().isBadRequest());
        }
    }

    @Test void customersCanCompareWithoutKnowingSupplierUnits()throws Exception{
        LocalDate date=LocalDate.of(2038,6,20);
        var transport=compare(new Request("transportation","Ride","Omerga","MH",date,4,new BigDecimal("50000"),
                List.of("TRANSPORTATION"),Map.of("transportation.passengers",List.of("4")),""));
        assertFalse(transport.options().isEmpty());
        assertTrue(transport.options().stream().allMatch(o->o.items().get(0).group().equals("Packages")));
        var printing=compare(new Request("printing_services","Party","Omerga","MH",date,200,new BigDecimal("10000"),
                List.of("PRINTING_SERVICES"),Map.of("printing_services.product",List.of("Digital Invitations")),""));
        assertEquals(BigDecimal.ONE,printing.options().get(0).items().get(0).quantity());
        var cakes=compare(new Request("cakes","Birthday cake","Omerga","MH",date,20,new BigDecimal("5000"),
                List.of("CAKES"),Map.of(),""));
        assertTrue(cakes.options().stream().anyMatch(o->o.items().get(0).label().contains("serves about")));
    }

    private Request customAnchor(String eventName){
        return new Request("custom","My plan","Omerga","MH",LocalDate.of(2038,6,20),100,
                new BigDecimal("50000"),List.of("EVENT_ANCHORS"),Map.of(
                        "event_anchors.event",List.of("Other Events"),"event_anchors.hours",List.of("2")),"",null,eventName);
    }

    private String inventoryBody(Request request){
        return json.writeValueAsString(Map.of("eventName",request.eventName(),"city",request.city(),
                "state",request.state(),"date",request.date(),"guests",request.guests()));
    }

    @Test void customEventUsesTheNamedAnchorRateThroughSaveReloadAndCart()throws Exception{
        var request=customAnchor("College Festival");
        var inventory=api.perform(post(ROOT+"/inventory").with(first).contentType("application/json")
                .content(inventoryBody(request))).andExpect(status().isOk()).andReturn().getResponse();
        var coverage=json.readTree(inventory.getContentAsByteArray());
        assertTrue(coverage.path("services").toString().contains("\"EVENT_ANCHORS\""));

        var generated=api.perform(post(ROOT+"/generate").with(first).contentType("application/json")
                .content(json.writeValueAsString(request))).andExpect(status().isOk())
                .andExpect(jsonPath("$.options[0].items.length()").value(1))
                .andExpect(jsonPath("$.options[0].items[0].itemId").value("College Festival"))
                .andExpect(jsonPath("$.options[0].items[0].service").value("EVENT_ANCHORS"))
                .andReturn().getResponse().getContentAsByteArray();
        var option=json.readValue(generated,EventPlans.Recommendations.class).options().get(0);
        // The Omerga fixture lists College Festival at ₹1,850 per hour and Other Events at ₹2,350.
        assertEquals(0,new BigDecimal("3700").compareTo(option.total()));
        var saved=api.perform(post(PLANS).with(first).contentType("application/json")
                .content(json.writeValueAsString(new EventPlans.Selection(request,option,false))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.saved").value(true))
                .andReturn().getResponse().getContentAsByteArray();
        String id=json.readTree(saved).path("id").asString();
        api.perform(get(PLANS).with(first)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].request.questionnaireId").value("custom"))
                .andExpect(jsonPath("$[0].request.name").value("My plan"))
                .andExpect(jsonPath("$[0].request.eventName").value("College Festival"));
        api.perform(put(PLANS+"/"+id).with(first).contentType("application/json")
                .content("{\"saved\":true,\"inCart\":true}")).andExpect(status().isOk());
        api.perform(get("/api/cart").header("X-Cart-Events","true").with(first)).andExpect(status().isOk())
                .andExpect(jsonPath("$.events[0].request.eventName").value("College Festival"))
                .andExpect(jsonPath("$.events[0].request.name").value("My plan"))
                .andExpect(jsonPath("$.events[0].option.items[0].itemId").value("College Festival"));
    }

    @Test void onlyCustomersCanCheckCustomInventoryAndOnlyCustomPlansCanSpecifyAnEventName()throws Exception{
        String body=inventoryBody(customAnchor("College Festival"));
        api.perform(post(ROOT+"/inventory").contentType("application/json").content(body))
                .andExpect(status().isUnauthorized());
        api.perform(post(ROOT+"/inventory").with(user("admin").roles("ADMIN")).contentType("application/json").content(body))
                .andExpect(status().isForbidden());
        for(String name:List.of("","   ","x".repeat(101),"bad\0title")){
            var bad=customAnchor(name);
            api.perform(post(ROOT+"/inventory").with(first).contentType("application/json").content(inventoryBody(bad)))
                    .andExpect(status().isBadRequest());
            api.perform(post(ROOT+"/generate").with(first).contentType("application/json").content(json.writeValueAsString(bad)))
                    .andExpect(status().isBadRequest());
        }
        var preset=json.valueToTree(wedding()).asObject().put("eventName","College Festival");
        api.perform(post(ROOT+"/generate").with(first).contentType("application/json").content(json.writeValueAsString(preset)))
                .andExpect(status().isBadRequest());
    }

    @Test void birthdayRejectsUnrelatedCategoriesQuestionsAndAnchorEvents()throws Exception{
        for(var bad:List.of(
            new Request("birthday","Party","Omerga","MH",LocalDate.of(2038,6,20),100,new BigDecimal("100000"),
                    List.of("BRIDAL_SERVICES"),Map.of(),""),
            new Request("birthday","Party","Omerga","MH",LocalDate.of(2038,6,20),100,new BigDecimal("100000"),
                    List.of("EVENT_ANCHORS"),Map.of("event_anchors.event",List.of("Birthday Party","Wedding")),""),
            new Request("birthday","Party","Omerga","MH",LocalDate.of(2038,6,20),100,new BigDecimal("100000"),
                    List.of("DECORATORS"),Map.of("decorators.areas",List.of("Mandap")),""),
            new Request("birthday","Party","Omerga","MH",LocalDate.of(2038,6,20),100,new BigDecimal("100000"),
                    List.of("DECORATORS"),Map.of("wedding.ceremonies",List.of("Reception")),""))){
            api.perform(post(ROOT+"/generate").with(first).contentType("application/json")
                    .content(json.writeValueAsString(bad))).andExpect(status().isBadRequest());
        }
    }

    @Test void plannerChecksOnlyPublishedCityCategoriesBeforeAskingMoreQuestions()throws Exception{
        var path=ROOT+"/coverage";
        api.perform(get(path).param("city","Omerga").with(user("admin").roles("ADMIN")))
                .andExpect(status().isForbidden());
        api.perform(get(path).param("city","  ").with(first)).andExpect(status().isBadRequest());
        api.perform(get(path).param("city","Omerga").param("state","Karnataka").with(first))
                .andExpect(status().isOk()).andExpect(jsonPath("$.services").isEmpty());
        api.perform(get(path).param("city","No Providers Here").with(first))
                .andExpect(status().isOk()).andExpect(jsonPath("$.services").isEmpty());
        var response=api.perform(get(path).param("city","उमरगा").param("state","MH").with(first))
                .andExpect(status().isOk()).andReturn().getResponse();
        var categories=json.readTree(response.getContentAsByteArray());
        assertEquals(1,categories.size());
        assertEquals(18,categories.path("services").size());
        assertTrue(categories.toString().contains("EVENT_ANCHORS"));
        assertTrue(categories.toString().contains("CAKES"));
    }

    @Test void chatIsCustomerOnlyAndUsableWhenTheModelIsOffline()throws Exception{
        String payload="""
                {"questionnaireId":"birthday","step":"guests","previous":"date","budget":0,
                 "guests":0,"services":["CAKES","DECORATORS"]}
                """;
        api.perform(post(ROOT+"/chat").with(user("staff").roles("ADMIN")).contentType("application/json").content(payload))
                .andExpect(status().isForbidden());
        api.perform(post(ROOT+"/chat").with(first).contentType("application/json").content(payload))
                .andExpect(status().isOk()).andExpect(jsonPath("$.aiUsed").value(false))
                .andExpect(jsonPath("$.prompt").value(""));
    }

    @Test void migrationAndAccessControl()throws Exception{
        assertTrue(forms.list(true).stream().filter(f->f.kind().equals("FUNCTION")).count()>=14);
        assertEquals(18,forms.list(true).stream().filter(f->f.kind().equals("SERVICE")).count());
        var admin=user("admin").roles("ADMIN");
        var root=user("root").roles("SUPER_ADMIN");
        api.perform(get(FORMS)).andExpect(status().isUnauthorized());
        api.perform(get(FORMS).with(user("provider").roles("SERVICE_PROVIDER"))).andExpect(status().isForbidden());
        api.perform(get(PLANS).with(admin)).andExpect(status().isForbidden());
        api.perform(post(FORMS).with(first).contentType("application/json").content(FORM)).andExpect(status().isForbidden());
        api.perform(post(FORMS).with(admin).contentType("application/json").content(FORM)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.version").value(1));
        api.perform(post(FORMS).with(admin).contentType("application/json").content(FORM)).andExpect(status().isConflict());
        api.perform(get(FORMS).with(first)).andExpect(jsonPath("$[?(@.id=='testparty')]").isEmpty());
        String changed=FORM.replace("\"version\":0","\"version\":1").replace("false","true");
        String path=FORMS+"/testparty";
        api.perform(put(path).with(admin).contentType("application/json").content(changed)).andExpect(status().isForbidden());
        api.perform(delete(path).with(admin).param("version","1")).andExpect(status().isForbidden());
        api.perform(put(path).with(root).contentType("application/json").content(changed)).andExpect(status().isOk());
        api.perform(put(path).with(root).contentType("application/json").content(changed)).andExpect(status().isConflict());
        api.perform(delete(path).with(root).param("version","2")).andExpect(status().isNoContent());
    }

    @Test void anchorMigrationAcceptsMultipleEventsAndKeepsLegacySingleSelections(){
        var form=forms.list(true).stream().filter(f->f.id().equals("event_anchors")).findFirst().orElseThrow();
        var events=form.questions().stream().filter(q->q.key().equals("event")).findFirst().orElseThrow();
        assertEquals("MULTI",events.type());
        assertEquals("Which events need an anchor?",events.label());
        assertTrue(form.questions().stream().anyMatch(q->q.key().equals("hours") && q.label().contains("each event")));
        assertEquals(2,form.version());
        // Updating with the published revision also verifies the database version column.
        assertEquals(3,forms.update(form.id(),form).version());
        for(var choices:List.of(List.of("Birthday Party"),List.of("Wedding","Reception"))){
            var request=new Request(form.id(),"Host","Omerga","MH",LocalDate.of(2038,6,20),200,
                    new BigDecimal("50000"),form.services(),Map.of("event_anchors.event",choices),"");
            assertDoesNotThrow(()->forms.validateRequest(request));
        }
    }

    @Test void rejectsHiddenAnswersMissingMealsAndModifiedPriceKeys()throws Exception{
        var root=user("root").roles("SUPER_ADMIN");
        var caterers=forms.list(true).stream().filter(f->f.id().equals("caterers")).findFirst().orElseThrow();
        String payload=json.writeValueAsString(caterers);
        api.perform(put(FORMS+"/caterers").with(root).contentType("application/json").content(payload.replace("Vegetarian","Fake")))
                .andExpect(status().isBadRequest());
        api.perform(put(FORMS+"/caterers").with(root).contentType("application/json").content(payload))
                .andExpect(status().isOk());
        String valid=json.writeValueAsString(wedding());
        for(String bad:List.of(valid.replace("Lunch","Fiction"),valid.replace("caterers.meals","cakes.weight"),
                valid.replace("wedding.priority","printing_services.product"),valid.replace("2038-06-20","2010-06-20"))){
            api.perform(post(ROOT+"/generate").with(first).contentType("application/json").content(bad)).andExpect(status().isBadRequest());
        }
        api.perform(post(ROOT+"/interpret").with(first).contentType("application/json")
                .content("{\"questionnaireId\":\"wedding\",\"description\":\"200 guests\"}"))
                .andExpect(status().isServiceUnavailable());
    }

    @Test void pinValidationAndStorageAreScopedToTheOwner()throws Exception{
        var original=wedding();
        var pin=new EventPin(17.84,76.62,"West entrance, Omerga");
        var request=new Request(original.questionnaireId(),original.name(),original.city(),original.state(),
                original.date(),original.guests(),original.budget(),original.services(),original.answers(),original.description(),pin);
        String body=json.writeValueAsString(request);
        for(String bad:List.of(body.replace("17.84","-91"),body.replace("76.62","181"),
                body.replace("17.84","null"),body.replace("76.62","null"),body.replace(pin.address()," "))){
            api.perform(post(ROOT+"/generate").with(first).contentType("application/json").content(bad))
                    .andExpect(status().isBadRequest());
        }
        var result=api.perform(post(ROOT+"/generate").with(first).contentType("application/json").content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.options[0].items[0].distanceMetres").isNumber())
                .andExpect(jsonPath("$.options[0].items[0].latitude").doesNotExist())
                .andExpect(jsonPath("$.options[1].title").value("Food priority"))
                .andReturn().getResponse().getContentAsByteArray();
        var option=json.readValue(result,EventPlans.Recommendations.class).options().get(0);
        String selection=json.writeValueAsString(new EventPlans.Selection(request,option,false));
        api.perform(post(PLANS).with(first).contentType("application/json").content(selection))
                .andExpect(status().isOk()).andExpect(jsonPath("$.request.eventPin.address").value(pin.address()));
        // The same pin and items with a different entrance label are distinct event plans.
        api.perform(post(PLANS).with(first).contentType("application/json").content(
                json.writeValueAsString(new EventPlans.Selection(request,option,true)).replace("West entrance","East entrance")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.saved").value(false));
        api.perform(get(PLANS).with(first)).andExpect(jsonPath("$.length()").value(2));
        api.perform(get("/api/cart").header("X-Cart-Events","true").with(first))
                .andExpect(jsonPath("$.events[0].request.eventPin.address").value("East entrance, Omerga"))
                .andExpect(jsonPath("$.events[0].request.eventPin.latitude").value(17.84))
                .andExpect(jsonPath("$.events[0].option.items[0].distanceMetres").value(option.items().get(0).distanceMetres()));
        api.perform(get("/api/cart").header("X-Cart-Events","true").with(other)).andExpect(jsonPath("$.events").isEmpty());
    }

    @Test void savedServiceCanBeRemovedButCannotBeCartedAfterWithdrawal()throws Exception{
        var request=new Request("hall","One hall","Omerga","MH",LocalDate.of(2038,6,20),200,new BigDecimal("200000"),
                List.of("HALL"),Map.of(),"");
        var bytes=api.perform(post(ROOT+"/generate").with(first).contentType("application/json")
                .content(json.writeValueAsString(request))).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        var offer=json.readValue(bytes,EventPlans.Recommendations.class).options().get(0);
        var saved=api.perform(post(PLANS).with(first).contentType("application/json")
                .content(json.writeValueAsString(new EventPlans.Selection(request,offer,false))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        String path=PLANS+"/"+json.readTree(saved).get("id").asString();
        var form=forms.list(true).stream().filter(f->f.id().equals("hall")).findFirst().orElseThrow();
        forms.remove(form.id(),form.version());
        api.perform(put(path).with(first).contentType("application/json").content("{\"saved\":true,\"inCart\":true}"))
                .andExpect(status().isConflict());
        api.perform(get(PLANS).with(first)).andExpect(jsonPath("$[0].inCart").value(false));
        api.perform(put(path).with(first).contentType("application/json").content("{\"saved\":false,\"inCart\":false}"))
                .andExpect(status().isOk());
    }

    @Test void exactBudgetStillFiltersAndOnePaisaBelowMinimumShowsClosestMatches()throws Exception{
        // The two Omerga College Festival offers cost ₹3,700 and ₹9,400 for two hours.
        var event=json.valueToTree(customAnchor("College Festival")).asObject();
        api.perform(post(ROOT+"/generate").with(first).contentType("application/json")
                .content(json.writeValueAsString(event.put("budget",3700))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.options.length()").value(1))
                .andExpect(jsonPath("$.options[0].items[0].itemId").value("College Festival"));
        api.perform(post(ROOT+"/generate").with(first).contentType("application/json")
                .content(json.writeValueAsString(event.put("budget",new BigDecimal("3699.99")))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.issues").doesNotExist())
                .andExpect(jsonPath("$.options.length()").value(2))
                .andExpect(jsonPath("$.options[0].total").value(3700))
                .andExpect(jsonPath("$.options[1].total").value(9400));
    }

    @Test void omittedCountDefaultsToTenDistinctCompleteWeddingPlansForCustomers()throws Exception{
        var request=wedding();
        var legacy=json.valueToTree(request).asObject();
        legacy.remove("planCount");
        var payload=json.writeValueAsString(legacy);
        api.perform(post(ROOT+"/generate").contentType("application/json").content(payload))
                .andExpect(status().isUnauthorized());
        api.perform(post(ROOT+"/generate").with(user("staff").roles("ADMIN")).contentType("application/json").content(payload))
                .andExpect(status().isForbidden());
        var response=api.perform(post(ROOT+"/generate").with(first).contentType("application/json").content(payload))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        var plans=json.readValue(response,EventPlans.Recommendations.class);
        assertEquals(10,plans.options().size(),plans.message());
        record Pick(String service,UUID provider,String group,String item,String variant) {}
        var combinations=new HashSet<List<Pick>>();
        for(Option option:plans.options()){
            assertEquals(request.services(),option.items().stream().map(Line::service).toList());
            assertTrue(option.items().stream().allMatch(line->line.amount().signum()>0));
            var sum=option.items().stream().map(Line::amount).reduce(BigDecimal.ZERO,BigDecimal::add);
            assertEquals(0,sum.compareTo(option.total()));
            assertTrue(sum.compareTo(request.budget())<=0);
            assertTrue(combinations.add(option.items().stream().map(line->
                    new Pick(line.service(),line.id(),line.group(),line.itemId(),line.variantId())).toList()),
                    "Changing a plan title does not make the selected offers distinct");
        }
    }

    private ObjectNode paged(Request event){
        var input=json.valueToTree(event).asObject();
        input.remove("planCount");
        return input.put("pageSize",5);
    }

    private JsonNode page(ObjectNode input,int expected,boolean more)throws Exception{
        var response=api.perform(post(ROOT+"/generate").with(first).contentType("application/json")
                        .content(json.writeValueAsString(input)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.aiUsed").value(false))
                .andExpect(jsonPath("$.options.length()").value(expected))
                .andExpect(jsonPath("$.hasMore").value(more));
        if(more)response.andExpect(jsonPath("$.nextCursor").isString()).andExpect(jsonPath("$.nextCursor").isNotEmpty());
        else response.andExpect(jsonPath("$.nextCursor").doesNotExist());
        return json.readTree(response.andReturn().getResponse().getContentAsByteArray());
    }

    @Test void showMoreReturnsFiveNewPlansPerPageAndTheFifteenthCanBeSaved()throws Exception{
        var event=paged(wedding());
        var one=page(event,5,true);
        var second=event.deepCopy().put("cursor",one.get("nextCursor").asString());
        var two=page(second,5,true);
        var third=event.deepCopy().put("cursor",two.get("nextCursor").asString());
        var three=page(third,5,true);
        assertEquals(one.get("options"),page(event,5,true).get("options"));
        assertEquals(two.get("options"),page(second,5,true).get("options"));
        assertEquals(three.get("options"),page(third,5,true).get("options"));
        Set<JsonNode> selections=new HashSet<>();
        for(var batch:List.of(one,two,three)){
            for(var plan:batch.get("options")){
                assertEquals(wedding().services().size(),plan.get("items").size());
                assertTrue(selections.add(plan.get("items")),"Duplicate selection across pages");
            }
        }
        assertEquals(15,selections.size());

        var option=three.get("options").get(4);
        var selection=Map.of("request",third,"option",option,"inCart",false);
        api.perform(post(PLANS).with(first).contentType("application/json").content(json.writeValueAsString(selection)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.saved").value(true));
        var saved=api.perform(get(PLANS).with(first)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].request.cursor").doesNotExist())
                .andReturn().getResponse().getContentAsByteArray();
        assertEquals(option.get("items"),json.readTree(saved).get(0).get("option").get("items"));
    }

    @Test void malformedOrMismatchedCursorsCannotSilentlyRestartTheComparison()throws Exception{
        var event=paged(wedding());
        String cursor=page(event,5,true).get("nextCursor").asString();
        api.perform(post(ROOT+"/generate").with(first).contentType("application/json")
                        .content(json.writeValueAsString(event.put("cursor","not a valid cursor!"))))
                .andExpect(status().isBadRequest());
        api.perform(post(ROOT+"/generate").with(first).contentType("application/json")
                        .content(json.writeValueAsString(event.put("cursor",cursor).put("budget",225000))))
                .andExpect(status().isConflict());
    }

    private ObjectNode weddingHost(int budget){
        return paged(new Request("event_anchors","Wedding host","Omerga","MH",LocalDate.of(2038,6,20),
                200,BigDecimal.valueOf(budget),List.of("EVENT_ANCHORS"),
                Map.of("event_anchors.event",List.of("Wedding"),"event_anchors.hours",List.of("2")),""));
    }

    @Test void overBudgetMatchesPageInOrderAndKeepRealPricesThroughSaveAndCart()throws Exception{
        var event=weddingHost(6499);
        var one=page(event,5,true);
        var next=event.deepCopy().put("cursor",one.get("nextCursor").asString());
        var two=page(next,5,false);
        int index=0;
        for(var batch:List.of(one,two)){
            assertFalse(batch.has("issues"));
            for(var plan:batch.get("options")){
                assertEquals(6500+600*index++,plan.get("total").decimalValue().intValueExact());
                assertEquals("Wedding",plan.get("items").get(0).get("itemId").asString());
            }
        }
        var option=two.get("options").get(0);
        var fake=option.asObject().deepCopy().put("total",6499);
        fake.get("items").get(0).asObject().put("amount",6499);
        api.perform(post(PLANS).with(first).contentType("application/json")
                        .content(json.writeValueAsString(Map.of("request",next,"option",fake,"inCart",true))))
                .andExpect(status().isConflict());
        var saved=api.perform(post(PLANS).with(first).contentType("application/json")
                        .content(json.writeValueAsString(Map.of("request",next,"option",option,"inCart",false))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.saved").value(true))
                .andExpect(jsonPath("$.request.budget").value(6499)).andExpect(jsonPath("$.option.total").value(9500))
                .andReturn().getResponse().getContentAsByteArray();
        String path=PLANS+"/"+json.readTree(saved).get("id").asString();
        api.perform(put(path).with(first).contentType("application/json").content("{\"saved\":true,\"inCart\":true}"))
                .andExpect(status().isOk());
        api.perform(get("/api/cart").header("X-Cart-Events","true").with(first))
                .andExpect(status().isOk()).andExpect(jsonPath("$.events.length()").value(1))
                .andExpect(jsonPath("$.events[0].request.budget").value(6499))
                .andExpect(jsonPath("$.events[0].option.total").value(9500))
                .andExpect(jsonPath("$.events[0].option.items[0].amount").value(9500));
    }

    @Test void showMoreEndsOnFullAndPartialPagesWithoutAnExtraEmptyRequest()throws Exception{
        // The ten Omerga wedding hosts start at ₹6,500 and advance by ₹600 for a two-hour event.
        var event=weddingHost(6500);
        page(event,1,false);
        page(event.put("budget",8900),5,false);
        for(int remaining:List.of(2,5)){
            int budget=8900+600*remaining;
            var firstPage=page(event.put("budget",budget),5,true);
            var last=page(event.deepCopy().put("cursor",firstPage.get("nextCursor").asString()),remaining,false);
            assertEquals(budget,last.get("options").get(remaining-1).get("total").decimalValue().intValueExact());
        }
    }

    @Test void onlyWholeNumericPlanCountsWithinTheSupportedRangeAreAccepted()throws Exception{
        var event=json.valueToTree(wedding()).asObject();
        for(Object count:List.of(0,51,-1,1.5,"5")){
            event.set("planCount",json.valueToTree(count));
            api.perform(post(ROOT+"/generate").with(first).contentType("application/json")
                    .content(json.writeValueAsString(event))).andExpect(status().isBadRequest());
        }
    }

    @Test void requestedPlanCountControlsResultsAndSurvivesSavingAndCartingTheFifteenthPlan()throws Exception{
        var event=json.valueToTree(wedding()).asObject();
        for(int count:List.of(1,5)){
            api.perform(post(ROOT+"/generate").with(first).contentType("application/json")
                    .content(json.writeValueAsString(event.put("planCount",count))))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.options.length()").value(count));
        }
        event.put("planCount",15);
        var response=api.perform(post(ROOT+"/generate").with(first).contentType("application/json")
                        .content(json.writeValueAsString(event)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.options.length()").value(15))
                .andReturn().getResponse().getContentAsByteArray();
        var option=json.readValue(response,EventPlans.Recommendations.class).options().get(14);
        var selection=new EventPlans.Selection(json.treeToValue(event,Request.class),option,false);
        var saved=api.perform(post(PLANS).with(first).contentType("application/json")
                        .content(json.writeValueAsString(selection)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.request.planCount").value(15))
                .andReturn().getResponse().getContentAsByteArray();
        api.perform(get(PLANS).with(first)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].request.planCount").value(15));
        String id=json.readTree(saved).path("id").asString();
        api.perform(put(PLANS+"/"+id).with(first).contentType("application/json")
                .content("{\"saved\":true,\"inCart\":true}")).andExpect(status().isOk());
        var cart=api.perform(get("/api/cart").header("X-Cart-Events","true").with(first))
                .andExpect(status().isOk()).andExpect(jsonPath("$.events[0].request.planCount").value(15))
                .andReturn().getResponse().getContentAsByteArray();
        assertEquals(option,json.readValue(cart,CartController.Basket.class).events().get(0).option());
        var again=new EventPlans.Selection(json.treeToValue(event.put("planCount",20),Request.class),option,false);
        api.perform(post(PLANS).with(first).contentType("application/json").content(json.writeValueAsString(again)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.request.planCount").value(20)).andExpect(jsonPath("$.inCart").value(true));
        api.perform(get(PLANS).with(first)).andExpect(jsonPath("$.length()").value(1));
    }

    @Test void tenthEstimateIsRecomputedOwnerScopedAndOneCartGroup()throws Exception{
        var request=wedding();
        String body=api.perform(post(ROOT+"/generate").with(first).contentType("application/json")
                        .content(json.writeValueAsString(request)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.options.length()").value(10))
                .andExpect(jsonPath("$.aiUsed").value(false)).andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        var option=json.readValue(body,EventPlans.Recommendations.class).options().get(9);
        var selection=new EventPlans.Selection(request,option,false);
        var fake=new EventPlans.Selection(request,new Option("Free",BigDecimal.ONE,option.items()),true);
        api.perform(post(PLANS).with(first).contentType("application/json").content(json.writeValueAsString(fake)))
                .andExpect(status().isConflict());
        var partial=option.items().subList(1,option.items().size());
        var subtotal=partial.stream().map(Line::amount).reduce(BigDecimal.ZERO,BigDecimal::add);
        var incomplete=new EventPlans.Selection(request,new Option(option.title(),subtotal,partial),true);
        api.perform(post(PLANS).with(first).contentType("application/json").content(json.writeValueAsString(incomplete)))
                .andExpect(status().isConflict());
        var saved=api.perform(post(PLANS).with(first).contentType("application/json").content(json.writeValueAsString(selection)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.saved").value(true)).andExpect(jsonPath("$.inCart").value(false))
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        String id=json.readTree(saved).get("id").asString();
        var reloaded=api.perform(get(PLANS).with(first)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1)).andReturn().getResponse().getContentAsByteArray();
        assertEquals(option,json.readValue(reloaded,EventPlans.Plan[].class)[0].option());
        String path=PLANS+"/"+id;
        String add="{\"saved\":true,\"inCart\":true}";
        api.perform(put(path).with(other).contentType("application/json").content(add)).andExpect(status().isNotFound());
        api.perform(put(path).with(first).contentType("application/json").content(add)).andExpect(status().isOk());
        api.perform(post(PLANS).with(first).contentType("application/json")
                .content(json.writeValueAsString(new EventPlans.Selection(request,option,true))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(id)).andExpect(jsonPath("$.saved").value(true));
        api.perform(get(PLANS).with(other)).andExpect(jsonPath("$.length()").value(0));
        api.perform(get("/api/cart").with(first)).andExpect(jsonPath("$.length()").value(0));
        var cart=api.perform(get("/api/cart").header("X-Cart-Events","true").with(first))
                .andExpect(status().isOk()).andExpect(jsonPath("$.eventCount").value(1))
                .andExpect(jsonPath("$.events[0].option.items.length()").value(6))
                .andReturn().getResponse().getContentAsByteArray();
        assertEquals(option,json.readValue(cart,CartController.Basket.class).events().get(0).option());
        api.perform(get("/api/cart?summary=true").header("X-Cart-Events","true").with(first))
                .andExpect(jsonPath("$.eventCount").value(1)).andExpect(jsonPath("$.events").isEmpty());
        api.perform(put(path).with(first).contentType("application/json").content("{\"saved\":true,\"inCart\":false}"))
                .andExpect(status().isOk());
        api.perform(get("/api/cart").header("X-Cart-Events","true").with(first)).andExpect(jsonPath("$.eventCount").value(0));
        api.perform(get(PLANS).with(first)).andExpect(jsonPath("$.length()").value(1));
        api.perform(put(path).with(first).contentType("application/json").content("{\"saved\":false,\"inCart\":false}"))
                .andExpect(status().isOk());
        api.perform(get(PLANS).with(first)).andExpect(jsonPath("$.length()").value(0));
    }
}
