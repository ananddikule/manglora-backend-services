package com.janmeterai.service.mangalora_services.serviceimpl;

import com.janmeterai.service.mangalora_services.serviceimpl.PlanOptimizer.*;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;
import static org.springframework.http.HttpStatus.*;
import static com.janmeterai.service.mangalora_services.serviceimpl.Questionnaires.check;

/** Stateless navigation. Only positions in a fresh, server-priced catalogue can be excluded. */
final class PlanCursor {
    static final int SIZE=5;
    private static final int HEADER=32;
    private static final int MAX_BYTES=32*1024;
    private final List<List<Line>> groups;
    private final byte[] snapshot;
    private final byte[] prior;
    private final int rowBytes;

    PlanCursor(ObjectMapper json,Request event,Market market,String cursor){
        groups=market.groups();
        rowBytes=Integer.BYTES*groups.size();
        // Detect changed criteria, inventory, ordering or prices before interpreting any index.
        try{
            snapshot=MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(List.of(event,groups)));
        }catch(NoSuchAlgorithmException impossible){throw new IllegalStateException(impossible);}
        if(cursor==null){
            prior=snapshot;
            return;
        }
        check(cursor.length()<=((MAX_BYTES+2)/3)*4);
        try{
            prior=Base64.getUrlDecoder().decode(cursor);
        }catch(IllegalArgumentException malformed){throw new ResponseStatusException(BAD_REQUEST);}
        check(prior.length>HEADER && prior.length<=MAX_BYTES && (prior.length-HEADER)%(SIZE*rowBytes)==0);
        if(!Arrays.equals(snapshot,0,HEADER,prior,0,HEADER))throw new ResponseStatusException(CONFLICT);
    }

    List<List<Line>> previous(){
        var buffer=ByteBuffer.wrap(prior).position(HEADER);
        var rows=new LinkedHashSet<List<Line>>();
        while(buffer.hasRemaining()){
            var items=new ArrayList<Line>(groups.size());
            for(var group:groups){
                int position=buffer.getInt();
                check(position>=0 && position<group.size());
                items.add(group.get(position));
            }
            check(rows.add(List.copyOf(items)));
        }
        return List.copyOf(rows);
    }

    String append(List<Option> page){
        if(page.size()!=SIZE || prior.length+SIZE*rowBytes>MAX_BYTES)return null;
        var buffer=ByteBuffer.allocate(prior.length+SIZE*rowBytes).put(prior);
        for(Option option:page){
            for(int i=0;i<groups.size();i++){
                int position=groups.get(i).indexOf(option.items().get(i));
                if(position<0)throw new IllegalStateException("Plan missing from catalogue");
                buffer.putInt(position);
            }
        }
        return Base64.getUrlEncoder().withoutPadding().encodeToString(buffer.array());
    }
}
