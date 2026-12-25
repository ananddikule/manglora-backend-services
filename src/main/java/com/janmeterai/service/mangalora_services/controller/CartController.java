package com.janmeterai.service.mangalora_services.controller;

import com.janmeterai.service.mangalora_services.serviceimpl.CartService;
import com.janmeterai.service.mangalora_services.serviceimpl.CartService.Item;
import com.janmeterai.service.mangalora_services.serviceimpl.CartService.Provider;
import com.janmeterai.service.shared.UserEntity;
import java.util.List;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import static org.springframework.http.HttpStatus.NO_CONTENT;

@RestController
@RequestMapping("/api/cart")
public class CartController {
    private final CartService cart;

    public CartController(CartService cart) {
        this.cart = cart;
    }

    public record Summary(String service, UUID id, List<Item> items) {}

    @GetMapping(params="summary=true")
    List<Summary> summary(@AuthenticationPrincipal UserEntity user) {
        return cart.items(user.getId()).stream().map(row->
                new Summary(row.service(),row.id(),row.items())).toList();
    }

    @GetMapping
    ResponseEntity<List<Provider>> items(@AuthenticationPrincipal UserEntity user) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(cart.items(user.getId()));
    }

    @PutMapping("/{service}/{id}")
    @ResponseStatus(NO_CONTENT)
    void add(@AuthenticationPrincipal UserEntity user, @PathVariable String service, @PathVariable UUID id,
             @RequestParam String group, @RequestParam String itemId, @RequestParam(defaultValue="") String variantId) {
        cart.add(user.getId(),service,id,new Item(group,itemId,variantId));
    }

    @DeleteMapping("/{service}/{id}")
    @ResponseStatus(NO_CONTENT)
    void remove(@AuthenticationPrincipal UserEntity user, @PathVariable String service, @PathVariable UUID id,
                @RequestParam String group, @RequestParam String itemId, @RequestParam(defaultValue="") String variantId) {
        cart.remove(user.getId(),service,id,new Item(group,itemId,variantId));
    }
}
