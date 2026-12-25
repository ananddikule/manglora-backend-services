package com.janmeterai.service.mangalora_services.serviceimpl;

import com.janmeterai.service.mangalora_services.serviceimpl.ExploreService.Listing;
import java.text.Normalizer;
import java.util.*;
import java.util.regex.Pattern;

/** One read-only index per public city snapshot. Query state belongs to the caller. */
final class ProviderSearchIndex {
    record Result(List<Listing> items, int total, boolean hasMore, Map<String,Integer> categories) {}

    private static final Map<String,String> ALIASES=Map.ofEntries(
        Map.entry("HALL","halls venue venues banquet marriage wedding lawn lawns garden mangal karyalay मंगल कार्यालय हॉल लॉन"),
        Map.entry("PHOTOGRAPHER","photographers photography photos camera photo video videography videographer फोटो फोटोग्राफर"),
        Map.entry("MEHENDI","mehndi mehandi henna artist artists मेहंदी मेंदी"),
        Map.entry("DECORATORS","decorator decoration decorations decor सजावट डेकोरेटर"),
        Map.entry("CATERERS","catering caterer food meal meals pangat केटरर्स केटरिंग भोजन"),
        Map.entry("MAKEUP_ARTIST","makeupartist make up artists beautician salon parlour मेकअप"),
        Map.entry("BRIDAL_SERVICES","bride groom bridegroom dressing styling draping bridalwear वर वधू"),
        Map.entry("DJ","djs sound music audio speakers djsound डीजे साउंड"),
        Map.entry("FLORISTS","florist flowers floral garland mala फुलवाला फुले"),
        Map.entry("TENT","tents mandap shamiana pandal मंडप तंबू"),
        Map.entry("FURNITURE","sofa bed table chairs फर्निचर"),
        Map.entry("TRANSPORTATION","transport travel vehicles cars bus taxi travels वाहतूक ट्रॅव्हल्स"),
        Map.entry("ACCOMMODATION","hotel hotels rooms stay resort lodge lodging हॉटेल निवास"),
        Map.entry("CAKES","cake bakery baker bakes केक बेकरी"),
        Map.entry("DESSERTS","dessert mithai sweets sweet icecream मिठाई"),
        Map.entry("EVENT_ANCHORS","anchor eventanchor emcee mc host anchoring सूत्रसंचालक अँकर"),
        Map.entry("PRINTING_SERVICES","printer printers print invitation invitations cards posters banner flex छपाई प्रिंटिंग"),
        Map.entry("FIRECRACKER_SERVICES","firecrackers crackers fire works fireworks फटाके आतिषबाजी")
    );
    private static final Pattern ACCENTS=Pattern.compile("\\p{InCombiningDiacriticalMarks}+");
    private static final Pattern SEPARATORS=Pattern.compile("[^\\p{L}\\p{M}\\p{N}]+");
    private static final Pattern INITIALS=Pattern.compile("\\b(?:[a-z] )+[a-z]\\b");
    private static final int NAME=50, CATEGORY=40, OFFERING=25, LOCALITY=15;
    private static final Set<String> SHRI=Set.of("shri","shree","sri","sree","श्री");
    private record Document(Listing card,String name,String joined,int category) {}
    private record Hit(int index,int weight) {}
    private record Ranked(Listing listing,int score) {}

    // A category gets a single set of postings shared by every provider in it.
    private final List<Document> documents;
    private final NavigableMap<String,List<Hit>> terms=new TreeMap<>();
    private final NavigableMap<String,List<Hit>> categoryTerms=new TreeMap<>();
    private final int slots;

    ProviderSearchIndex(List<Listing> listings){
        Map<String,Integer> categories=new HashMap<>();
        documents=new ArrayList<>(listings.size());
        for(Listing card:listings){
            int category=categories.computeIfAbsent(card.service(),key->{
                int index=listings.size()+categories.size();
                index(normalize(key+" "+ALIASES.getOrDefault(key,"")),index,CATEGORY,false);
                return index;
            });
            String name=normalize(card.name());
            if(card.demo() && name.endsWith(" demo"))name=name.substring(0,name.length()-5);
            documents.add(new Document(card,name,name.replace(" ",""),category));
        }
        slots=documents.size()+categories.size();
        // A stable tie break prevents providers moving across pages after a cache rebuild.
        documents.sort(Comparator.comparing(Document::name).thenComparing(d->d.card.service())
                .thenComparing(d->d.card.id()));
        for(int i=0;i<documents.size();i++){
            Document doc=documents.get(i);
            index(doc.name,i,NAME,true);
            for(String item:doc.card.offerings())index(normalize(item),i,OFFERING,true);
            index(normalize(doc.card.address()),i,LOCALITY,false);
        }
    }

    private static String normalize(String input){
        if(input==null || input.isBlank())return "";
        String text=Normalizer.normalize(input.toLowerCase(Locale.ROOT),Normalizer.Form.NFKD);
        text=SEPARATORS.matcher(ACCENTS.matcher(text).replaceAll("")).replaceAll(" ").strip();
        // Treat "D.J." and "A B C" as single terms without dropping Marathi vowel signs.
        return INITIALS.matcher(text).replaceAll(match->match.group().replace(" ",""));
    }

    private void index(String phrase,int index,int weight,boolean join){
        if(phrase.isEmpty())return;
        String[] words=phrase.split(" ");
        for(String word:words)add(word,index,weight);
        if(join && words.length>1){
            add(phrase.replace(" ",""),index,weight-5);
            if(weight==NAME){
                StringBuilder initials=new StringBuilder();
                for(String word:words)initials.appendCodePoint(word.codePointAt(0));
                add(initials.toString(),index,LOCALITY);
            }
        }
    }

