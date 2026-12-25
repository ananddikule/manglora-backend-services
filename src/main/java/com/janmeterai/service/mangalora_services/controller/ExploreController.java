package com.janmeterai.service.mangalora_services.controller;

import com.janmeterai.service.mangalora_services.serviceimpl.ExploreService;
import com.janmeterai.service.mangalora_services.serviceimpl.ProviderSearchService;
import java.util.List;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.context.request.WebRequest;

@RestController
@RequestMapping("/api/explore")
public class ExploreController {
    private final ExploreService explore;
    private final ProviderSearchService search;

    public ExploreController(ExploreService explore,ProviderSearchService search) {
        this.explore = explore;
        this.search = search;
    }

    @GetMapping("/search/top")
    ResponseEntity<ProviderSearchService.TopCategories> top(
            @RequestParam String city,@RequestParam(defaultValue="") String state) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(search.top(city,state));
    }

    @PostMapping("/search/selection")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void recordSelection(@RequestParam String city,@RequestParam(defaultValue="") String state,
                         @RequestParam String service) {
        search.recordSelection(city,state,service);
    }

    @GetMapping("/search")
    ResponseEntity<ProviderSearchService.Page> search(
            @RequestParam String city,@RequestParam(defaultValue="") String state,
            @RequestParam(defaultValue="") String q,@RequestParam(required=false) List<String> service,
            @RequestParam(defaultValue="0") int offset,@RequestParam(defaultValue="20") int limit) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(search.search(city,state,q,service==null?List.of():service,offset,limit));
    }

    @GetMapping
    ResponseEntity<byte[]> listings(WebRequest request, @RequestParam String city, @RequestParam(defaultValue="") String state,
            @RequestParam(required=false) String service,
            @RequestHeader(name=HttpHeaders.ACCEPT_ENCODING,defaultValue="") String encodings) {
        var feed = explore.feed(city,state,service);
        // Check the validator before applying any body-specific headers to a 304.
        boolean unchanged = request.checkNotModified(feed.etag());
        var response = ResponseEntity.status(unchanged ? HttpStatus.NOT_MODIFIED : HttpStatus.OK)
                .cacheControl(CacheControl.noCache().cachePrivate())
                .varyBy(HttpHeaders.AUTHORIZATION,HttpHeaders.ACCEPT_ENCODING)
                .eTag(feed.etag());
        if (unchanged) return response.build();
        response.contentType(MediaType.APPLICATION_JSON);
        if (feed.gzip()!=null && acceptsGzip(encodings))
            return response.header(HttpHeaders.CONTENT_ENCODING,"gzip").body(feed.gzip());
        return response.body(feed.body());
    }

    private static boolean acceptsGzip(String encodings) {
        for (String coding : encodings.split(",")) {
            String[] parts = coding.trim().split(";",2);
            if (!parts[0].trim().equalsIgnoreCase("gzip")) continue;
            if (parts.length==1) return true;
            String[] param = parts[1].trim().split("=",2);
            if (param.length!=2 || !param[0].trim().equalsIgnoreCase("q")) continue;
            try {
                double q = Double.parseDouble(param[1]);
                return q>0 && q<=1;
            } catch (NumberFormatException invalid) {
                return false;
            }
        }
        return false;
    }
}
