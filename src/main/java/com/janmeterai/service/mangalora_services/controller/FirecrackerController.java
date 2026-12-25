package com.janmeterai.service.mangalora_services.controller;

import com.janmeterai.service.mangalora_services.model.FirecrackerProfile;
import com.janmeterai.service.mangalora_services.model.FirecrackerDelta;
import com.janmeterai.service.mangalora_services.service.FirecrackerService;
import java.util.List;
import com.janmeterai.service.mangalora_services.serviceimpl.FirecrackerOptions;
import java.util.UUID;
import java.util.Map;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.ResponseEntity;
import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping("/api/firecracker-services")
public class FirecrackerController {
    private final FirecrackerService service;
    private final FirecrackerOptions options;
    public FirecrackerController(FirecrackerService service,FirecrackerOptions options) { this.service = service; this.options=options; }

    @GetMapping("/options")
    public Map<String,List<String>> options(){return options.list();}

    @PostMapping("/options")
    public FirecrackerOptions.Option add(@RequestBody FirecrackerOptions.Option option){return options.add(option);}

    @GetMapping
    public List<FirecrackerProfile> list() { return service.list(); }

    @PostMapping("/sync")
    public FirecrackerDelta sync(@RequestBody Map<UUID,Long> known) { return service.sync(known); }

    @GetMapping("/{id}")
    public FirecrackerProfile get(@PathVariable UUID id) { return service.get(id); }

    @PostMapping @ResponseStatus(CREATED)
    public FirecrackerProfile create(@RequestBody FirecrackerProfile profile) { return service.create(profile); }

    @PutMapping("/{id}")
    public FirecrackerProfile update(@PathVariable UUID id, @RequestBody FirecrackerProfile profile) {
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
