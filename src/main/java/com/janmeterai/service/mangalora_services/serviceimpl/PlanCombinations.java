package com.janmeterai.service.mangalora_services.serviceimpl;

import com.janmeterai.service.mangalora_services.serviceimpl.PlanOptimizer.*;
import java.math.BigDecimal;
import java.util.*;

/** Rank complete plans after the catalogue, date and price checks have passed. */
final class PlanCombinations {
    private PlanCombinations(){}

    // Stable ties matter when saving a generated option or moving it into the cart.
    private static final Comparator<Line> COST=Comparator.comparing(Line::amount)
            .thenComparing(Line::distanceMetres,Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(Line::id).thenComparing(Line::group).thenComparing(Line::itemId)
            .thenComparing(Line::variantId);

    private record Offer(UUID provider,String group,String item,String variant) {}

    // One slot per requested service, meal or hosted function. Repeated catalogue references
    // to the same bookable item must not fill multiple places in the results.
    static List<Line> choices(List<Line> lines){
        Set<Offer> seen=new HashSet<>();
        List<Line> choices=new ArrayList<>();
        for(Line line:lines.stream().sorted(COST).toList()){
            if(seen.add(new Offer(line.id(),line.group(),line.itemId(),line.variantId())))choices.add(line);
        }
        return choices;
    }

    static Result rank(Collection<List<Line>> eligible,Request request){
        return rank(eligible,request,request.planCount());
    }

    static Result rank(Collection<List<Line>> eligible,Request request,int limit){
        if(eligible.isEmpty() || eligible.stream().anyMatch(List::isEmpty))
            throw new IllegalArgumentException("Every requested service must have eligible offers");
        var groups=eligible.stream().map(PlanCombinations::choices).toList();
        BigDecimal budget=request.budget();
        List<Line> base=groups.stream().map(items->items.get(0)).toList();
        BigDecimal minimum=base.stream().map(Line::amount).reduce(BigDecimal.ZERO,BigDecimal::add);
        if(minimum.compareTo(budget)>0)return Result.unavailable(new Issue("BUDGET","","","budget",
                "The lowest matching estimate is ₹"+minimum.toPlainString()+". Increase the budget by ₹"
                        +minimum.subtract(budget).toPlainString()+" or adjust your choices."));
        List<Option> plans=new ArrayList<>(limit);
        plans.add(new Option("Lowest estimate",minimum,base));
        if(plans.size()<limit && !savingsFirst(request)){
            prioritize(request,groups,base,minimum,plans);
            if(plans.size()<limit && request.eventPin()!=null)nearby(request,groups,base,minimum,plans);
            if(plans.size()<limit && groups.size()>1)compareServices(groups,budget,base,minimum,plans,limit);
        }
        if(plans.size()<limit)alternatives(groups,budget,base,minimum,plans,limit);
        return new Result(List.copyOf(plans),"Estimates from listed prices. Confirm availability, preferences, taxes, extras and deposits with providers. No bookings have been made.");
    }

    static boolean savingsFirst(Request request){
        return "Saving money".equals(PlanRates.answer(request,request.questionnaireId()+".priority",""));
    }

    private record Swap(int slot,Line offer,BigDecimal extra) {}

    // Avoid almost identical weddings when the smallest price increments all come
    // from the same category. Compare one change per service, plus an affordable mix.
    private static void compareServices(List<List<Line>> groups,BigDecimal budget,List<Line> base,
                                        BigDecimal minimum,List<Option> plans,int limit){
        Map<String,Swap> changes=new LinkedHashMap<>();
        for(int slot=0;slot<groups.size();slot++){
            Line original=base.get(slot);
            Swap swap=null;
            for(Line offer:groups.get(slot)){
                if(offer.equals(original))continue;
                BigDecimal extra=offer.amount().subtract(original.amount());
                if(minimum.add(extra).compareTo(budget)>0)break;
                if(swap==null)swap=new Swap(slot,offer,extra);
                if(!offer.id().equals(original.id())){
                    swap=new Swap(slot,offer,extra);
                    break;
                }
            }
            if(swap!=null)changes.merge(original.service(),swap,
                    (a,b)->a.extra().compareTo(b.extra())<=0?a:b);
        }
        List<Swap> swaps=changes.values().stream().sorted(Comparator.comparing(Swap::extra)).toList();
        BigDecimal total=minimum;
        List<Line> mix=new ArrayList<>(base);
        for(Swap swap:swaps){
            if(total.add(swap.extra()).compareTo(budget)>0)break;
            mix.set(swap.slot(),swap.offer());
            total=total.add(swap.extra());
        }
        addAlternative(plans,base,mix,total);
        for(Swap swap:swaps){
            if(plans.size()>=limit)break;
            List<Line> picks=new ArrayList<>(base);
            picks.set(swap.slot(),swap.offer());
            addAlternative(plans,base,picks,minimum.add(swap.extra()));
        }
    }

    private static void addAlternative(List<Option> plans,List<Line> base,List<Line> items,BigDecimal total){
        if(plans.stream().noneMatch(plan->plan.items().equals(items)))
            plans.add(new Option(title(base,items),total,List.copyOf(items)));
    }

    private record Candidate(BigDecimal total, int[] positions, int start) {}
    private static final Comparator<Candidate> RANK=Comparator.comparing(Candidate::total)
            .thenComparing(Candidate::positions,Arrays::compare);

    // Each path advances one offer at a time, in nondecreasing slot order. Every index
    // vector has exactly one such path. Sorted prices make the queue cheapest-first,
    // and an over-budget branch can never become affordable. No product enumeration.
    private static void alternatives(List<List<Line>> groups,BigDecimal budget,List<Line> base,
                                     BigDecimal minimum,List<Option> plans,int limit){
        PriorityQueue<Candidate> queue=new PriorityQueue<>(RANK);
        Set<List<Line>> seen=new HashSet<>();
        for(Option option:plans)seen.add(option.items());
        queue.add(new Candidate(minimum,new int[groups.size()],0));
        while(!queue.isEmpty()){
            Candidate next=queue.remove();
            List<Line> items=new ArrayList<>(groups.size());
            for(int i=0;i<groups.size();i++)items.add(groups.get(i).get(next.positions()[i]));
            // Index vectors in this queue are unique. Only the initial special picks can repeat.
            if(!seen.contains(items))plans.add(new Option(title(base,items),next.total(),List.copyOf(items)));
            if(plans.size()>=limit)return;
            for(int i=next.start();i<groups.size();i++){
                var group=groups.get(i);
                int position=next.positions()[i]+1;
                if(position>=group.size())continue;
                BigDecimal total=next.total().subtract(items.get(i).amount()).add(group.get(position).amount());
                if(total.compareTo(budget)>0)continue;
                int[] indices=next.positions().clone();
                indices[i]=position;
                queue.add(new Candidate(total,indices,i));
            }
        }
    }

    static String title(List<Line> base,List<Line> items){
        Set<String> changed=new LinkedHashSet<>();
        for(int i=0;i<base.size();i++){
            if(!base.get(i).equals(items.get(i)))changed.add(items.get(i).service());
        }
        if(changed.isEmpty())return "Lowest estimate";
        if(changed.size()>1)return changed.size()+" alternative offers";
        String category=switch(changed.iterator().next()){
            case "HALL" -> "Venue";
            case "PHOTOGRAPHER" -> "Photography";
            case "MEHENDI" -> "Mehendi";
            case "DECORATORS" -> "Décor";
            case "CATERERS" -> "Catering";
            case "MAKEUP_ARTIST" -> "Makeup";
            case "BRIDAL_SERVICES" -> "Styling";
            case "DJ" -> "DJ and sound";
            case "FLORISTS" -> "Floral";
            case "TENT" -> "Tent";
            case "FURNITURE" -> "Furniture";
            case "TRANSPORTATION" -> "Transport";
            case "ACCOMMODATION" -> "Stay";
            case "CAKES" -> "Cake";
            case "DESSERTS" -> "Dessert";
            case "EVENT_ANCHORS" -> "Anchor";
            case "PRINTING_SERVICES" -> "Printing";
            case "FIRECRACKER_SERVICES" -> "Fireworks";
            default -> "Package";
        };
        return category+" alternative";
    }

    // Keep the cheapest available choice reserved for every remaining service.
    // A distance is only used for comparison, never for billing or route length.
    private static void nearby(Request request,List<List<Line>> groups,List<Line> base,
                               BigDecimal minimum,List<Option> plans){
        List<Line> picks=new ArrayList<>(base);
        BigDecimal total=minimum;
        for(int i=0;i<groups.size();i++){
            BigDecimal others=total.subtract(base.get(i).amount());
            Line choice=base.get(i);
            for(Line candidate:groups.get(i)){
                if(others.add(candidate.amount()).compareTo(request.budget())>0)break;
                if(candidate.distanceMetres()!=null && (choice.distanceMetres()==null
                        || candidate.distanceMetres()<choice.distanceMetres()))choice=candidate;
            }
            picks.set(i,choice);
            total=others.add(choice.amount());
        }
        if(plans.stream().noneMatch(p->p.items().equals(picks)))
            plans.add(new Option("Nearby providers",total,List.copyOf(picks)));
    }

    // A priority alternative changes only the chosen service. Don't mark the same
    // package at a more expensive vendor as a different level of coverage.
    private static void prioritize(Request request,List<List<Line>> groups,List<Line> base,
                                   BigDecimal minimum,List<Option> plans){
        String priority=PlanRates.answer(request,request.questionnaireId()+".priority","");
        String category=switch(priority){
            case "Food" -> request.services().contains("CATERERS")?"CATERERS":request.services().contains("DESSERTS")?"DESSERTS":"CAKES";
            case "Venue" -> "HALL";
            case "Photography" -> "PHOTOGRAPHER";
            case "Decoration" -> request.services().contains("DECORATORS")?"DECORATORS":"FLORISTS";
            case "Guest comfort" -> request.services().contains("ACCOMMODATION")?"ACCOMMODATION":
                    request.services().contains("HALL")?"HALL":request.services().contains("TRANSPORTATION")?"TRANSPORTATION":"TENT";
            default -> "";
        };
        if(category.isEmpty())return;
        BigDecimal total=minimum;
        List<Line> picks=new ArrayList<>(base);
        for(int i=0;i<base.size();i++){
            Line original=base.get(i);
            if(!original.service().equals(category))continue;
            BigDecimal others=total.subtract(original.amount());
            for(Line candidate:groups.get(i)){
                if(others.add(candidate.amount()).compareTo(request.budget())>0)break;
                if(candidate.label().equalsIgnoreCase(original.label()) || candidate.amount().compareTo(original.amount())<=0)continue;
                picks.set(i,candidate);
                total=others.add(candidate.amount());
                break;
            }
        }
        if(!picks.equals(base))plans.add(new Option(priority+" priority",total,List.copyOf(picks)));
    }
}
