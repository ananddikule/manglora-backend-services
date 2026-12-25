package com.janmeterai.service.mangalora_services.serviceimpl;

import com.janmeterai.service.shared.RegistrationOtp;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name="manglora.otp.publish",matchIfMissing=true)
public class OtpPublisher {
    private final JdbcTemplate db;
    private final KafkaTemplate<String,String> kafka;
    public OtpPublisher(JdbcTemplate db,KafkaTemplate<String,String> kafka){this.db=db;this.kafka=kafka;}

    @Scheduled(fixedDelay=2000)
    public void publish(){
        long now=System.currentTimeMillis();
        var ids=db.queryForList("""
            SELECT o.id FROM signup_outbox o JOIN pending_signup p ON p.id=o.signup_id
            WHERE NOT o.delivered AND o.retry_at<=? AND p.expires_at>? AND p.attempts<5 AND NOT p.dev_only
            ORDER BY o.retry_at LIMIT 50
            """,UUID.class,now,now);
        for(UUID id:ids){
            if(db.update("UPDATE signup_outbox SET retry_at=? WHERE id=? AND retry_at<=? AND NOT delivered",
                    now+45000,id,now)!=1)continue;
            try{
                kafka.send(RegistrationOtp.TOPIC,id.toString(),id.toString()).get(8,TimeUnit.SECONDS);
            }catch(InterruptedException e){Thread.currentThread().interrupt();return;}
            catch(Exception e){
                org.slf4j.LoggerFactory.getLogger(getClass()).warn("OTP queue unavailable. Delivery will retry.");
                return;
            }
        }
    }
}
