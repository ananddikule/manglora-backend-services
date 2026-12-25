package com.janmeterai.service.mangalora_services.controller;

import com.janmeterai.service.mangalora_services.serviceimpl.ProfilePhotoService;
import com.janmeterai.service.shared.UserEntity;
import com.janmeterai.service.shared.UserRole;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/profile-photos")
public class ProfilePhotoController {
    public record Uploaded(UUID id) {}

    private final ProfilePhotoService photos;

    public ProfilePhotoController(ProfilePhotoService photos) {
        this.photos = photos;
    }

    @PostMapping(value="/{service}/{profileId}",consumes=MediaType.IMAGE_JPEG_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    Uploaded upload(@PathVariable String service, @PathVariable UUID profileId, HttpServletRequest request)
            throws IOException {
        return new Uploaded(photos.upload(service,profileId,request.getContentLengthLong(),request.getInputStream()));
    }

    @GetMapping(value="/{photoId}",produces=MediaType.IMAGE_JPEG_VALUE)
    ResponseEntity<byte[]> photo(@PathVariable UUID photoId, @RequestParam(required=false) String size,
                                 @AuthenticationPrincipal UserEntity user,
                                 HttpServletRequest request) {
        boolean staff = request.isUserInRole("ADMIN") || request.isUserInRole("SUPER_ADMIN");
        UUID provider = user!=null && user.getRole()==UserRole.SERVICE_PROVIDER ? user.getId() : null;
        // Access can be revoked by removing the photo or unpublishing its profile.
        return ResponseEntity.ok().contentType(MediaType.IMAGE_JPEG).cacheControl(CacheControl.noStore())
                .body(photos.read(photoId,staff,provider,size));
    }
}