    private void add(String term,int index,int weight){
        var vocabulary=weight==CATEGORY?categoryTerms:terms;
        List<Hit> hits=vocabulary.computeIfAbsent(term,unused->new ArrayList<>());
        // Name, offerings and address are indexed in descending weight.
        if(hits.isEmpty() || hits.get(hits.size()-1).index!=index)hits.add(new Hit(index,weight));
    }

    Result search(String query,Set<String> services,int offset,int limit){
        String normalized=normalize(query);
        if(normalized.isEmpty() && query!=null && !query.isBlank())
            return new Result(List.of(),0,false,Map.of());
        String joined=normalized.replace(" ","");
        int[] scores=new int[documents.size()];
        if(!normalized.isEmpty()){
            Set<String> words=new LinkedHashSet<>(Arrays.asList(normalized.split(" ")));
            if(words.size()>1)words.removeAll(Set.of("and","in","the","service","services","providers"));
            if(words.isEmpty() || words.size()>12)return new Result(List.of(),0,false,Map.of());
            int[] best=new int[slots];
            int[][] distance=new int[3][35];
            for(String word:words){
                Arrays.fill(best,0);
                match(word,best,distance);
                for(int i=0;i<documents.size();i++){
                    if(scores[i]<0)continue;
                    int value=Math.max(best[i],best[documents.get(i).category]);
                    scores[i]=value==0?-1:scores[i]+value;
                }
            }
        }
        Map<String,Integer> facets=new TreeMap<>();
        List<Ranked> matches=new ArrayList<>();
        for(int i=0;i<documents.size();i++){
            Document doc=documents.get(i);
            int score=scores[i];
            if(!normalized.isEmpty()){
                if(doc.name.equals(normalized))score=3000;
                else if(doc.joined.equals(joined))score=2900;
                else if(doc.joined.startsWith(joined))score=Math.max(0,score)+160;
            }
            if(score<0)continue;
            String key=doc.card.service();
            facets.merge(key,1,Integer::sum);
            if(services.isEmpty() || services.contains(key))matches.add(new Ranked(doc.card,score));
        }
        matches.sort(Comparator.comparingInt(Ranked::score).reversed());
        int start=Math.min(offset,matches.size());
        int end=start+Math.min(limit,matches.size()-start);
        return new Result(matches.subList(start,end).stream().map(Ranked::listing).toList(),
                matches.size(),end<matches.size(),facets);
    }

    private void match(String word,int[] best,int[][] distance){
        // A misspelled category can be an exact match in an unrelated business name.
        // Probe both vocabularies first so the literal matches still outrank corrections.
        boolean listing=prefix(terms,word,best);
        boolean category=prefix(categoryTerms,word,best);
        if(SHRI.contains(word)){
            for(String spelling:SHRI)apply(terms.getOrDefault(spelling,List.of()),70,best);
            return;
        }
        int length=word.length();
        if(length<4 || length>32 || Character.isDigit(word.charAt(0)))return;
        if(!category)similar(categoryTerms,word,best,distance,listing);
        if(!listing && !category)similar(terms,word,best,distance,false);
    }

    private static boolean prefix(NavigableMap<String,List<Hit>> vocabulary,String word,int[] best){
        boolean found=false;
        for(var entry:vocabulary.tailMap(word,true).entrySet()){
            if(!entry.getKey().startsWith(word))break;
            found=true;
            apply(entry.getValue(),entry.getKey().equals(word)?100:80,best);
        }
        return found;
    }

    private static void similar(Map<String,List<Hit>> vocabulary,String word,int[] best,
                                int[][] distance,boolean literalMatch){
        int length=word.length();
        int budget=length>=7?2:1;
        for(var entry:vocabulary.entrySet()){
            String term=entry.getKey();
            if(Math.abs(term.length()-length)>budget)continue;
            // Avoid turning a genuine short name such as Mall into a category like Hall.
            if(literalMatch && length<=5 && word.charAt(0)!=term.charAt(0))continue;
            int edits=edits(word,term,budget,distance);
            if(edits<=budget)apply(entry.getValue(),60-15*edits,best);
        }
    }

    private static void apply(List<Hit> hits,int relevance,int[] best){
        for(Hit hit:hits)best[hit.index]=Math.max(best[hit.index],relevance+hit.weight);
    }

    // Banded edit distance with adjacent transpositions. Three rows are reused per request.
    private static int edits(String a,String b,int budget,int[][] rows){
        int[] older=rows[0],prev=rows[1],row=rows[2];
        for(int j=0;j<=b.length();j++)prev[j]=j;
        for(int i=1;i<=a.length();i++){
            int first=Math.max(1,i-budget),last=Math.min(b.length(),i+budget);
            row[first-1]=i;
            int minimum=i;
            for(int j=first;j<=last;j++){
                int value=Math.min(prev[j]+1,row[j-1]+1);
                value=Math.min(value,prev[j-1]+(a.charAt(i-1)==b.charAt(j-1)?0:1));
                if(i>1 && j>1 && a.charAt(i-1)==b.charAt(j-2) && a.charAt(i-2)==b.charAt(j-1))
                    value=Math.min(value,older[j-2]+1);
                minimum=Math.min(minimum,value);
                row[j]=value;
            }
            if(minimum>budget)return budget+1;
            if(last<b.length())row[last+1]=budget+1;
            int[] swap=older;older=prev;prev=row;row=swap;
        }
        return prev[b.length()];
    }
}
