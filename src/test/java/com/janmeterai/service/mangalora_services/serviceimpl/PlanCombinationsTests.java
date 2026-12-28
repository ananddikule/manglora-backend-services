package com.janmeterai.service.mangalora_services.serviceimpl;

import com.janmeterai.service.mangalora_services.serviceimpl.PlanOptimizer.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PlanCombinationsTests {
    private static Line offer(String service,int id,int paise){
        return offer(service,id,paise,null);
    }

    private static Line offer(String service,int id,int paise,Integer metres){
        return new Line(service,new UUID(0,id),"Vendor "+id,"Packages","offer-"+id,"",
                "Package "+id,BigDecimal.ONE,"event",BigDecimal.valueOf(paise,2),metres);
    }

    private static Request request(int budget,List<List<Line>> groups){
        return new Request("custom","Festival","Omerga","MH",LocalDate.of(2038,6,20),150,
                BigDecimal.valueOf(budget,2),groups.stream().map(g->g.get(0).service()).toList(),
                Map.of("custom.priority",List.of("Saving money")),"");
    }

    private static Request pinned(int budget,String priority,Integer count){
        return new Request("wedding","Wedding","Omerga","MH",LocalDate.of(2038,6,20),150,
                BigDecimal.valueOf(budget,2),List.of("HALL","CATERERS"),
                Map.of("wedding.priority",List.of(priority)),"",new EventPin(17.84,76.62,"Venue"),null,count);
    }

    @Test void countLimitsApplyToPriorityNearbyMixedAndCheapestPlans(){
        List<Line> venues=new ArrayList<>(),meals=new ArrayList<>();
        for(int i=0;i<8;i++){
            venues.add(offer("HALL",i,5000+10*i,800-i*100));
            meals.add(offer("CATERERS",i+8,1000+i,800-i*100));
        }
        var groups=List.of(venues,meals);
        for(String priority:List.of("Food","Saving money")){
            var all=PlanCombinations.rank(groups,pinned(6100,priority,50)).options();
            assertEquals(50,all.stream().map(Option::items).distinct().count());
            assertEquals("Lowest estimate",all.get(0).title());
            if(priority.equals("Food")){
                assertEquals("Food priority",all.get(1).title());
                assertEquals("Nearby providers",all.get(2).title());
                assertEquals(List.of(venues.get(1),meals.get(1)),all.get(3).items());
            }else{
                for(int i=1;i<all.size();i++)assertTrue(all.get(i).total().compareTo(all.get(i-1).total())>=0);
            }
            for(int count:List.of(1,2,3,4,5,10,15,50)){
                var plans=PlanCombinations.rank(groups,pinned(6100,priority,count)).options();
                assertEquals(all.subList(0,count),plans,"Requested "+count+" plans with priority "+priority);
            }
            assertEquals(all.subList(0,10),PlanCombinations.rank(groups,pinned(6100,priority,null)).options());
            var tight=PlanCombinations.rank(groups,pinned(6001,priority,50)).options();
            assertEquals(2,tight.size());
            assertTrue(tight.stream().allMatch(option->option.items().size()==2));
        }
    }

    @Test void closestCompleteEstimatesComeFirstWhenEvenTheCheapestCostsMoreThanOneLakh(){
        var groups=List.of(
                List.of(offer("HALL",1,10_000_000,5000),offer("HALL",2,10_100_000,100)),
                List.of(offer("CATERERS",3,8_600_000,5000),offer("CATERERS",4,9_000_000,100)));
        // Amounts passed to the fixtures are paise. Neither proximity nor priority can displace the closest prices.
        for(String priority:List.of("Food","Saving money")){
            var request=pinned(10_000_000,priority,3);
            var result=PlanCombinations.rank(groups,request);
            assertTrue(result.issues().isEmpty());
            assertEquals(List.of(186000,187000,190000),result.options().stream().map(o->o.total().intValueExact()).toList());
            assertEquals(86000,result.options().get(0).total().subtract(request.budget()).intValueExact());
            for(var plan:result.options())
                assertEquals(request.services(),plan.items().stream().map(Line::service).toList());
        }
    }

    @Test void everyAffordableCombinationIsFoundEvenWhenMultipleServicesMustChange(){
        var groups=List.of(
                List.of(offer("HALL",1,111),offer("HALL",2,101),offer("HALL",3,141)),
                List.of(offer("CATERERS",4,103),offer("CATERERS",5,104)),
                List.of(offer("DECORATORS",6,105),offer("DECORATORS",7,107)));
        // Enumerate this small catalogue independently, including plans exactly at the budget.
        List<Option> all=new ArrayList<>();
        for(var a:groups.get(0))for(var b:groups.get(1))for(var c:groups.get(2))
            all.add(new Option("",a.amount().add(b.amount()).add(c.amount()),List.of(a,b,c)));
        all.sort(Comparator.comparing(Option::total));
        for(int budget=308;budget<=343;budget++){
            Request r=request(budget,groups);
            boolean shortfall=all.get(0).total().compareTo(r.budget())>0;
            var expected=all.stream().filter(o->shortfall || o.total().compareTo(r.budget())<=0).limit(10).toList();
            var actual=PlanCombinations.rank(groups,r).options();
            assertEquals(expected.stream().map(Option::items).toList(),actual.stream().map(Option::items).toList());
            assertEquals(expected.stream().map(Option::total).toList(),actual.stream().map(Option::total).toList());
        }
    }

    @Test void smallPriceStepsInOneServiceDoNotCrowdOutOtherProviders(){
        var artists=new ArrayList<Line>();
        for(int i=0;i<30;i++)artists.add(offer("MEHENDI",i,100+i));
        var groups=List.of(List.of(offer("HALL",1,5000),offer("HALL",2,6000)),artists,
                List.of(offer("CATERERS",3,2000),offer("CATERERS",4,2500)));
        var saving=request(10000,groups);
        var regular=new Request("custom","Festival",saving.city(),saving.state(),saving.date(),
                saving.guests(),saving.budget(),saving.services(),Map.of(),"");
        var varied=PlanCombinations.rank(groups,regular).options();
        assertEquals(10,varied.size());
        for(int slot=0;slot<groups.size();slot++){
            int index=slot;
            assertTrue(varied.stream().map(p->p.items().get(index).id()).distinct().count()>=2);
        }
        var cheapest=PlanCombinations.rank(groups,saving).options();
        for(int i=0;i<10;i++)assertEquals(BigDecimal.valueOf(7100+i,2),cheapest.get(i).total());
    }

    @Test void duplicateListingsAreRemovedWithoutDiscardingEqualPricedVariants(){
        var item=offer("CAKES",1,30001);
        var other=new Line(item.service(),item.id(),item.provider(),item.group(),item.itemId(),"large",
                item.label(),item.quantity(),item.unit(),item.amount(),null);
        var groups=List.of(List.of(other,item,item,other,offer("CAKES",1,45000),offer("CAKES",2,30001)));
        var plans=PlanCombinations.rank(groups,request(50000,groups)).options();
        assertEquals(List.of(item,other,offer("CAKES",2,30001)),plans.stream().map(p->p.items().get(0)).toList());
    }

    @Test void highCardinalityTiesAreStableAcrossDifferentDatabaseRowOrders(){
        // A full Cartesian product would contain 200^18 plans.
        var groups=new ArrayList<List<Line>>();
        for(int i=0;i<18;i++){
            List<Line> choices=new ArrayList<>();
            for(int j=0;j<200;j++)choices.add(offer("service"+i,j,12345));
            groups.add(choices);
        }
        var r=request(18*12345,groups);
        var plans=PlanCombinations.rank(groups,r).options();
        assertEquals(10,plans.stream().map(Option::items).distinct().count());
        for(var option:plans){
            assertEquals(18,option.items().size());
            assertEquals(r.budget(),option.total());
        }
        groups.forEach(Collections::reverse);
        assertEquals(plans,PlanCombinations.rank(groups,r).options());
    }
}
