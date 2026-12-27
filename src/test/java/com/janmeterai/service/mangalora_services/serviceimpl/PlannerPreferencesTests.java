package com.janmeterai.service.mangalora_services.serviceimpl;

import com.janmeterai.service.mangalora_services.serviceimpl.Questionnaires.Question;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PlannerPreferencesTests {
    private final Map<String,Question> questions=Map.of(
            "hall.setting",new Question("setting","Venue","SINGLE",false,List.of("Indoor","Outdoor","Indoor + outdoor"),true),
            "caterers.food",new Question("food","Diet","SINGLE",true,List.of("Vegetarian","Non-vegetarian","Jain"),true),
            "caterers.meals",new Question("meals","Meals","MULTI",true,List.of("Breakfast","Lunch","Snacks","Dinner"),true));
    private Map<String,List<String>> parse(String text){
        Map<String,List<String>> answers=new LinkedHashMap<>();
        PlannerPreferences.explicit(text,questions,answers);
        return answers;
    }
    @Test void noInferredVenueOrMealtimeFromGenericMarathiDescription(){
        assertEquals(Map.of("caterers.food",List.of("Vegetarian")),parse("हॉल, शाकाहारी जेवण, फोटोग्राफर आणि गाडी पाहिजे."));
        assertEquals(Map.of("caterers.food",List.of("Vegetarian"),"caterers.meals",List.of("Dinner")),
            parse("हॉल और शाकाहारी डिनर चाहिए।"));
    }
    @Test void explicitOptionsAndAmbiguousMeals(){
        var values=parse("Indoor hall and lawn with non-veg lunch and dinner");
        assertEquals(List.of("Indoor + outdoor"),values.get("hall.setting"));
        assertEquals(List.of("Non-vegetarian"),values.get("caterers.food"));
        assertEquals(List.of("Lunch","Dinner"),values.get("caterers.meals"));
        assertTrue(parse("vegetarian and non-vegetarian").isEmpty());
        assertTrue(parse("No dinner needed").isEmpty());
    }
    @Test void genericServiceCannotJustifySpecificStyle(){
        var q=new Question("style","Style","SINGLE",false,List.of("Traditional photos"),false);
        assertFalse(PlannerPreferences.supported(q,"Traditional photos","photographer"));
        assertTrue(PlannerPreferences.supported(q,"Traditional photos","Traditional photography"));
    }

    @Test void mixedDietsAndCombinedSpacesRetainEachExplicitPreference(){
        var current=Map.of(
                "hall.setting",new Question("setting","Venue","MULTI",false,List.of("Indoor","Outdoor","Indoor + outdoor","No preference"),true),
                "caterers.food",new Question("food","Diet","MULTI",true,List.of("Vegetarian","Non-vegetarian","Jain","No preference"),true));
        Map<String,List<String>> answers=new LinkedHashMap<>();
        PlannerPreferences.explicit("Indoor hall and outdoor lawn with veg, non-veg and Jain meals",current,answers);
        assertEquals(List.of("Indoor","Outdoor"),answers.get("hall.setting"));
        assertEquals(List.of("Vegetarian","Non-vegetarian","Jain"),answers.get("caterers.food"));
        answers.clear();
        PlannerPreferences.explicit("Non-vegetarian lunch",current,answers);
        assertEquals(List.of("Non-vegetarian"),answers.get("caterers.food"));
        assertFalse(Questionnaires.validAnswer(current.get("caterers.food"),List.of("Jain","No preference")));
        assertFalse(Questionnaires.validAnswer(current.get("hall.setting"),List.of("Indoor","Indoor + outdoor")));
        assertTrue(Questionnaires.validAnswer(current.get("hall.setting"),List.of("Indoor + outdoor")));
    }
}
