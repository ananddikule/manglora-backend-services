package com.janmeterai.service.mangalora_services.controller;

import com.janmeterai.service.mangalora_services.model.TransportProfile;
import com.janmeterai.service.mangalora_services.model.TransportDelta;
import com.janmeterai.service.mangalora_services.service.TransportService;
import java.util.List;
import com.janmeterai.service.mangalora_services.serviceimpl.TransportOptions;
import java.util.UUID;
import java.util.Map;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.ResponseEntity;
import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping("/api/transportation")
public class TransportController {
    private final TransportService service;
    private final TransportOptions options;
    public TransportController(TransportService service,TransportOptions options) { this.service = service; this.options=options; }

    @GetMapping("/options")
    public Map<String,List<String>> options(){return options.list();}

    @PostMapping("/options")
    public TransportOptions.Option add(@RequestBody TransportOptions.Option option){return options.add(option);}

    @GetMapping
    public List<TransportProfile> list() { return service.list(); }

    @PostMapping("/sync")
    public TransportDelta sync(@RequestBody Map<UUID,Long> known) { return service.sync(known); }

    @GetMapping("/{id}")
    public TransportProfile get(@PathVariable UUID id) { return service.get(id); }

    @PostMapping @ResponseStatus(CREATED)
    public TransportProfile create(@RequestBody TransportProfile profile) { return service.create(profile); }

    @PutMapping("/{id}")
    public TransportProfile update(@PathVariable UUID id, @RequestBody TransportProfile profile) {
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
