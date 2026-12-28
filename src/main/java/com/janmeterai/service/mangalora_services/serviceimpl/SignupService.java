package com.janmeterai.service.mangalora_services.serviceimpl;

import com.janmeterai.service.mangalora_services.model.*;
import com.janmeterai.service.mangalora_services.repository.UserRepository;
import com.janmeterai.service.mangalora_services.service.DeviceSessions;
import com.janmeterai.service.mangalora_services.auth.JwtAccess;
import com.janmeterai.service.shared.*;
import com.janmeterai.service.shared.RegistrationOtp.Channel;
import com.nimbusds.jose.JOSEException;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import static com.janmeterai.service.mangalora_services.utils.AccountValidation.*;
import static org.springframework.http.HttpStatus.*;

@Service
public class SignupService {
    public record Challenge(UUID challengeId,boolean emailRequired,int expiresIn,int resendAfter){}
    public record Verification(UUID challengeId,String otp,String emailOtp){}
    public record Resend(UUID challengeId){}
    private record Pending(UUID id,String username,String name,String mobile,String email,String hash,
                           int generation,int attempts,long sent,long expiry,boolean emailRequired,boolean dev){}
    private final JdbcTemplate db;
    private final UserRepository users;
    private final DeviceSessions sessions;
    private final JwtAccess tokens;
    private final boolean dev,email;
    private final String key;
    private final BCryptPasswordEncoder encoder=new BCryptPasswordEncoder(12);
    public SignupService(JdbcTemplate db,UserRepository users,DeviceSessions sessions,JwtAccess tokens,Environment env){
        this.db=db;this.users=users;this.sessions=sessions;this.tokens=tokens;
        Set<String> profiles=Set.copyOf(Arrays.asList(env.getActiveProfiles()));
        dev=profiles.equals(Set.of("dev")) ||
                (profiles.equals(Set.of("dev","kubernetes")) &&
                        env.getProperty("manglora.otp.test-mode",Boolean.class,false));
        email=!dev&&env.getProperty("manglora.otp.email",Boolean.class,true);
        key=env.getProperty("manglora.otp.key","");
    }
    @Scheduled(fixedDelay=60000)
    public void cleanup(){
        long now=System.currentTimeMillis();
        db.update("DELETE FROM pending_signup WHERE expires_at<=?",now);
        db.update("DELETE FROM signup_limits WHERE reset_at<=?",now);
    }
    private void queue(UUID id,int generation,boolean mail){
        if(dev)return;
        for(Channel channel:Channel.values()){
            if(channel==Channel.EMAIL&&!mail)continue;
            db.update("INSERT INTO signup_outbox(id,signup_id,generation,channel,retry_at) VALUES(?,?,?,?,0)",
                UUID.randomUUID(),id,generation,channel.name());
        }
    }
    @Transactional
    public Challenge start(Details d,String source){
        signupContact(d);
        check(d.password()!=null&&!d.password().isBlank()&&d.password().length()>=8&&d.password().getBytes(StandardCharsets.UTF_8).length<=72);
        UUID id=UUID.randomUUID();
        if(!dev){
            try{RegistrationOtp.code(key,id,1,Channel.WHATSAPP);}
            catch(IllegalStateException|IllegalArgumentException e){throw new ResponseStatusException(SERVICE_UNAVAILABLE);}
        }
        String mobile=canonicalMobile(d.mobile()),address=loginName(d.email()),user=newClientHandle();
        long now=System.currentTimeMillis();
        db.update("DELETE FROM signup_limits WHERE source=? AND reset_at<=?",source,now);
        if(db.update("UPDATE signup_limits SET requests=requests+1 WHERE source=? AND requests<15",source)==0){
            if(!db.queryForList("SELECT source FROM signup_limits WHERE source=?",String.class,source).isEmpty())
                throw new ResponseStatusException(TOO_MANY_REQUESTS);
            db.update("INSERT INTO signup_limits(source,reset_at,requests) VALUES(?,?,1)",source,now+3600000);
        }
        if(users.findByEmail(address).isPresent()||
            users.existsByMobileIn(mobileAliases(mobile)))
            throw new ResponseStatusException(CONFLICT);
        // An OTP issued in the other mode must be replaced with a fresh challenge.
        // Deleting its pending row also removes any queued deliveries.
        db.update("""
            DELETE FROM pending_signup WHERE (expires_at<=? OR dev_only<>?)
              AND (mobile=? OR email=?)
            """,now,dev,mobile,address);
        if(!db.queryForList("SELECT id FROM pending_signup WHERE mobile=? OR email=?",UUID.class,mobile,address).isEmpty())
            throw new ResponseStatusException(TOO_MANY_REQUESTS);
        db.update("""
            INSERT INTO pending_signup(id,username,full_name,email,mobile,password_hash,dev_only,email_required,generation,attempts,sent_at,expires_at)
            VALUES(?,?,?,?,?,?,?,?,1,0,?,?)
            """,id,user,clean(d.fullName()),address,mobile,encoder.encode(d.password()),dev,email,now,now+300000);
        queue(id,1,email);
        return new Challenge(id,email,300,60);
    }
    private Pending lock(UUID id){
        check(id!=null);
        Pending p=db.query("SELECT * FROM pending_signup WHERE id=? FOR UPDATE",(r,i)->new Pending(id,
            r.getString("username"),r.getString("full_name"),r.getString("mobile"),r.getString("email"),
            r.getString("password_hash"),r.getInt("generation"),r.getInt("attempts"),r.getLong("sent_at"),
            r.getLong("expires_at"),r.getBoolean("email_required"),r.getBoolean("dev_only")),id)
            .stream().findFirst().orElseThrow(()->new ResponseStatusException(GONE));
        if(p.dev()!=dev||p.expiry()<=System.currentTimeMillis())throw new ResponseStatusException(GONE);
        if(p.attempts()>=5)throw new ResponseStatusException(TOO_MANY_REQUESTS);
        return p;
    }
    @Transactional
    public Challenge resend(Resend request){
        Pending p=lock(request.challengeId());
        long now=System.currentTimeMillis();
        if(now-p.sent()<60000||p.generation()>=3)throw new ResponseStatusException(TOO_MANY_REQUESTS);
        db.update("UPDATE pending_signup SET generation=generation+1,sent_at=?,expires_at=? WHERE id=?",now,now+300000,p.id());
        db.update("DELETE FROM signup_outbox WHERE signup_id=?",p.id());
        queue(p.id(),p.generation()+1,p.emailRequired());
        return new Challenge(p.id(),p.emailRequired(),300,60);
    }
    private boolean matches(Pending p,Channel channel,String input){
        if(input==null||!input.matches("[0-9]{6}"))return false;
        String expected=dev?"000000":RegistrationOtp.code(key,p.id(),p.generation(),channel);
        return MessageDigest.isEqual(expected.getBytes(StandardCharsets.US_ASCII),input.getBytes(StandardCharsets.US_ASCII));
    }
    public static class InvalidCode extends ResponseStatusException{
        InvalidCode(){super(UNPROCESSABLE_CONTENT);}
    }
    @Transactional(rollbackFor=Exception.class,noRollbackFor=InvalidCode.class)
    public Login verify(Verification v,String device)throws JOSEException{
        Pending p=lock(v.challengeId());
        boolean ok=matches(p,Channel.WHATSAPP,v.otp());
        if(p.emailRequired())ok&=matches(p,Channel.EMAIL,v.emailOtp());
        if(!ok){
            db.update("UPDATE pending_signup SET attempts=attempts+1 WHERE id=?",p.id());
            throw new InvalidCode();
        }
        // A contact can be assigned to another account while the OTP is pending.
        if(users.existsByMobileIn(mobileAliases(p.mobile())))throw new ResponseStatusException(CONFLICT);
        UserEntity user=users.saveAndFlush(new UserEntity(p.name(),p.username(),p.email(),p.mobile(),p.hash(),UserRole.APP_USER));
        db.update("DELETE FROM pending_signup WHERE id=?",p.id());
        return tokens.issue(sessions.open(user,device,"REGISTERED"));
    }
}
