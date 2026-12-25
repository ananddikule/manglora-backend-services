package com.janmeterai.service.mangalora_services.controller;

import com.janmeterai.service.mangalora_services.model.BrideGroomProfile;
import com.janmeterai.service.mangalora_services.model.BrideGroomDelta;
import com.janmeterai.service.mangalora_services.service.BrideGroomService;
import java.util.List;
import com.janmeterai.service.mangalora_services.serviceimpl.BrideGroomOptions;
import java.util.UUID;
import java.util.Map;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.ResponseEntity;
import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping("/api/bride-groom-services")
public class BrideGroomController {
    private final BrideGroomService service;
    private final BrideGroomOptions options;
    public BrideGroomController(BrideGroomService service,BrideGroomOptions options) { this.service = service; this.options=options; }

    @GetMapping("/options")
    public Map<String,List<String>> options(){return options.list();}

    @PostMapping("/options")
    public BrideGroomOptions.Option add(@RequestBody BrideGroomOptions.Option option){return options.add(option);}

    @GetMapping
    public List<BrideGroomProfile> list() { return service.list(); }

    @PostMapping("/sync")
    public BrideGroomDelta sync(@RequestBody Map<UUID,Long> known) { return service.sync(known); }

    @GetMapping("/{id}")
    public BrideGroomProfile get(@PathVariable UUID id) { return service.get(id); }

    @PostMapping @ResponseStatus(CREATED)
    public BrideGroomProfile create(@RequestBody BrideGroomProfile profile) { return service.create(profile); }

    @PutMapping("/{id}")
    public BrideGroomProfile update(@PathVariable UUID id, @RequestBody BrideGroomProfile profile) {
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
