package com.janmeterai.service.mangalora_services.serviceimpl;

import com.janmeterai.service.mangalora_services.model.HallProfile.Data;
import com.janmeterai.service.mangalora_services.serviceimpl.PublicProfileService.Key;
import com.janmeterai.service.mangalora_services.serviceimpl.PublicProfileService.Profile;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.BAD_REQUEST;
import static org.springframework.http.HttpStatus.NOT_FOUND;

@Service
public class CartService {
    public record Item(String group, String itemId, String variantId) {
        public Item {
            if (invalid(group,96) || invalid(itemId,256) || variantId==null
                    || !variantId.isEmpty() && invalid(variantId,256))
                throw new ResponseStatusException(BAD_REQUEST,"Invalid cart selection");
        }

        private static boolean invalid(String value, int limit) {
            return value==null || value.isBlank() || value.length()>limit || value.indexOf(0)>=0;
        }

        boolean available(Profile profile) {
            return CartCatalog.accepts(profile.service(),profile.data(),group,itemId,variantId);
        }
    }

    public record Provider(String service, UUID id, String name, String city, String address,
                           Data data, List<Item> items, boolean contactVisible) {}

    private final JdbcTemplate db;
    private final PublicProfileService profiles;

    public CartService(JdbcTemplate db, PublicProfileService profiles) {
        this.db=db;
        this.profiles=profiles;
    }

    @Transactional(readOnly=true, isolation=Isolation.REPEATABLE_READ)
    public List<Provider> items(UUID user) {
        // Persist only references. Resolve current public details, visibility and pricing
        // from one consistent snapshot, including when several items share a provider.
        Map<Key,List<Item>> selections=new LinkedHashMap<>();
        db.query("""
                SELECT service,profile_id,item_group,item_id,variant_id FROM customer_cart_selections
                WHERE user_id=? ORDER BY added_at DESC,service,profile_id,item_group,item_id,variant_id
                """,(RowCallbackHandler) row->{
            Key key=new Key(row.getString("service"),row.getObject("profile_id",UUID.class));
            selections.computeIfAbsent(key,k->new ArrayList<>()).add(new Item(
                    row.getString("item_group"),row.getString("item_id"),row.getString("variant_id")));
        },user);
        Map<Key,Profile> current=profiles.batch(selections.keySet(),user);
        List<Provider> result=new ArrayList<>();
        selections.forEach((key,items)->{
            Profile profile=current.get(key);
            if (profile==null) return;
            List<Item> visible=items.stream().filter(item->item.available(profile)).toList();
            if (visible.isEmpty()) return;
            var listing=ExploreService.listing(key.service(),key.id(),profile.demo(),profile.data());
            if (listing!=null) result.add(new Provider(key.service(),key.id(),listing.name(),listing.city(),
                    listing.address(),profile.data(),visible,profile.contactVisible()));
        });
        return result;
    }

    @Transactional
    public void add(UUID user, String category, UUID id, Item item) {
        String service=ExploreService.serviceKey(category);
        if (!item.available(profiles.forSelection(service,id)))
            throw new ResponseStatusException(NOT_FOUND,"Selection unavailable");
        db.update("""
                INSERT INTO customer_cart_selections(user_id,service,profile_id,item_group,item_id,variant_id)
                VALUES(?,?,?,?,?,?) ON CONFLICT DO NOTHING
                """,user,service,id,item.group(),item.itemId(),item.variantId());
    }

    @Transactional
    public void remove(UUID user, String category, UUID id, Item item) {
        // Customers can still remove a selection after it is withdrawn or renamed.
        db.update("""
                DELETE FROM customer_cart_selections WHERE user_id=? AND service=? AND profile_id=?
                AND item_group=? AND item_id=? AND variant_id=?
                """,user,ExploreService.serviceKey(category),id,item.group(),item.itemId(),item.variantId());
    }
}
