package com.janmeterai.service.mangalora_services.controller;

import com.janmeterai.service.mangalora_services.model.FurnitureProfile;
import com.janmeterai.service.mangalora_services.model.FurnitureDelta;
import com.janmeterai.service.mangalora_services.service.FurnitureService;
import java.util.List;
import com.janmeterai.service.mangalora_services.serviceimpl.FurnitureOptions;
import java.util.UUID;
import java.util.Map;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.ResponseEntity;
import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping("/api/furniture")
public class FurnitureController {
    private final FurnitureService service;
    private final FurnitureOptions options;
    public FurnitureController(FurnitureService service,FurnitureOptions options) { this.service = service; this.options=options; }

    @GetMapping("/options")
    public Map<String,List<String>> options(){return options.list();}

    @PostMapping("/options")
    public FurnitureOptions.Option add(@RequestBody FurnitureOptions.Option option){return options.add(option);}

    @GetMapping
    public List<FurnitureProfile> list() { return service.list(); }

    @PostMapping("/sync")
    public FurnitureDelta sync(@RequestBody Map<UUID,Long> known) { return service.sync(known); }

    @GetMapping("/{id}")
    public FurnitureProfile get(@PathVariable UUID id) { return service.get(id); }

    @PostMapping @ResponseStatus(CREATED)
    public FurnitureProfile create(@RequestBody FurnitureProfile profile) { return service.create(profile); }

    @PutMapping("/{id}")
    public FurnitureProfile update(@PathVariable UUID id, @RequestBody FurnitureProfile profile) {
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
