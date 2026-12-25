package com.janmeterai.service.mangalora_services.serviceimpl;

import com.janmeterai.service.mangalora_services.serviceimpl.ExploreService.Listing;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ProviderSearchIndexTests {
    private static Listing card(String service,String name,String... offerings){
        return new Listing(UUID.randomUUID(),service,name,"Omerga","Market Road",List.of(offerings),
                true,false,null,null,"","",0,true,0,0);
    }

    private static List<Listing> search(ProviderSearchIndex index,String text){
        return index.search(text,Set.of(),0,40).items();
    }

    @Test void everyServiceHasSearchableAliases(){
        Map<String,String> examples=Map.ofEntries(
            Map.entry("HALL","venue"),Map.entry("PHOTOGRAPHER","photografer"),
            Map.entry("MEHENDI","mehandi"),Map.entry("DECORATORS","decoraters"),
            Map.entry("CATERERS","catering"),Map.entry("MAKEUP_ARTIST","make up artist"),
            Map.entry("BRIDAL_SERVICES","Bride & Groom"),Map.entry("DJ","D.J. and Sound"),
            Map.entry("FLORISTS","flowers"),Map.entry("TENT","shamiana"),
            Map.entry("FURNITURE","furnture"),Map.entry("TRANSPORTATION","travel"),
            Map.entry("ACCOMMODATION","accomodation"),Map.entry("CAKES","cackes"),
            Map.entry("DESSERTS","deserts"),Map.entry("EVENT_ANCHORS","emcee"),
            Map.entry("PRINTING_SERVICES","invitation cards"),Map.entry("FIRECRACKER_SERVICES","fireworks"));
        assertEquals(DashboardService.TABLES.keySet(),examples.keySet());
        var index=new ProviderSearchIndex(examples.keySet().stream().map(s->card(s,"Example")).toList());
        examples.forEach((service,query)->{
            assertEquals(service,search(index,query).get(0).service(),query);
            assertTrue(search(index,service).stream().anyMatch(item->item.service().equals(service)),service);
        });
    }

    @Test void providerSpellingWhitespaceAndInitials(){
        Listing hall=card("HALL","Parijat Celebration Hall"), photos=card("PHOTOGRAPHER","A.B.C. Studio");
        var index=new ProviderSearchIndex(List.of(hall,photos));
        for(String word:List.of("parijta","PARIJAAT","pari jat","parijatcele","PCH","parijat cele"))
            assertEquals(List.of(hall),search(index,word),word);
        for(String word:List.of("abc","A B C","a.b.c. stu","aBcStudio"))
            assertEquals(List.of(photos),search(index,word),word);
    }

    @Test void literalNameOrOfferingDoesNotSuppressCategoryCorrection(){
        Listing exact=card("PRINTING_SERVICES","Photografer"),
                offering=card("TENT","City Tent","Photografer booth"),
                actual=card("PHOTOGRAPHER","Sunrise Studio");
        var index=new ProviderSearchIndex(List.of(actual,offering,exact));
        assertEquals(List.of(exact,offering,actual),search(index,"photografer"));
        assertEquals(List.of(actual),index.search("photografer",Set.of("PHOTOGRAPHER"),0,20).items());
    }

    @Test void shriVariantsFindOneAnotherWithoutBeatingAnExactName(){
        Listing shri=card("HALL","Shri Ganesh"),shree=card("HALL","Shree Ganesh");
        var index=new ProviderSearchIndex(List.of(shri,shree));
        assertEquals(List.of(shree,shri),search(index,"Shree Ganesh"));
        assertEquals(List.of(shri,shree),search(index,"Shri Ganesh"));
        assertEquals(2,search(index,"Sri Ganesh").size());
        assertEquals(2,search(index,"श्री Ganesh").size());
    }

    @Test void shortBusinessNamesDoNotAccidentallyBecomeCategories(){
        Listing named=card("DJ","Mall");
        assertEquals(List.of(named),search(new ProviderSearchIndex(List.of(named,card("HALL","Forest"))),"mall"));
    }

    @Test void exactNameBeatsPrefixThenOfferingsAndLocality(){
        Listing exact=card("CAKES","Márket"), prefix=card("DECORATORS","Market Art"),
                tags=card("DJ","Live Music","Market"),locality=card("HALL","Venue");
        var index=new ProviderSearchIndex(List.of(locality,tags,prefix,exact));
        assertEquals(List.of(exact,prefix,tags,locality),search(index,"market"));
    }

    @Test void allWordsCanMatchDifferentPublicFields(){
        Listing first=card("PHOTOGRAPHER","Parijat Studio","Candid portraits"),
                second=card("HALL","Parijat Lawn"), third=card("PHOTOGRAPHER","West Studio");
        var index=new ProviderSearchIndex(List.of(second,third,first));
        assertEquals(List.of(first),search(index,"parijta photografer"));
        assertEquals(List.of(first),search(index,"candid photos in market"));
        assertEquals(List.of(first),search(index,"parijat portrait"));
        assertTrue(search(index,"parijat nonexistent").isEmpty());
    }

    @Test void localLanguageAccentsAndShortWordsArePreserved(){
        Listing artist=card("MEHENDI","सई"), dj=card("DJ","Café Beat"), other=card("HALL","DK");
        var index=new ProviderSearchIndex(List.of(artist,dj,other));
        assertEquals(List.of(artist),search(index,"सई मेहंदी"));
        assertEquals(List.of(dj),search(index,"cafe"));
        assertEquals(List.of(dj),search(index,"dj"));
        assertTrue(search(index,"dz").isEmpty());
        assertTrue(search(index,"-- *%").isEmpty());
    }

    @Test void categoryUnionHasStablePagesAndUnfilteredFacets(){
        Listing a=card("DJ","Parijat A"),b=card("HALL","Parijat B"),c=card("TENT","Parijat C");
        Set<String> filter=Set.of("DJ","HALL");
        for(var rows:List.of(List.of(a,b,c),List.of(c,b,a))){
            var index=new ProviderSearchIndex(rows);
            var first=index.search("parijat",filter,0,1);
            assertEquals(2,first.total());
            assertEquals(List.of(a),first.items());
            assertTrue(first.hasMore());
            assertEquals(Map.of("DJ",1,"HALL",1,"TENT",1),first.categories());
            var second=index.search("parijat",filter,1,1);
            assertEquals(List.of(b),second.items());
            assertFalse(second.hasMore());
            assertEquals(List.of(a,b),index.search("",filter,0,10).items());
            assertTrue(index.search("parijat",filter,Integer.MAX_VALUE,10).items().isEmpty());
        }
    }
}
