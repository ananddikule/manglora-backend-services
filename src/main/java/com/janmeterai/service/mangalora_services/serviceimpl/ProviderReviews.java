package com.janmeterai.service.mangalora_services.serviceimpl;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import static org.springframework.http.HttpStatus.*;

/** Review data for a published service profile. Never expose client or booking identifiers. */
@Service
public class ProviderReviews {
    private static final int PAGE_SIZE=10;
    private final JdbcTemplate db;

    ProviderReviews(JdbcTemplate db){this.db=db;}

    record Summary(UUID link,double rating,int count,boolean canReview,boolean reviewed) {}
    public record Review(int rating,String comment,boolean mine,Instant createdAt) {}
    public record Page(double rating,int reviewCount,boolean canReview,boolean reviewed,
                       List<Review> reviews,boolean hasMore) {}

    // The authenticated account and exact completed booking are the only proof of eligibility.
    // Reuse the predicate in the INSERT, even when the app has just checked eligibility.
    private static final String COMPLETED = """
            EXISTS (SELECT 1 FROM dashboard_bookings b
                    JOIN app_users u ON u.id=b.client_id
                    WHERE b.client_id=? AND u.active AND u.role='APP_USER'
                      AND b.link_id=p.id AND b.service=p.service AND b.status='COMPLETED')
            """;

    Summary summary(String service,UUID id,UUID viewer){
        return db.query("""
            SELECT p.id, SUM(r.rating), COUNT(r.rating),
                   COUNT(CASE WHEN r.client_id=? THEN 1 END),
            """+COMPLETED+"""
            FROM provider_links p LEFT JOIN provider_reviews r ON r.link_id=p.id
            WHERE p.service=? AND p.profile_id=?
            GROUP BY p.id,p.service
            """,row->{
            if(!row.next())return new Summary(null,0,0,false,false);
            int count=row.getInt(3);
            double rating=count==0?0:BigDecimal.valueOf(row.getLong(2))
                    .divide(BigDecimal.valueOf(count),1,RoundingMode.HALF_UP).doubleValue();
            boolean reviewed=row.getInt(4)>0;
            return new Summary(row.getObject(1,UUID.class),rating,count,!reviewed && row.getBoolean(5),reviewed);
        },viewer,viewer,service,id);
    }

    Page page(String service,UUID id,UUID viewer,int offset){
        if(offset<0)throw new ResponseStatusException(BAD_REQUEST);
        Summary summary=summary(service,id,viewer);
        List<Review> rows=offset>=summary.count()?List.of():db.query("""
            SELECT rating,comment,client_id,created_at FROM provider_reviews
            WHERE link_id=? ORDER BY created_at DESC,client_id LIMIT ? OFFSET ?
            """,(row,i)->new Review(row.getInt(1),ContactMask.text(row.getString(2)),
                    row.getObject(3,UUID.class).equals(viewer),row.getTimestamp(4).toInstant()),
                    summary.link(),PAGE_SIZE,offset);
        return new Page(summary.rating(),summary.count(),summary.canReview(),summary.reviewed(),rows,
                rows.size()<summary.count()-offset);
    }

    Page add(String service,UUID id,UUID viewer,int rating,String comment){
        if(rating<1 || rating>5 || comment.length()>1000 || comment.indexOf(0)>=0)
            throw new ResponseStatusException(BAD_REQUEST);
        if(viewer==null)throw new ResponseStatusException(FORBIDDEN);
        try{
            int inserted=db.update("""
                INSERT INTO provider_reviews(link_id,client_id,rating,comment)
                SELECT p.id,?,?,? FROM provider_links p
                WHERE p.service=? AND p.profile_id=? AND
                """+COMPLETED,viewer,rating,ContactMask.text(comment.strip()),service,id,viewer);
            if(inserted!=1)throw new ResponseStatusException(FORBIDDEN,"Completed booking required");
        }catch(DuplicateKeyException duplicate){
            throw new ResponseStatusException(CONFLICT,"Already reviewed");
        }
        return page(service,id,viewer,0);
    }
}
