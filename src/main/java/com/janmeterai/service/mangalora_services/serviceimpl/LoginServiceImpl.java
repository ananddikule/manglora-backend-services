package com.janmeterai.service.mangalora_services.serviceimpl;

import com.janmeterai.service.mangalora_services.auth.JwtAccess;
import com.janmeterai.service.mangalora_services.model.Account;
import com.janmeterai.service.mangalora_services.model.Changes;
import com.janmeterai.service.mangalora_services.model.Credentials;
import com.janmeterai.service.mangalora_services.model.Details;
import com.janmeterai.service.mangalora_services.model.Device;
import com.janmeterai.service.mangalora_services.model.DeviceHistory;
import com.janmeterai.service.mangalora_services.model.Login;
import com.janmeterai.service.mangalora_services.model.LoginHistoryEntry;
import com.janmeterai.service.mangalora_services.model.Refresh;
import com.janmeterai.service.mangalora_services.repository.UserRepository;
import com.janmeterai.service.mangalora_services.service.DeviceSessions;
import com.janmeterai.service.mangalora_services.service.LoginHistory;
import com.janmeterai.service.mangalora_services.service.LoginService;
import com.janmeterai.service.shared.UserEntity;
import com.janmeterai.service.shared.UserRole;
import com.nimbusds.jose.JOSEException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import static com.janmeterai.service.mangalora_services.utils.AccountValidation.*;
import static org.springframework.http.HttpStatus.*;

@Service
public class LoginServiceImpl implements LoginService {
    private final JwtAccess tokens;
    private final DeviceSessions sessions;
    private final LoginHistory history;
    private final UserRepository users;
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(12);
    private final String dummy = encoder.encode(UUID.randomUUID().toString());

    LoginServiceImpl(JwtAccess tokens, UserRepository users, DeviceSessions sessions, LoginHistory history) {
        this.history=history;
        this.sessions = sessions;
        this.tokens = tokens;
        this.users = users;
    }

    private String hash(String password) {
        check(password != null && password.length() >= 8 && password.getBytes(StandardCharsets.UTF_8).length <= 72);
        return encoder.encode(password);
    }

    private UserEntity create(Details d, UserRole role, boolean active) {
        contact(d);
        var user = new UserEntity(d.fullName(),d.username(),d.email(),d.mobile(),hash(d.password()),role);
        user.setActive(active);
        return users.saveAndFlush(user);
    }

    private UserEntity loginAccount(String input) {
        String key=loginName(input);
        if(key.isEmpty() || key.length()>254)return null;
        if(key.contains("@"))return users.findByEmail(key).orElse(null);
        String number=key.replaceAll("[ ()-]","");
        if(number.matches("[+]?[0-9]{7,15}")){
            // A legacy numeric username or a differently formatted duplicate may
            // identify a second account. Never select one by order or password.
            var matches=users.findAllByUsernameOrMobileIn(key,mobileAliases(canonicalMobile(number)));
            return matches.size()==1 ? matches.get(0) : null;
        }
        var user=users.findByUsername(key).orElse(null);
        if(user!=null && user.getRole()==UserRole.APP_USER && internalClientHandle(key))return null;
        return user;
    }

    @Override
    public Login login(Credentials credentials, String device) throws JOSEException {
        var user = loginAccount(credentials.username());
        String password = credentials.password();
        if (password == null || password.getBytes(StandardCharsets.UTF_8).length > 72
                || !encoder.matches(password, user == null ? dummy : user.passwordHash())
                || user == null || !user.isActive()) {
            if(user!=null)history.record(UUID.randomUUID(),user,user.isActive()?"FAILED":"DISABLED",device,
                    java.time.Instant.now(),null);
            throw new ResponseStatusException(UNAUTHORIZED);
        }
        return tokens.issue(sessions.open(user,device,"LOGIN"));
    }

    @Override
    public UUID laterLogin(UUID user, UUID current) {
        return history.laterLogin(user,current);
    }

    @Override
    public Login refresh(Refresh input) throws JOSEException {
        var grant=sessions.rotate(input.refreshToken());
        if(grant==null)throw new ResponseStatusException(UNAUTHORIZED);
        return tokens.issue(grant);
    }

    @Override
    public List<DeviceHistory> historyDevices(UUID user, UUID sessionId, int page) {
        check(page>=0);
        return history.devices(user,sessionId,page);
    }

    @Override
    public List<LoginHistoryEntry> history(UUID user, UUID sessionId, int page, UUID anchor) {
        check(page>=0);
        return history.page(user,sessionId,page,anchor);
    }

