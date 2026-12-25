package com.janmeterai.service.mangalora_services.controller;

import com.janmeterai.service.mangalora_services.model.MakeupProfile;
import com.janmeterai.service.mangalora_services.model.MakeupDelta;
import com.janmeterai.service.mangalora_services.service.MakeupService;
import java.util.List;
import com.janmeterai.service.mangalora_services.serviceimpl.MakeupOptions;
import java.util.UUID;
import java.util.Map;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.ResponseEntity;
import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping("/api/makeup-artists")
public class MakeupController {
    private final MakeupService service;
    private final MakeupOptions options;
    public MakeupController(MakeupService service,MakeupOptions options) { this.service = service; this.options=options; }

    @GetMapping("/options")
    public Map<String,List<String>> options(){return options.list();}

    @PostMapping("/options")
    public MakeupOptions.Option add(@RequestBody MakeupOptions.Option option){return options.add(option);}

    @GetMapping
    public List<MakeupProfile> list() { return service.list(); }

    @PostMapping("/sync")
    public MakeupDelta sync(@RequestBody Map<UUID,Long> known) { return service.sync(known); }

    @GetMapping("/{id}")
    public MakeupProfile get(@PathVariable UUID id) { return service.get(id); }

    @PostMapping @ResponseStatus(CREATED)
    public MakeupProfile create(@RequestBody MakeupProfile profile) { return service.create(profile); }

    @PutMapping("/{id}")
    public MakeupProfile update(@PathVariable UUID id, @RequestBody MakeupProfile profile) {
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
