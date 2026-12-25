package com.janmeterai.service.mangalora_services.controller;

import com.janmeterai.service.mangalora_services.model.DecoratorProfile;
import com.janmeterai.service.mangalora_services.model.DecoratorDelta;
import com.janmeterai.service.mangalora_services.service.DecoratorService;
import java.util.List;
import com.janmeterai.service.mangalora_services.serviceimpl.DecoratorOptions;
import java.util.UUID;
import java.util.Map;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.ResponseEntity;
import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping("/api/decorators")
public class DecoratorController {
    private final DecoratorService service;
    private final DecoratorOptions options;
    public DecoratorController(DecoratorService service,DecoratorOptions options) { this.service = service; this.options=options; }

    @GetMapping("/options")
    public Map<String,List<String>> options(){return options.list();}

    @PostMapping("/options")
    public DecoratorOptions.Option add(@RequestBody DecoratorOptions.Option option){return options.add(option);}

    @GetMapping
    public List<DecoratorProfile> list() { return service.list(); }

    @PostMapping("/sync")
    public DecoratorDelta sync(@RequestBody Map<UUID,Long> known) { return service.sync(known); }

    @GetMapping("/{id}")
    public DecoratorProfile get(@PathVariable UUID id) { return service.get(id); }

    @PostMapping @ResponseStatus(CREATED)
    public DecoratorProfile create(@RequestBody DecoratorProfile profile) { return service.create(profile); }

    @PutMapping("/{id}")
    public DecoratorProfile update(@PathVariable UUID id, @RequestBody DecoratorProfile profile) {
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
