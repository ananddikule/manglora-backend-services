package com.janmeterai.service.mangalora_services.serviceimpl;

import java.util.*;
import java.util.regex.Pattern;
import com.janmeterai.service.mangalora_services.serviceimpl.Questionnaires.Question;

/** Never infer a diet, serving time or venue setting merely from an event name. */
final class PlannerPreferences {
    private PlannerPreferences(){}

    private static boolean mentions(String text,String words){
        return Pattern.compile("(?<![\\p{L}\\p{M}])(?:"+words+")(?![\\p{L}\\p{M}])").matcher(text).find();
    }

    static void explicit(String description,Map<String,Question> questions,Map<String,List<String>> answers){
        String text=description.toLowerCase(Locale.ROOT);
        // Unclear or negated requests should be clarified with the customer.
        if(mentions(text,"no|not|without|exclude|नको|नाही|नहीं|मत"))return;

        List<String> meals=new ArrayList<>();
        if(mentions(text,"breakfast|नाश्ता|नाश्ते|न्याहारी"))meals.add("Breakfast");
        if(mentions(text,"lunch|लंच|दुपारचे|दुपारचं|दोपहर"))meals.add("Lunch");
        if(mentions(text,"snacks?|अल्पोपहार|स्नॅक्स"))meals.add("Snacks");
        if(mentions(text,"dinner|डिनर|रात्रीचे|रात्रीचं|रात का खाना"))meals.add("Dinner");
        include(questions,answers,"caterers.meals",meals);

        String meat="non[ -]?veg(?:etarian)?|मांसाहारी|नॉनव्हेज|नॉनवेज|मांसाहार";
        boolean nonVeg=mentions(text,meat);
        boolean veg=mentions(text.replaceAll(meat," "),"veg(?:etarian)?|शाकाहारी|व्हेज|वेज|शाकाहार");
        boolean jain=mentions(text,"jain|जैन");
        List<String> diets=new ArrayList<>();
        if(veg)diets.add("Vegetarian");
        if(nonVeg)diets.add("Non-vegetarian");
        if(jain)diets.add("Jain");
        include(questions,answers,"caterers.food",diets);

        boolean indoor=mentions(text,"indoors?|indoor hall|इनडोअर|इनडोर|बंद हॉल");
        boolean outdoor=mentions(text,"outdoors?|lawn|outdoor venue|आउटडोअर|आउटडोर|लॉन|खुले मैदान");
        Question setting=questions.get("hall.setting");
        if(indoor && outdoor && setting!=null && setting.type().equals("MULTI"))
            include(questions,answers,"hall.setting",List.of("Indoor","Outdoor"));
        else if(indoor || outdoor)include(questions,answers,"hall.setting",
                    List.of(indoor && outdoor?"Indoor + outdoor":indoor?"Indoor":"Outdoor"));
    }

    static boolean explicitOnly(String key){
        // A billable add-on needs the customer's own chip selection.
        return key.equals("caterers.food") || key.equals("caterers.meals") || key.equals("hall.setting")
                || key.equals("florists.extras");
    }
    static boolean supported(Question question,String value,String evidence){
        String lower=evidence.toLowerCase(Locale.ROOT);
        if(question.type().equals("NUMBER"))return lower.contains(value);
        return Arrays.stream(value.toLowerCase(Locale.ROOT).split(" +"))
                .anyMatch(word->word.length()>=2 && !word.equals("no") && mentions(lower,Pattern.quote(word)));
    }
    private static void include(Map<String,Question> questions,Map<String,List<String>> answers,String key,List<String> values){
        Question q=questions.get(key);
        if(q!=null && Questionnaires.validAnswer(q,values))answers.put(key,values);
    }
}
