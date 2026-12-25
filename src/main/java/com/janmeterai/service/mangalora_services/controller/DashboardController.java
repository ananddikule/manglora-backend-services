package com.janmeterai.service.mangalora_services.controller;

import com.janmeterai.service.mangalora_services.serviceimpl.DashboardService;
import com.janmeterai.service.mangalora_services.serviceimpl.DashboardService.*;
import java.util.UUID;
import org.springframework.web.bind.annotation.*;
import static org.springframework.http.HttpStatus.CREATED;

@RestController
@RequestMapping("/api/dashboard")
public class DashboardController {
    private final DashboardService service;
    public DashboardController(DashboardService service){this.service=service;}

    @GetMapping
    Overview dashboard(){return service.overview();}

    @GetMapping("/bookings")
    Page bookings(@RequestParam(defaultValue="ALL") String filter,
                  @RequestParam(defaultValue="0") int page){
        return service.bookings(filter,page);
    }

    @PostMapping("/bookings") @ResponseStatus(CREATED)
    Booking add(@RequestBody Booking draft){return service.create(draft);}

    @PutMapping("/bookings/{id}/manager")
    Booking manager(@PathVariable UUID id,@RequestParam(required=false) UUID managerId,
                    @RequestParam(required=false) UUID expected){
        return service.manager(id,managerId,expected);
    }

    @PutMapping("/bookings/{id}/provider")
    Booking assign(@PathVariable UUID id,@RequestParam UUID linkId){return service.assign(id,linkId);}

    @PutMapping("/bookings/{id}/client")
    Booking linkClient(@PathVariable UUID id,@RequestParam UUID clientId,@RequestParam String expected){
        return service.linkClient(id,clientId,expected);
    }

    @PutMapping("/bookings/{id}/status")
    Booking change(@PathVariable UUID id,@RequestBody Change change){return service.change(id,change);}
}
