package com.janmeterai.service.mangalora_services.controller;

import com.janmeterai.service.mangalora_services.model.Changes;
import com.janmeterai.service.mangalora_services.model.Login;
import com.janmeterai.service.mangalora_services.service.LoginService;
import com.janmeterai.service.mangalora_services.serviceimpl.DashboardService;
import com.janmeterai.service.shared.UserEntity;
import com.nimbusds.jose.JOSEException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.BAD_REQUEST;

@RestController
@RequestMapping("/api/manager")
public class ManagerController {
    private final DashboardService dashboard;
    private final LoginService login;

    public ManagerController(DashboardService dashboard,LoginService login){
        this.dashboard=dashboard;
        this.login=login;
    }

    @GetMapping("/calendar")
    List<DashboardService.Event> calendar(@AuthenticationPrincipal UserEntity user){
        return dashboard.calendar(user.getId());
    }

    @PostMapping("/password")
    Login password(@AuthenticationPrincipal UserEntity user,@RequestBody Map<String,String> body,
                   @RequestHeader(value="X-Device-Name",required=false) String device)throws JOSEException{
        String current=body.get("currentPassword"),next=body.get("newPassword");
        if(!body.keySet().equals(Set.of("currentPassword","newPassword")) || current==null ||
                next==null || next.isBlank() || next.equals(current))throw new ResponseStatusException(BAD_REQUEST);
        return login.change(user,new Changes(null,null,null,null,current,next),device);
    }
}
