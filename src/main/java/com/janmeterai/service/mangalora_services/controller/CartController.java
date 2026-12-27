package com.janmeterai.service.mangalora_services.controller;

import com.janmeterai.service.mangalora_services.serviceimpl.CartService;
import com.janmeterai.service.mangalora_services.serviceimpl.EventPlans;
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

    private final EventPlans events;
    public CartController(CartService cart,EventPlans events) {
        this.cart = cart;
        this.events = events;
    }

    public record Summary(String service, UUID id, List<Item> items) {}

    public record Basket(List<?> selections,int eventCount,List<EventPlans.Plan> events) {}

    @GetMapping
    ResponseEntity<?> items(@AuthenticationPrincipal UserEntity user,
                            @RequestParam(defaultValue="false") boolean summary,
                            @RequestHeader(value="X-Cart-Events",defaultValue="false") boolean includeEvents) {
        List<Provider> providers=cart.items(user.getId());
        List<?> rows=summary?providers.stream().map(row->new Summary(row.service(),row.id(),row.items())).toList():providers;
        var response=ResponseEntity.ok().cacheControl(CacheControl.noStore()).varyBy("X-Cart-Events");
        if(!includeEvents)return response.body(rows);
        if(summary)return response.body(new Basket(rows,events.cartCount(user.getId()),List.of()));
        var plans=events.list(user.getId(),true);
        return response.body(new Basket(rows,plans.size(),plans));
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
