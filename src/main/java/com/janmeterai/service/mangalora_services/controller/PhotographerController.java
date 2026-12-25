package com.janmeterai.service.mangalora_services.controller;

import com.janmeterai.service.mangalora_services.model.PhotographerProfile;
import com.janmeterai.service.mangalora_services.model.PhotographerDelta;
import com.janmeterai.service.mangalora_services.service.PhotographerService;
import java.util.List;
import com.janmeterai.service.mangalora_services.serviceimpl.PhotographerOptions;
import java.util.UUID;
import java.util.Map;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.ResponseEntity;
import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping("/api/photographers")
public class PhotographerController {
    private final PhotographerService service;
    private final PhotographerOptions options;
    public PhotographerController(PhotographerService service,PhotographerOptions options) { this.service = service; this.options=options; }

    @GetMapping("/options")
    public Map<String,List<String>> options(){return options.list();}

    @PostMapping("/options")
    public PhotographerOptions.Option add(@RequestBody PhotographerOptions.Option option){return options.add(option);}

    @GetMapping
    public List<PhotographerProfile> list() { return service.list(); }

    @PostMapping("/sync")
    public PhotographerDelta sync(@RequestBody Map<UUID,Long> known) { return service.sync(known); }

    @GetMapping("/{id}")
    public PhotographerProfile get(@PathVariable UUID id) { return service.get(id); }

    @PostMapping @ResponseStatus(CREATED)
    public PhotographerProfile create(@RequestBody PhotographerProfile profile) { return service.create(profile); }

    @PutMapping("/{id}")
    public PhotographerProfile update(@PathVariable UUID id, @RequestBody PhotographerProfile profile) {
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
