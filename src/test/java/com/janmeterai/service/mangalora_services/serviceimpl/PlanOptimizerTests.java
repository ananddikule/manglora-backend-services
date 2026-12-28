package com.janmeterai.service.mangalora_services.serviceimpl;

import com.janmeterai.service.mangalora_services.model.HallProfile.Data;
import com.janmeterai.service.mangalora_services.repository.UserRepository;
import com.janmeterai.service.mangalora_services.serviceimpl.PlanOptimizer.*;
import com.janmeterai.service.shared.UserEntity;
import com.janmeterai.service.shared.UserRole;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class PlanOptimizerTests {
    private static final LocalDate DAY=LocalDate.of(2038,6,20);
    @Autowired PlanOptimizer optimizer;
    @Autowired ExploreService explore;
    @Autowired JdbcTemplate db;
    @Autowired PublicProfileService profiles;
    @Autowired ObjectMapper json;
    @Autowired UserRepository users;
    @Autowired EventPlans plans;

    private Request request(int budget,List<String> services,Map<String,List<String>> answers){
        return new Request("wedding","Wedding","Omerga","MH",DAY,200,BigDecimal.valueOf(budget),
                services,answers,"");
    }

    @Test void distancesUseOnlyPublicPinsAndDoNotChangeTheTripFare(){
        var answers=Map.of("transportation.km",List.of("200"),"transportation.passengers",List.of("2"));
        var input=request(100000,List.of("TRANSPORTATION"),answers);
        var cheapest=optimizer.generate(input).options().get(0);
        assertNull(cheapest.items().get(0).distanceMetres());
        // The fourth demo provider charges more per km than the cheapest.
        var target=explore.inCity("Omerga","MH").stream()
                .filter(c->c.id().equals(UUID.fromString("251b17ad-fb71-5659-bf3c-bbfd056b5e34"))).findFirst().orElseThrow();
        var pin=new EventPin(target.latitude(),target.longitude(),"Omerga");
        var pinned=new Request("wedding","Wedding","Omerga","MH",DAY,200,input.budget(),input.services(),answers,"",pin);
        var plans=optimizer.generate(pinned).options();
        assertEquals(cheapest.total(),plans.get(0).total());
        assertTrue(plans.get(0).items().get(0).distanceMetres()>0);
        assertEquals("Nearby providers",plans.get(1).title());
        var local=plans.get(1).items().get(0);
        assertEquals(target.id(),local.id());
        assertEquals(0,local.distanceMetres());
        assertEquals(new BigDecimal("200"),local.quantity());
        assertEquals("km",local.unit());
        var tight=new Request("wedding","Wedding","Omerga","MH",DAY,200,cheapest.total(),input.services(),answers,"",pin);
        for(var option:optimizer.generate(tight).options()){
            assertEquals(cheapest.total(),option.total());
            assertNotEquals(target.id(),option.items().get(0).id());
        }
        var elsewhere=new Request("wedding","Wedding","Pune","MH",DAY,200,input.budget(),input.services(),answers,"",pin);
        var empty=optimizer.generate(elsewhere);
        assertTrue(empty.options().isEmpty());
        assertEquals("NO_CITY",empty.issues().get(0).code());
        assertEquals("place",empty.issues().get(0).editKey());
        assertTrue(empty.message().contains("Pune"));
    }

    @Test void unknownDistancesAreOmittedAndStraightLineDistancesAreInMetres(){
        var pin=new EventPin(0.0,0.0,"Test");
        assertNull(pin.metresTo(null,0.0));
        assertNull(pin.metresTo(0.0,Double.NaN));
        assertEquals(111195,pin.metresTo(0.0,1.0));
    }

    @Test void decoratorPackageAddsItsAdditionalChargeExactlyOnce(){
        var input=request(500000,List.of("DECORATORS"),Map.of());
        var original=optimizer.market(input,false).groups().get(0).stream()
                .filter(l->l.group().equals("Packages")).findFirst().orElseThrow();
        var raw=db.queryForObject("SELECT profile_data FROM decorator_profiles WHERE id=?",String.class,original.id());
        var profile=json.readValue(raw,Data.class);
        profile.fields().put(original.itemId()+"/Extra","350");
        db.update("UPDATE decorator_profiles SET profile_data=? WHERE id=?",json.writeValueAsString(profile),original.id());
        var updated=optimizer.market(input,false).groups().get(0).stream()
                .filter(l->l.id().equals(original.id()) && l.itemId().equals(original.itemId())).findFirst().orElseThrow();
        assertEquals("₹350",updated.details().get("Additional charge in price"));
        assertEquals(0,new BigDecimal(profile.fields().get(original.itemId()+"/Price"))
                .add(BigDecimal.valueOf(350)).compareTo(updated.amount()));
    }

    @Test void weddingOptionsAreDistinctStableCompleteAndAffordable(){
        var requested=List.of("HALL","CATERERS","PHOTOGRAPHER","DECORATORS","MEHENDI","MAKEUP_ARTIST");
        var answers=Map.of("hall.setting",List.of("Indoor"),"caterers.food",List.of("Vegetarian"),
                "caterers.meals",List.of("Lunch"),"wedding.priority",List.of("Food"));
        var input=request(200000,requested,answers);
        var result=optimizer.generate(input);
        assertEquals(10,result.options().size(),result.message());
        assertEquals(10,result.options().stream().map(Option::items).distinct().count());
        var food=result.options().get(1);
        assertEquals("Food priority",food.title());
        assertTrue(food.items().get(1).amount().compareTo(result.options().get(0).items().get(1).amount())>0);
        assertEquals(result.options().get(0).items().get(0),food.items().get(0));
        assertEquals(result,optimizer.generate(input));
        for(var option:result.options()){
            assertEquals(requested,option.items().stream().map(Line::service).toList());
            assertEquals(option.total(),option.items().stream().map(Line::amount).reduce(BigDecimal.ZERO,BigDecimal::add));
            assertTrue(option.total().compareTo(input.budget())<=0);
            var plate=option.items().get(1);
            assertTrue(plate.label().contains("Lunch"));
            assertEquals(BigDecimal.valueOf(200),plate.quantity());
            assertEquals("Plate packages",plate.group());
        }
        assertTrue(result.issues().isEmpty());
        var shortfall=optimizer.generate(request(5000,requested,answers));
        assertTrue(shortfall.issues().isEmpty());
        assertEquals(10,shortfall.options().size());
        assertEquals(result.options().get(0),shortfall.options().get(0));
        var totals=shortfall.options().stream().map(Option::total).toList();
        assertEquals(totals.stream().sorted().toList(),totals);
        for(var option:shortfall.options())
            assertEquals(requested,option.items().stream().map(Line::service).toList());
    }

    @Test void everyDemoCategoryUsesRealSelectableItems(){
        var answers=Map.of("transportation.km",List.of("300"),"transportation.passengers",List.of("5"),
                "accommodation.guests",List.of("4"),"accommodation.nights",List.of("2"),
                "cakes.weight",List.of("1.5"),"printing_services.quantity",List.of("50"),
                "caterers.meals",List.of("Lunch","Dinner"));
        var result=optimizer.generate(request(5000000,DashboardService.TABLES.keySet().stream().sorted().toList(),answers));
        assertEquals(10,result.options().size(),result.message());
        var seen=new HashSet<Line>();
        for(var option:result.options()){
            var lines=option.items();
            assertEquals(19,lines.size()); // Lunch and dinner use distinct plate packages.
            assertEquals(DashboardService.TABLES.keySet(),new HashSet<>(lines.stream().map(Line::service).toList()));
            assertTrue(lines.stream().anyMatch(l->l.service().equals("CATERERS") && l.label().contains("Lunch")));
            assertTrue(lines.stream().anyMatch(l->l.service().equals("CATERERS") && l.label().contains("Dinner")));
            for(var line:lines)if(seen.add(line)){
                var profile=profiles.profile(line.service(),line.id());
                assertTrue(CartCatalog.accepts(line.service(),profile.data(),line.group(),line.itemId(),line.variantId()));
                assertTrue(line.amount().signum()>0);
            }
        }
    }

    @Test void skipBlockedOrBookedProvidersIncludingLaterNights(){
        var input=request(50000,List.of("ACCOMMODATION"),Map.of(
                "accommodation.guests",List.of("4"),"accommodation.nights",List.of("3")));
        var first=optimizer.generate(input).options().get(0).items().get(0);
        var link=UUID.randomUUID();
        db.update("INSERT INTO provider_links(id, service, profile_id) VALUES(?, ?, ?)",link,first.service(),first.id());
        db.update("INSERT INTO provider_blocks(link_id, blocked_day) VALUES(?,?)",link,DAY.plusDays(2));
        assertNotEquals(first.id(),optimizer.generate(input).options().get(0).items().get(0).id());
        db.update("DELETE FROM provider_blocks WHERE link_id=?",link);
        db.update("""
            INSERT INTO dashboard_bookings(id,client,event_name,service,event_day,status,link_id)
            VALUES(?,'Demo','Wedding',?,?,'CONFIRMED',?)
            """,UUID.randomUUID(),first.service(),DAY,link);
        assertNotEquals(first.id(),optimizer.generate(input).options().get(0).items().get(0).id());
        db.update("UPDATE dashboard_bookings SET status='CANCELLED' WHERE link_id=?",link);
        assertEquals(first.id(),optimizer.generate(input).options().get(0).items().get(0).id());
    }

    @Test void mixedWeddingOffersRequireBothSettingsAndBothMenusWithOnePlatePerGuest(){
        var answers=Map.of("hall.setting",List.of("Outdoor","Indoor"),
                "caterers.food",List.of("Vegetarian","Non-vegetarian"),"caterers.meals",List.of("Dinner"));
        var selected=List.of("HALL","CATERERS");
        var plans=optimizer.generate(request(400000,selected,answers));
        assertFalse(plans.options().isEmpty(),plans.message());
        for(var option:plans.options()){
            assertEquals(2,option.items().size());
            var venue=option.items().get(0);
            var meal=option.items().get(1);
            var hall=profiles.profile("HALL",venue.id()).data();
            assertEquals("Packages",venue.group());
            assertNotEquals("false",hall.fields().get("Non-vegetarian food"));
            assertTrue(hall.albums().get(venue.itemId()+"/Spaces").stream()
                    .map(id->hall.fields().get(id+"/Setting")).toList().containsAll(List.of("Indoor","Outdoor")));
            var food=profiles.profile("CATERERS",meal.id()).data();
            assertEquals(List.of("Both"),food.albums().get(meal.itemId()+"/Diet"));
            assertEquals(200,meal.quantity().intValueExact());
            assertEquals(0,meal.amount().compareTo(new BigDecimal(food.fields().get(meal.itemId()+"/Price"))
                    .multiply(meal.quantity())));
        }
        var legacy=new HashMap<>(answers);
        legacy.put("hall.setting",List.of("Indoor + outdoor"));
        legacy.put("caterers.food",List.of("Non-vegetarian","Vegetarian"));
        assertEquals(plans.options(),optimizer.generate(request(400000,selected,legacy)).options());
    }

    @Test void mixedFoodCannotLoseAMealOrSubstituteAnUnlistedDiet(){
        var mixed=List.of("Vegetarian","Non-vegetarian");
        var services=List.of("CATERERS");
        var result=optimizer.generate(request(400000,services,
                Map.of("caterers.meals",List.of("Lunch","Dinner"),"caterers.food",mixed)));
        assertTrue(result.options().isEmpty());
        assertEquals("Lunch",result.issues().get(0).part());
        assertTrue(result.message().contains("Non-vegetarian"));
        var jain=optimizer.generate(request(400000,services,
                Map.of("caterers.meals",List.of("Dinner"),"caterers.food",List.of("Vegetarian","Non-vegetarian","Jain"))));
        assertTrue(jain.options().isEmpty());
        assertTrue(jain.message().contains("Jain"));
    }

    @Test void missingMealDoesNotBecomeAFreeOrPartialPlan(){
        var missing=optimizer.generate(request(300000,List.of("HALL","CATERERS"),
                Map.of("caterers.meals",List.of("Lunch","MissingMeal"))));
        assertTrue(missing.options().isEmpty());
        assertTrue(missing.message().contains("MissingMeal"));
        var issue=missing.issues().get(0);
        assertEquals("NO_OFFER",issue.code());
        assertEquals("CATERERS",issue.service());
        assertEquals("MissingMeal",issue.part());
        assertEquals("caterers.meals",issue.editKey());
    }

    private Request anchors(int budget,List<String> events){
        return new Request("event_anchors","Hosting","Omerga","MH",DAY,200,BigDecimal.valueOf(budget),
                List.of("EVENT_ANCHORS"),Map.of("event_anchors.event",events,"event_anchors.hours",List.of("5")),"");
    }

    @Test void everySelectedFunctionIsPricedForTheRequestedHoursOrNoPlanIsReturned(){
        var events=List.of("Birthday Party","Reception");
        var result=optimizer.generate(anchors(50000,events));
        assertFalse(result.options().isEmpty(),result.message());
        for(var option:result.options()){
            assertEquals(events,option.items().stream().map(Line::itemId).toList());
            assertEquals(option.total(),option.items().stream().map(Line::amount).reduce(BigDecimal.ZERO,BigDecimal::add));
        }
        var first=result.options().get(0);
        // Omerga demo rates: 5 hourly birthday units plus one reception and an extra hour.
        assertEquals(new BigDecimal("7750.00"),first.items().get(0).amount());
        assertEquals(new BigDecimal("7650.00"),first.items().get(1).amount());
        assertEquals(new BigDecimal("15400.00"),first.total());
        assertFalse(optimizer.generate(anchors(15400,events)).options().isEmpty());
        assertEquals(first,optimizer.generate(anchors(15399,events)).options().get(0));
        var missing=optimizer.generate(anchors(50000,List.of("Birthday Party","MissingFunction")));
        assertTrue(missing.options().isEmpty());
        assertTrue(missing.message().contains("MissingFunction"));
        assertEquals("MissingFunction",missing.issues().get(0).part());
    }

    @Test void missingCategoryAndUnsupportedWeightHaveDifferentRemedies()throws Exception{
        var input=new Request("birthday","Party","Omerga","MH",DAY,100,BigDecimal.valueOf(50000),
                List.of("CAKES","EVENT_ANCHORS"),Map.of("cakes.weight",List.of("9999"),
                "event_anchors.event",List.of("Birthday Party")),"");
        var size=plans.generate(input);
        assertTrue(size.options().isEmpty());
        assertEquals(1,size.issues().size());
        assertEquals("NO_OFFER",size.issues().get(0).code());
        assertEquals("cakes.weight",size.issues().get(0).editKey());
        assertTrue(size.message().contains("9999 kg"));
        var response=json.readTree(json.writeValueAsString(size));
        assertEquals("CAKES",response.path("issues").get(0).path("service").asString());
        assertFalse(response.path("aiUsed").asBoolean());
        db.update("UPDATE cake_profiles SET profile_data=REPLACE(profile_data,'Omerga','Another Place') WHERE demo=TRUE");
        var absent=plans.generate(input);
        assertTrue(absent.options().isEmpty());
        assertEquals("NO_SERVICE",absent.issues().get(0).code());
        assertEquals("CAKES",absent.issues().get(0).service());
        assertEquals("services",absent.issues().get(0).editKey());
    }

    @Test void calendarBlocksOnlyExplainMissingRatesTheyActuallyRuleOut(){
        var query=anchors(50000,List.of("Birthday Party","Reception"));
        assertFalse(optimizer.generate(query).options().isEmpty());
        for(var card:explore.inCity("Omerga","MH")){
            if(!card.service().equals("EVENT_ANCHORS"))continue;
            var profile=profiles.profile(card.service(),card.id());
            if(!profile.data().services().contains("Birthday Party"))continue;
            var link=UUID.randomUUID();
            db.update("INSERT INTO provider_links(id,service,profile_id) VALUES(?,?,?)",link,card.service(),card.id());
            db.update("INSERT INTO provider_blocks(link_id,blocked_day) VALUES(?,?)",link,DAY);
        }
        var result=optimizer.generate(query);
        assertTrue(result.options().isEmpty());
        var missing=result.issues().get(0);
        assertEquals("UNAVAILABLE",missing.code());
        assertEquals("date",missing.editKey());
        assertEquals("Birthday Party",missing.part());
        assertEquals("EVENT_ANCHORS",missing.service());
        var other=optimizer.generate(anchors(50000,List.of("MissingFunction","Birthday Party")));
        assertEquals(List.of("NO_OFFER","UNAVAILABLE"),other.issues().stream().map(Issue::code).toList());
        assertEquals("event_anchors.event",other.issues().get(0).editKey());
    }

    @Test void missingAnchorAnswersUseOnlyTheActualOccasion(){
        var birthday=new Request("birthday","Family celebration","Omerga","MH",DAY,200,BigDecimal.valueOf(20000),
                List.of("EVENT_ANCHORS"),Map.of("event_anchors.hours",List.of("5")),"");
        var single=optimizer.generate(anchors(20000,List.of("Birthday Party")));
        assertFalse(single.options().isEmpty());
        assertEquals("Birthday Party",single.options().get(0).items().get(0).itemId());
        assertEquals(single,optimizer.generate(birthday));
        assertEquals(single,optimizer.generate(anchors(20000,List.of("Birthday"))));
        assertTrue(optimizer.generate(anchors(20000,List.of())).options().isEmpty());
    }

    @Test void olderSnapshotsKeepTheirIdentityAndGetVerifiedDetailsOnReconfirmation(){
        var user=users.saveAndFlush(new UserEntity("Legacy Plan","legacyplan","legacyplan@example.invalid",
                "0000030413","unused",UserRole.APP_USER)).getId();
        var input=request(300000,List.of("HALL"),Map.of("hall.setting",List.of("Indoor","Outdoor")));
        var option=plans.generate(input).options().get(0);
        var saved=plans.store(user,new EventPlans.Selection(input,option,false));
        var old=new Option(option.title(),option.total(),option.items().stream().map(l->l.withDetails(null)).toList());
        for(boolean fromSaved:List.of(true,false)){
            db.update("UPDATE customer_event_plans SET option_data=?,in_cart=FALSE WHERE id=?",
                    json.writeValueAsString(old),saved.id());
            assertTrue(plans.list(user,false).get(0).option().items().get(0).details().isEmpty());
            var cart=fromSaved ? plans.change(user,saved.id(),new EventPlans.Flags(true,true))
                    : plans.store(user,new EventPlans.Selection(input,option,true));
            assertEquals(saved.id(),cart.id());
            assertEquals(1,plans.list(user,false).size());
            assertTrue(plans.list(user,true).get(0).option().items().get(0).details().containsKey("Spaces"));
        }
    }

    @Test void allSelectedAnchorFunctionsSurviveSavingAndAddingAsOneCartGroup(){
        var user=users.saveAndFlush(new UserEntity("Anchor Planner","anchorplanner","anchorplanner@example.invalid",
                "0000030412","unused",UserRole.APP_USER)).getId();
        var events=List.of("Birthday Party","Baby Shower");
        var input=anchors(50000,events);
        var option=plans.generate(input).options().get(0);
        var saved=plans.store(user,new EventPlans.Selection(input,option,false));
        plans.change(user,saved.id(),new EventPlans.Flags(true,true));
        assertEquals(1,plans.cartCount(user));
        var cart=plans.list(user,true).get(0);
        assertEquals(saved.id(),cart.id());
        assertEquals(events,cart.request().answers().get("event_anchors.event"));
        assertEquals(events,cart.option().items().stream().map(Line::itemId).toList());
        assertEquals(0,option.total().compareTo(cart.option().total()));
    }

    @Test void individualHallAndWholeVenueCalendarBlocksOverridePublishedOffers(){
        var input=request(500000,List.of("HALL"),Map.of("hall.setting",List.of("Indoor")));
        var first=optimizer.generate(input).options().get(0).items().get(0);
        var hall=db.queryForObject("SELECT profile_data FROM hall_profiles WHERE id=?",String.class,first.id());
        var data=json.readValue(hall,Data.class);
        data.albums().put("Availability",List.of("service"));
        data.albums().put("service/Areas",List.of(first.itemId()));
        data.fields().put("service/From",DAY.toString());
        data.fields().put("service/Status","Maintenance");
        db.update("UPDATE hall_profiles SET profile_data=? WHERE id=?",json.writeValueAsString(data),first.id());
        for(var plan:optimizer.generate(input).options())assertFalse(plan.items().contains(first));
        data.fields().put("service/Whole venue","true");
        db.update("UPDATE hall_profiles SET profile_data=? WHERE id=?",json.writeValueAsString(data),first.id());
        for(var plan:optimizer.generate(input).options())assertNotEquals(first.id(),plan.items().get(0).id());
    }

    @Test void allPrintedProductsUseIndependentCountsMinimumsAndOneCombinedBudget(){
        var products=List.of("Banners","Digital Invitations","Invitation Cards","Welcome Boards","Function Posters");
        var answers=Map.of("printing_services.product",products,
                "printing_services.quantity.Digital Invitations",List.of("2"),
                "printing_services.quantity.Invitation Cards",List.of("150"),
                "printing_services.quantity.Welcome Boards",List.of("3"),
                "printing_services.quantity.Function Posters",List.of("1"));
        var services=List.of("PRINTING_SERVICES");
        var input=request(10000,services,answers);
        var market=optimizer.market(input,true);
        assertEquals(products.stream().map(p->"PRINTING_SERVICES · "+p).toList(),market.requirements());
        var result=market.fallback(input);
        assertEquals(10,result.options().size(),result.message());
        for(var plan:result.options()){
            assertEquals(products,plan.items().stream().map(Line::itemId).toList());
            // Banners use the shop minimum, as do poster counts below the minimum.
            assertEquals(List.of(1,2,150,3,5),plan.items().stream().map(line->line.quantity().intValueExact()).toList());
            assertEquals(plan.total(),plan.items().stream().map(Line::amount).reduce(BigDecimal.ZERO,BigDecimal::add));
        }
        int minimum=150+2*450+150*10+3*500+5*50;
        assertEquals(minimum,result.options().get(0).total().intValueExact());
        assertFalse(optimizer.generate(request(minimum,services,answers)).options().isEmpty());
        var shortfall=optimizer.generate(request(minimum-1,services,answers));
        assertTrue(shortfall.issues().isEmpty());
        assertEquals(result.options().get(0),shortfall.options().get(0));
    }

    @Test void missingPrintedProductIdentifiesTheChipAndNeverReturnsAPartialPlan(){
        var result=optimizer.generate(request(10000,List.of("PRINTING_SERVICES"),
                Map.of("printing_services.product",List.of("Invitation Cards","Unlisted poster"))));
        assertTrue(result.options().isEmpty());
        assertTrue(result.message().contains("Unlisted poster"));
        var issue=result.issues().get(0);
        assertEquals("NO_OFFER",issue.code());
        assertEquals("Unlisted poster",issue.part());
        assertEquals("printing_services.product",issue.editKey());
    }

    @Test void printedCardsRespectMinimumOrderAndExactPriceAtBudgetBoundary(){
        var input=request(100000,List.of("PRINTING_SERVICES"),Map.of(
                "printing_services.product",List.of("Invitation Cards"),"printing_services.quantity",List.of("1")));
        var first=optimizer.generate(input).options().get(0).items().get(0);
        var fields=profiles.profile(first.service(),first.id()).data().fields();
        var minimum=new BigDecimal(fields.get("service/Invitation Cards/minimum"));
        assertEquals(0,minimum.compareTo(first.quantity()));
        assertEquals(0,first.amount().compareTo(minimum.multiply(new BigDecimal(fields.get("service/Invitation Cards/price")))));
        assertFalse(optimizer.generate(request(first.amount().intValueExact(),input.services(),input.answers())).options().isEmpty());
        var shortfall=optimizer.generate(request(first.amount().intValueExact()-1,input.services(),input.answers()));
        assertEquals(List.of(first),shortfall.options().get(0).items());
    }
}