    @Override
    public void report(UserEntity user, UUID sessionId, UUID id) {
        check(!id.equals(sessionId));
        if(!history.report(user.getId(),id))throw new ResponseStatusException(NOT_FOUND);
        sessions.revoke(user.getId(),id,"REPORTED");
    }

    @Override
    public List<Device> devices(UserEntity user, UUID sessionId) {
        return sessions.list(user,sessionId);
    }

    @Override
    public void revoke(UserEntity user, UUID sessionId, UUID id) {
        sessions.logoutDevice(user,sessionId,id);
    }

    @Override
    public void logout(UserEntity user, UUID sessionId) {
        sessions.logoutDevice(user,sessionId,null);
    }

    @Override
    @org.springframework.transaction.annotation.Transactional(rollbackFor = Exception.class)
    public Login change(UserEntity actor, Changes d, String device) throws JOSEException {
        UserEntity self=users.findLockedById(actor.getId()).orElseThrow(()->new ResponseStatusException(UNAUTHORIZED));
        if(!self.isActive() || self.getRole()!=actor.getRole() || self.getAuthVersion()!=actor.getAuthVersion())
            throw new ResponseStatusException(UNAUTHORIZED);
        if(d.currentPassword()==null || d.currentPassword().getBytes(StandardCharsets.UTF_8).length>72
                || !encoder.matches(d.currentPassword(),self.passwordHash()))
            throw new ResponseStatusException(FORBIDDEN);
        String username=d.username()==null?self.getUsername():loginName(d.username());
        String email=d.email()==null?self.getEmail():loginName(d.email());
        String mobile=d.mobile()==null?self.getMobile():clean(d.mobile());
        String name=d.fullName()==null?self.getFullName():clean(d.fullName());
        contact(new Details(username,name,mobile,email,null,null,null));
        if(self.getRole()==UserRole.APP_USER){
            check(d.username()==null && d.fullName()==null);
            if(d.newPassword()!=null && !d.newPassword().isEmpty())
                check(!d.newPassword().isBlank() && !d.newPassword().equals(d.currentPassword()));
            if(!canonicalMobile(mobile).equals(canonicalMobile(self.getMobile()))){
                mobile=canonicalMobile(mobile);
                if(users.existsByMobileIn(mobileAliases(mobile)))throw new ResponseStatusException(CONFLICT);
            }else mobile=self.getMobile();
        }
        String replacement=d.newPassword()==null||d.newPassword().isEmpty()?null:hash(d.newPassword());
        check(replacement!=null || !name.equals(self.getFullName()) || !mobile.equals(self.getMobile())
                || !username.equals(self.getUsername()) || !email.equals(self.getEmail()));
        self.updateContact(name,email,mobile);
        self.changeLogin(username,email,replacement);
        UserEntity saved=users.saveAndFlush(self);
        sessions.revokeAll(saved.getId(),"ACCOUNT_UPDATED");
        return tokens.issue(sessions.open(saved,device,"ACCOUNT_UPDATED"));
    }

    @Override
    public List<Account> directory(Boolean clients) { return users.directory(clients,UserRole.APP_USER); }

    private UserEntity editable(UUID id) {
        UserEntity user=users.findLockedById(id).orElseThrow(()->new ResponseStatusException(NOT_FOUND));
        check(user.getRole()!=UserRole.SUPER_ADMIN);
        return user;
    }

    @Override
    @org.springframework.transaction.annotation.Transactional
    public Account setActive(UUID id, boolean active) {
        UserEntity user=editable(id);
        user.setActive(active);
        return saveAccount(user);
    }

    @Override
    public Account add(Details d) {
        check(d.role()!=null && d.role()!=UserRole.SUPER_ADMIN);
        return Account.of(create(d,d.role(),!Boolean.FALSE.equals(d.active())));
    }

    @Override
    @org.springframework.transaction.annotation.Transactional
    public Account edit(UUID id, Details d) {
        UserEntity user=editable(id);
        check(user.getUsername().equals(loginName(d.username())));
        contact(d);
        if(user.getRole()==UserRole.APP_USER)check(user.getFullName().equals(clean(d.fullName())));
        user.updateContact(d.fullName(),d.email(),d.mobile());
        if(d.active()!=null)user.setActive(d.active());
        return saveAccount(user);
    }

    private Account saveAccount(UserEntity user) {
        UserEntity saved=users.saveAndFlush(user);
        if(!saved.isActive())sessions.revokeAll(saved.getId(),"DEACTIVATED");
        return Account.of(saved);
    }
}
