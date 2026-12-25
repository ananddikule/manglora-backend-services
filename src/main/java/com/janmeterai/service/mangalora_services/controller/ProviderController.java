package com.janmeterai.service.mangalora_services.controller;

import com.janmeterai.service.mangalora_services.serviceimpl.ProviderService;
import com.janmeterai.service.mangalora_services.serviceimpl.ProviderService.*;
import com.janmeterai.service.mangalora_services.model.*;
import com.janmeterai.service.mangalora_services.service.LoginService;
import com.janmeterai.service.shared.UserEntity;
import com.nimbusds.jose.JOSEException;
import java.time.LocalDate;
import java.util.*;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import static org.springframework.http.HttpStatus.NO_CONTENT;

@RestController
@RequestMapping("/api")
public class ProviderController {
    private final ProviderService service;
    private final LoginService login;
    public ProviderController(ProviderService service,LoginService login){this.service=service;this.login=login;}

    @GetMapping("/provider-links")
    List<Link> directory(@RequestParam String service){return this.service.directory(service);}

    @PutMapping("/provider-links") @ResponseStatus(NO_CONTENT)
    void assign(@RequestBody Assignment data){service.assign(data);}

    @GetMapping("/provider/profiles")
    List<Link> mine(@AuthenticationPrincipal UserEntity user){return service.mine(user.getId());}

    @GetMapping("/provider/profiles/{id}")
    CalendarData portal(@AuthenticationPrincipal UserEntity user,@PathVariable UUID id){
        return service.portal(user.getId(),id);
    }

    @PutMapping("/provider/profiles/{id}/blocks/{day}") @ResponseStatus(NO_CONTENT)
    void block(@AuthenticationPrincipal UserEntity user,@PathVariable UUID id,@PathVariable LocalDate day,
               @RequestParam boolean blocked){service.block(user.getId(),id,day,blocked);}

    @PostMapping("/provider/account")
    Login change(@AuthenticationPrincipal UserEntity user,@RequestBody Changes d,
                 @RequestHeader(value="X-Device-Name",required=false) String device)throws JOSEException{
        return login.change(user,new Changes(null,d.email(),null,d.mobile(),d.currentPassword(),d.newPassword()),device);
    }
}
