package com.janmeterai.service.mangalora_services.controller;

import com.janmeterai.service.mangalora_services.model.AccommodationProfile;
import com.janmeterai.service.mangalora_services.model.AccommodationDelta;
import com.janmeterai.service.mangalora_services.service.AccommodationService;
import java.util.List;
import com.janmeterai.service.mangalora_services.serviceimpl.AccommodationOptions;
import java.util.UUID;
import java.util.Map;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.ResponseEntity;
import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping("/api/accommodation")
public class AccommodationController {
    private final AccommodationService service;
    private final AccommodationOptions options;
    public AccommodationController(AccommodationService service,AccommodationOptions options) { this.service = service; this.options=options; }

    @GetMapping("/options")
    public Map<String,List<String>> options(){return options.list();}

    @PostMapping("/options")
    public AccommodationOptions.Option add(@RequestBody AccommodationOptions.Option option){return options.add(option);}

    @GetMapping
    public List<AccommodationProfile> list() { return service.list(); }

    @PostMapping("/sync")
    public AccommodationDelta sync(@RequestBody Map<UUID,Long> known) { return service.sync(known); }

    @GetMapping("/{id}")
    public AccommodationProfile get(@PathVariable UUID id) { return service.get(id); }

    @PostMapping @ResponseStatus(CREATED)
    public AccommodationProfile create(@RequestBody AccommodationProfile profile) { return service.create(profile); }

    @PutMapping("/{id}")
    public AccommodationProfile update(@PathVariable UUID id, @RequestBody AccommodationProfile profile) {
        return service.update(id,profile);
    }

    @DeleteMapping("/{id}") @ResponseStatus(NO_CONTENT)
    public void delete(@PathVariable UUID id, @RequestParam long version) { service.delete(id,version); }

    @ExceptionHandler({OptimisticLockingFailureException.class,DataIntegrityViolationException.class})
    @ResponseStatus(CONFLICT)
    void conflict() {}

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<Void> rejected(ResponseStatusException ex) {
        return ResponseEntity.status(ex.getStatusCode()).build();
    }
}
