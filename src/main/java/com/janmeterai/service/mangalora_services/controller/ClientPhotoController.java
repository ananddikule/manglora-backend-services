package com.janmeterai.service.mangalora_services.controller;

import com.janmeterai.service.mangalora_services.serviceimpl.ClientPhotoService;
import com.janmeterai.service.shared.UserEntity;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

/** Only the current customer can read or replace their own photo. */
@RestController
@RequestMapping("/api/client/photo")
public class ClientPhotoController {
    private final ClientPhotoService photos;

    public ClientPhotoController(ClientPhotoService photos) {
        this.photos = photos;
    }

    @GetMapping(produces=MediaType.IMAGE_JPEG_VALUE)
    ResponseEntity<byte[]> read(@AuthenticationPrincipal UserEntity customer) {
        byte[] photo = photos.read(customer.getId());
        if (photo == null) return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
        return ResponseEntity.ok().contentType(MediaType.IMAGE_JPEG).cacheControl(CacheControl.noStore()).body(photo);
    }

    @PostMapping("/challenge")
    ResponseEntity<ClientPhotoService.Challenge> challenge(@AuthenticationPrincipal UserEntity customer,
                                                          @RequestAttribute UUID sessionId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(photos.challenge(customer.getId(),sessionId));
    }

    @PutMapping(value="/{id}",consumes=MediaType.IMAGE_JPEG_VALUE)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void replace(@AuthenticationPrincipal UserEntity customer, @RequestAttribute UUID sessionId,
                 @PathVariable UUID id, HttpServletRequest request) throws IOException {
        photos.replace(customer.getId(),sessionId,id,request.getContentLengthLong(),request.getInputStream());
    }
}
