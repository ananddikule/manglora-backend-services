package com.janmeterai.service.mangalora_services.controller;

import com.janmeterai.service.mangalora_services.model.AnchorProfile;
import com.janmeterai.service.mangalora_services.model.AnchorDelta;
import com.janmeterai.service.mangalora_services.service.AnchorService;
import java.util.List;
import com.janmeterai.service.mangalora_services.serviceimpl.AnchorOptions;
import java.util.UUID;
import java.util.Map;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.ResponseEntity;
import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping("/api/event-anchors")
public class AnchorController {
    private final AnchorService service;
    private final AnchorOptions options;
    public AnchorController(AnchorService service,AnchorOptions options) { this.service = service; this.options=options; }

    @GetMapping("/options")
    public Map<String,List<String>> options(){return options.list();}

    @PostMapping("/options")
    public AnchorOptions.Option add(@RequestBody AnchorOptions.Option option){return options.add(option);}

    @GetMapping
    public List<AnchorProfile> list() { return service.list(); }

    @PostMapping("/sync")
    public AnchorDelta sync(@RequestBody Map<UUID,Long> known) { return service.sync(known); }

    @GetMapping("/{id}")
    public AnchorProfile get(@PathVariable UUID id) { return service.get(id); }

    @PostMapping @ResponseStatus(CREATED)
    public AnchorProfile create(@RequestBody AnchorProfile profile) { return service.create(profile); }

    @PutMapping("/{id}")
    public AnchorProfile update(@PathVariable UUID id, @RequestBody AnchorProfile profile) {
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
