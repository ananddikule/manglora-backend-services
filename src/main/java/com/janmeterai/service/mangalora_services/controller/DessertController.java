package com.janmeterai.service.mangalora_services.controller;

import com.janmeterai.service.mangalora_services.model.DessertProfile;
import com.janmeterai.service.mangalora_services.model.DessertDelta;
import com.janmeterai.service.mangalora_services.service.DessertService;
import java.util.List;
import com.janmeterai.service.mangalora_services.serviceimpl.DessertOptions;
import java.util.UUID;
import java.util.Map;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.ResponseEntity;
import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping("/api/desserts")
public class DessertController {
    private final DessertService service;
    private final DessertOptions options;
    public DessertController(DessertService service,DessertOptions options) { this.service = service; this.options=options; }

    @GetMapping("/options")
    public Map<String,List<String>> options(){return options.list();}

    @PostMapping("/options")
    public DessertOptions.Option add(@RequestBody DessertOptions.Option option){return options.add(option);}

    @GetMapping
    public List<DessertProfile> list() { return service.list(); }

    @PostMapping("/sync")
    public DessertDelta sync(@RequestBody Map<UUID,Long> known) { return service.sync(known); }

    @GetMapping("/{id}")
    public DessertProfile get(@PathVariable UUID id) { return service.get(id); }

    @PostMapping @ResponseStatus(CREATED)
    public DessertProfile create(@RequestBody DessertProfile profile) { return service.create(profile); }

    @PutMapping("/{id}")
    public DessertProfile update(@PathVariable UUID id, @RequestBody DessertProfile profile) {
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
