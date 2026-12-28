package com.janmeterai.service.mangalora_services.controller;

import com.janmeterai.service.mangalora_services.model.Account;
import com.janmeterai.service.mangalora_services.model.Changes;
import com.janmeterai.service.mangalora_services.model.Credentials;
import com.janmeterai.service.mangalora_services.model.Details;
import com.janmeterai.service.mangalora_services.model.Device;
import com.janmeterai.service.mangalora_services.model.DeviceHistory;
import com.janmeterai.service.mangalora_services.model.Login;
import com.janmeterai.service.mangalora_services.model.LoginHistoryEntry;
import com.janmeterai.service.mangalora_services.model.Refresh;
import com.janmeterai.service.mangalora_services.service.LoginService;
import com.janmeterai.service.shared.UserEntity;
import com.nimbusds.jose.JOSEException;
import com.janmeterai.service.mangalora_services.serviceimpl.SignupService;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.HandlerMapping;
import java.util.List;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping("/api")
public class LoginApi {
    private static final Logger log = LoggerFactory.getLogger(LoginApi.class);
    private final LoginService service;

    private final SignupService signup;
    LoginApi(LoginService service,SignupService signup) {
        this.signup=signup;
        this.service = service;
    }

    @PostMapping("/auth/login")
    Login login(@RequestBody Credentials credentials, @RequestHeader(value="X-Device-Name",required=false) String device) throws JOSEException {
        return service.login(credentials, device);
    }

    @GetMapping("/auth/me")
    Account me(@AuthenticationPrincipal UserEntity user,@RequestAttribute UUID sessionId,
               jakarta.servlet.http.HttpServletResponse response) {
        UUID later=service.laterLogin(user.getId(),sessionId);
        if(later!=null)response.setHeader("X-Later-Login",later.toString());
        return Account.of(user);
    }

    @PostMapping("/auth/refresh")
    Login refresh(@RequestBody Refresh input) throws JOSEException {
        return service.refresh(input);
    }

    // Only the super-admin route supplies a path variable. Self-service requests always use the principal.
    @GetMapping(value={"/auth/history","/users/{id}/history"}, params="grouped=true")
    List<DeviceHistory> historyDevices(@AuthenticationPrincipal UserEntity user, @RequestAttribute UUID sessionId,
                                        @PathVariable(required=false) UUID id, @RequestParam(defaultValue="0") int page,
                                        @RequestParam(required=false) UUID device) {
        if(device!=null)throw new ResponseStatusException(BAD_REQUEST);
        return service.historyDevices(id==null?user.getId():id,sessionId,page);
    }

    @GetMapping({"/auth/history","/users/{id}/history"})
    List<LoginHistoryEntry> history(@AuthenticationPrincipal UserEntity user, @RequestAttribute UUID sessionId,
                                     @PathVariable(required=false) UUID id, @RequestParam(defaultValue="0") int page,
                                     @RequestParam(required=false) UUID device) {
        return service.history(id==null?user.getId():id,sessionId,page,device);
    }

    @PostMapping("/auth/history/{id}/report") @ResponseStatus(NO_CONTENT)
    void report(@AuthenticationPrincipal UserEntity user,@RequestAttribute UUID sessionId,@PathVariable UUID id) {
        service.report(user, sessionId, id);
    }

    @GetMapping("/auth/sessions")
    List<Device> devices(@AuthenticationPrincipal UserEntity user,@RequestAttribute UUID sessionId) {
        return service.devices(user, sessionId);
    }

    @DeleteMapping("/auth/sessions/{id}") @ResponseStatus(NO_CONTENT)
    void revoke(@AuthenticationPrincipal UserEntity user,@RequestAttribute UUID sessionId,@PathVariable UUID id) {
        service.revoke(user, sessionId, id);
    }

    @PostMapping("/auth/logout") @ResponseStatus(NO_CONTENT)
    void logout(@AuthenticationPrincipal UserEntity user,@RequestAttribute UUID sessionId) {
        service.logout(user, sessionId);
    }

    @PostMapping({"/auth/account","/client/account"})
    Login change(@AuthenticationPrincipal UserEntity actor, @RequestBody Changes d,
            @RequestHeader(value="X-Device-Name",required=false) String device) throws JOSEException {
        return service.change(actor, d, device);
    }

    @PostMapping("/auth/register") @ResponseStatus(ACCEPTED)
    SignupService.Challenge register(@RequestBody Details d,HttpServletRequest request) {
        return signup.start(d,request.getRemoteAddr());
    }

    @PostMapping("/auth/register/resend") @ResponseStatus(ACCEPTED)
    SignupService.Challenge resend(@RequestBody SignupService.Resend request){
        return signup.resend(request);
    }

    @PostMapping("/auth/register/verify")
    Login verify(@RequestBody SignupService.Verification input,
                 @RequestHeader(value="X-Device-Name",required=false) String device)throws JOSEException{
        return signup.verify(input,device);
    }

    @GetMapping("/users")
    List<Account> directory(@RequestParam(required=false) Boolean clients) {
        return service.directory(clients);
    }

    record StatusChange(Boolean active) {}

    @PutMapping("/users/{id}/status")
    Account status(@PathVariable UUID id, @RequestBody StatusChange change) {
        if(change.active()==null) throw new ResponseStatusException(BAD_REQUEST);
        return service.setActive(id,change.active());
    }

    @PostMapping("/users")
    Account add(@RequestBody Details d) {
        return service.add(d);
    }

    @PutMapping("/users/{id}")
    Account edit(@PathVariable UUID id, @RequestBody Details d) {
        return service.edit(id, d);
    }

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<Void> rejected(ResponseStatusException failure, HttpServletRequest request) {
        // Log only the route template. Never log usernames, request bodies or headers.
        log.warn("{} {} returned HTTP {}", request.getMethod(),
                request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE),
                failure.getStatusCode().value());
        return ResponseEntity.status(failure.getStatusCode()).headers(failure.getHeaders()).build();
    }

    @ExceptionHandler(DataIntegrityViolationException.class) @ResponseStatus(CONFLICT)
    void conflict() {}
}
