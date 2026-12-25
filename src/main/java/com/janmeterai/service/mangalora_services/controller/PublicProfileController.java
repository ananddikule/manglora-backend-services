package com.janmeterai.service.mangalora_services.controller;

import com.janmeterai.service.mangalora_services.serviceimpl.PublicProfileService;
import com.janmeterai.service.mangalora_services.serviceimpl.PublicProfileService.Profile;
import com.janmeterai.service.mangalora_services.serviceimpl.ProviderReviews.Page;
import com.janmeterai.service.shared.UserEntity;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping("/api/explore")
public class PublicProfileController {
    private final PublicProfileService profiles;

    public PublicProfileController(PublicProfileService profiles) {
        this.profiles = profiles;
    }

    @GetMapping("/{service}/{id}")
    ResponseEntity<Profile> profile(@AuthenticationPrincipal UserEntity viewer,
                                    @PathVariable String service, @PathVariable UUID id,
                                    @RequestParam String city, @RequestParam(defaultValue="") String state) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(profiles.profile(service,id,city,state,viewer==null?null:viewer.getId()));
    }

    @GetMapping("/{service}/{id}/reviews")
    ResponseEntity<Page> reviews(@AuthenticationPrincipal UserEntity viewer,
                                 @PathVariable String service,@PathVariable UUID id,
                                 @RequestParam(defaultValue="0") int offset){
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(profiles.reviews(service,id,viewer==null?null:viewer.getId(),offset));
    }

    @PostMapping("/{service}/{id}/reviews")
    ResponseEntity<Page> addReview(@AuthenticationPrincipal UserEntity viewer,
                                   @PathVariable String service,@PathVariable UUID id,
                                   @RequestBody JsonNode input){
        if(viewer==null)throw new ResponseStatusException(FORBIDDEN);
        JsonNode rating=input.path("rating"),comment=input.path("comment");
        if(!rating.isIntegralNumber() || !rating.canConvertToInt()
                || !(comment.isMissingNode() || comment.isNull() || comment.isString()))
            throw new ResponseStatusException(BAD_REQUEST);
        return ResponseEntity.status(CREATED).cacheControl(CacheControl.noStore())
                .body(profiles.addReview(service,id,viewer.getId(),rating.intValue(),
                        comment.isString()?comment.stringValue():""));
    }
}
