package com.janmeterai.service.mangalora_services.controller;

import com.janmeterai.service.mangalora_services.model.DjSoundProfile;
import com.janmeterai.service.mangalora_services.model.DjSoundDelta;
import com.janmeterai.service.mangalora_services.service.DjSoundService;
import java.util.List;
import com.janmeterai.service.mangalora_services.serviceimpl.DjSoundOptions;
import java.util.UUID;
import java.util.Map;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.ResponseEntity;
import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping("/api/dj-sound-services")
public class DjSoundController {
    private final DjSoundService service;
    private final DjSoundOptions options;
    public DjSoundController(DjSoundService service,DjSoundOptions options) { this.service = service; this.options=options; }

    @GetMapping("/options")
    public Map<String,List<String>> options(){return options.list();}

    @PostMapping("/options")
    public DjSoundOptions.Option add(@RequestBody DjSoundOptions.Option option){return options.add(option);}

    @GetMapping
    public List<DjSoundProfile> list() { return service.list(); }

    @PostMapping("/sync")
    public DjSoundDelta sync(@RequestBody Map<UUID,Long> known) { return service.sync(known); }

    @GetMapping("/{id}")
    public DjSoundProfile get(@PathVariable UUID id) { return service.get(id); }

    @PostMapping @ResponseStatus(CREATED)
    public DjSoundProfile create(@RequestBody DjSoundProfile profile) { return service.create(profile); }

    @PutMapping("/{id}")
    public DjSoundProfile update(@PathVariable UUID id, @RequestBody DjSoundProfile profile) {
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
