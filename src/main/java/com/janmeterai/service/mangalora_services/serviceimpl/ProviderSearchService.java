package com.janmeterai.service.mangalora_services.serviceimpl;

import java.util.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

/** Search only the same public, city-scoped cards that Explore can show. */
@Service
public class ProviderSearchService {
    private static final Logger log=LoggerFactory.getLogger(ProviderSearchService.class);
    public record Page(List<ExploreService.Listing> items,int total,boolean hasMore,Map<String,Integer> categories) {}
    public record TopCategories(List<String> categories,boolean popular) {}
    private static final int TOP_LIMIT=6;
    private static final Page EMPTY=new Page(List.of(),0,false,Map.of());
    private final ExploreService explore;
    private final ObjectMapper json;
    private final SearchPopularity popularity;
    private final Map<String,IndexEntry> indexes=new LinkedHashMap<>(8,.75f,true);
    private int retainedBytes;
    private static final int MAX_CITY_INDEXES=8, MAX_SOURCE_BYTES=6*1024*1024;

    public ProviderSearchService(ExploreService explore,ObjectMapper json,SearchPopularity popularity){
        this.explore=explore;
        this.json=json;
        this.popularity=popularity;
    }

    public TopCategories top(String city,String state){
        var available=explore.feed(city,state).categoryCounts();
        if(available.isEmpty())return new TopCategories(List.of(),false);
        var top=rankedCategories(city,state).stream()
                .filter(available::containsKey).limit(TOP_LIMIT).toList();
        if(!top.isEmpty())return new TopCategories(top,true);
        // Before the first searches, suggest categories with the widest local choice.
        // Keep these separate so they are never presented as actual search rankings.
        var suggestions=available.keySet().stream()
                .sorted(Comparator.<String>comparingInt(available::get).reversed().thenComparing(String::compareTo))
                .limit(TOP_LIMIT).toList();
        return new TopCategories(suggestions,false);
    }

    // Only the optional ranking may fail open. Public feed access and city validation
    // must succeed before we can suggest any categories.
    private List<String> rankedCategories(String city,String state){
        try{
            return popularity.ranked(ExploreService.cityKey(city),ExploreService.region(state));
        }catch(DataAccessException error){
            Throwable cause=error.getMostSpecificCause();
            log.warn("Search rankings unavailable ({}). Showing local suggestions. Check Liquibase "
                    +"changeset 066-search-popularity and read access to search_category_daily.",
                    cause instanceof java.sql.SQLException sql ? "SQLSTATE "+sql.getSQLState()
                            :error.getClass().getSimpleName());
            return List.of();
        }
    }

    public void recordSelection(String city,String state,String service){
        String category=ExploreService.serviceKey(service);
        if(!explore.feed(city,state).categoryCounts().containsKey(category))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Category unavailable in this city");
        popularity.record(ExploreService.cityKey(city),ExploreService.region(state),category);
    }

    public Page search(String city,String state,String query,List<String> services,int offset,int limit){
        if(query.length()>100 || offset<0 || limit<1 || limit>50 || services.size()>DashboardService.TABLES.size())
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        Set<String> selected=new HashSet<>();
        for(String key:services)selected.add(ExploreService.serviceKey(key));
        if(query.isBlank() && selected.isEmpty()){
            ExploreService.validateCity(city,state);
            return EMPTY;
        }

        // The feed checks the indexed city revision inside its own short transaction.
        // Once it returns there is no database connection held during fuzzy matching.
        ExploreService.Feed feed=explore.feed(city,state);
        var result=indexFor(feed).get(feed,json).search(query.strip(),selected,offset,limit);
        return new Page(result.items(),result.total(),result.hasMore(),result.categories());
    }

    // A change to any public listing, photo or rating produces a new validator. No
    // customer query, precise location, account details or user preferences are cached.
    private synchronized IndexEntry indexFor(ExploreService.Feed feed){
        IndexEntry entry=indexes.get(feed.etag());
        if(entry!=null)return entry;
        entry=new IndexEntry(feed.body().length);
        if(entry.bytes<=MAX_SOURCE_BYTES){
            indexes.put(feed.etag(),entry);
            retainedBytes+=entry.bytes;
            while(indexes.size()>MAX_CITY_INDEXES || retainedBytes>MAX_SOURCE_BYTES)
                retainedBytes-=indexes.remove(indexes.keySet().iterator().next()).bytes;
        }
        return entry;
    }

    private static final class IndexEntry {
        private final int bytes;
        private ProviderSearchIndex index;
        IndexEntry(int bytes){this.bytes=bytes;}
        // Build each public index just once without blocking searches in other cities.
        synchronized ProviderSearchIndex get(ExploreService.Feed feed,ObjectMapper json){
            if(index==null)index=new ProviderSearchIndex(Arrays.asList(
                    json.readValue(feed.body(),ExploreService.Listing[].class)));
            return index;
        }
    }
}
