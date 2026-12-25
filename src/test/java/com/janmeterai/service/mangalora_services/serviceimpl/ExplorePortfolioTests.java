package com.janmeterai.service.mangalora_services.serviceimpl;

import com.janmeterai.service.mangalora_services.model.HallProfile.Data;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ExplorePortfolioTests {
    private final String photo="photo:"+UUID.randomUUID();
    private final String other="https://cdn.example.org/public";

    private ExploreService.Listing card(Map<String,String> flags,Map<String,List<String>> albums,String... images) {
        var fields=new HashMap<>(flags);
        fields.put("Business name","Studio");
        fields.put("City / village","Omerga");
        Data safe=PublicProfileData.publish("HALL",new Data(fields,albums,List.of(),List.of(images)));
        return ExploreService.listing("HALL",UUID.randomUUID(),false,safe);
    }

    @Test void keepsPublishedCoverAndTreatsTheLogoIndependently(){
        var result=card(Map.of(),Map.of("Cover image",List.of(photo),"Business logo",List.of(other)),other);
        assertTrue(result.mediaResolved());
        assertEquals(photo,result.cover());
        assertEquals(other,result.avatar());
        var fallback=card(Map.of(),Map.of("Portfolio",List.of(other)),photo);
        assertEquals(photo,fallback.cover());
        assertEquals("",fallback.avatar());
        assertEquals(other,card(Map.of(),Map.of("Portfolio",List.of(other))).cover());
    }

    @Test void skipsPrivateReferencesHiddenPortfolioAndDisabledItems(){
        for (String flag:List.of("Active","Visible","Published","Customer visibility","Show to customers",
                "Approved","Private","Hidden")) {
            String value=Set.of("Private","Hidden").contains(flag)?"true":"false";
            assertEquals("",card(Map.of("Portfolio/"+flag,value),Map.of("Portfolio",List.of(other)),photo).cover(),flag);
            assertEquals(other,card(Map.of("a/"+flag,value),Map.of("a",List.of(photo)),photo,other).cover(),flag);
        }
        assertEquals(other,card(Map.of(),Map.of("Insurance",List.of(photo)),photo,other).cover());
    }

    @Test void skipsInvalidSourcesAndKnownClips(){
        var result=card(Map.of("Featured video","https://cdn.example.org/reel"),
                Map.of("Cover image",List.of("file:///private","demo:royal"),"Videos",List.of(other)),
                "https://cdn.example.org/film.mp4?sig=1","https://youtu.be/video","https://cdn.example.org/reel",
                "http://example.org/private","https://wa.me/1234567890","photo:invalid",other,photo);
        assertEquals(photo,result.cover());
    }
}
