package com.janmeterai.service.mangalora_services.controller;

import com.janmeterai.service.mangalora_services.model.CakeProfile;
import com.janmeterai.service.mangalora_services.model.CakeDelta;
import com.janmeterai.service.mangalora_services.service.CakeService;
import java.util.List;
import com.janmeterai.service.mangalora_services.serviceimpl.CakeOptions;
import java.util.UUID;
import java.util.Map;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.ResponseEntity;
import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping("/api/cakes")
public class CakeController {
    private final CakeService service;
    private final CakeOptions options;
    public CakeController(CakeService service,CakeOptions options) { this.service = service; this.options=options; }

    @GetMapping("/options")
    public Map<String,List<String>> options(){return options.list();}

    @PostMapping("/options")
    public CakeOptions.Option add(@RequestBody CakeOptions.Option option){return options.add(option);}

    @GetMapping
    public List<CakeProfile> list() { return service.list(); }

    @PostMapping("/sync")
    public CakeDelta sync(@RequestBody Map<UUID,Long> known) { return service.sync(known); }

    @GetMapping("/{id}")
    public CakeProfile get(@PathVariable UUID id) { return service.get(id); }

    @PostMapping @ResponseStatus(CREATED)
    public CakeProfile create(@RequestBody CakeProfile profile) { return service.create(profile); }

    @PutMapping("/{id}")
    public CakeProfile update(@PathVariable UUID id, @RequestBody CakeProfile profile) {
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
