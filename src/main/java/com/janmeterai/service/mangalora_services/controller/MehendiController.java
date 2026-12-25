package com.janmeterai.service.mangalora_services.controller;

import com.janmeterai.service.mangalora_services.model.MehendiProfile;
import com.janmeterai.service.mangalora_services.model.MehendiDelta;
import com.janmeterai.service.mangalora_services.service.MehendiService;
import java.util.List;
import com.janmeterai.service.mangalora_services.serviceimpl.MehendiOptions;
import java.util.UUID;
import java.util.Map;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.ResponseEntity;
import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping("/api/mehendi")
public class MehendiController {
    private final MehendiService service;
    private final MehendiOptions options;
    public MehendiController(MehendiService service,MehendiOptions options) { this.service = service; this.options=options; }

    @GetMapping("/options")
    public Map<String,List<String>> options(){return options.list();}

    @PostMapping("/options")
    public MehendiOptions.Option add(@RequestBody MehendiOptions.Option option){return options.add(option);}

    @GetMapping
    public List<MehendiProfile> list() { return service.list(); }

    @PostMapping("/sync")
    public MehendiDelta sync(@RequestBody Map<UUID,Long> known) { return service.sync(known); }

    @GetMapping("/{id}")
    public MehendiProfile get(@PathVariable UUID id) { return service.get(id); }

    @PostMapping @ResponseStatus(CREATED)
    public MehendiProfile create(@RequestBody MehendiProfile profile) { return service.create(profile); }

    @PutMapping("/{id}")
    public MehendiProfile update(@PathVariable UUID id, @RequestBody MehendiProfile profile) {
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
