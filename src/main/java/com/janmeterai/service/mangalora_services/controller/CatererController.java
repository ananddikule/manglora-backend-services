package com.janmeterai.service.mangalora_services.controller;

import com.janmeterai.service.mangalora_services.model.CatererProfile;
import com.janmeterai.service.mangalora_services.model.CatererDelta;
import com.janmeterai.service.mangalora_services.service.CatererService;
import java.util.List;
import com.janmeterai.service.mangalora_services.serviceimpl.CatererOptions;
import java.util.UUID;
import java.util.Map;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.ResponseEntity;
import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping("/api/caterers")
public class CatererController {
    private final CatererService service;
    private final CatererOptions options;
    public CatererController(CatererService service,CatererOptions options) { this.service = service; this.options=options; }

    @GetMapping("/options")
    public Map<String,List<String>> options(){return options.list();}

    @PostMapping("/options")
    public CatererOptions.Option add(@RequestBody CatererOptions.Option option){return options.add(option);}

    @GetMapping
    public List<CatererProfile> list() { return service.list(); }

    @PostMapping("/sync")
    public CatererDelta sync(@RequestBody Map<UUID,Long> known) { return service.sync(known); }

    @GetMapping("/{id}")
    public CatererProfile get(@PathVariable UUID id) { return service.get(id); }

    @PostMapping @ResponseStatus(CREATED)
    public CatererProfile create(@RequestBody CatererProfile profile) { return service.create(profile); }

    @PutMapping("/{id}")
    public CatererProfile update(@PathVariable UUID id, @RequestBody CatererProfile profile) {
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
