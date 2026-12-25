package com.janmeterai.service.mangalora_services.controller;

import com.janmeterai.service.mangalora_services.model.HallProfile;
import com.janmeterai.service.mangalora_services.model.HallDelta;
import com.janmeterai.service.mangalora_services.service.HallService;
import java.util.List;
import com.janmeterai.service.mangalora_services.serviceimpl.HallOptions;
import java.util.UUID;
import java.util.Map;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.ResponseEntity;
import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping("/api/halls")
public class HallController {
    private final HallService service;
    private final HallOptions options;
    public HallController(HallService service,HallOptions options) { this.service = service; this.options=options; }

    @GetMapping("/options")
    public Map<String,List<String>> options(){return options.list();}

    @PostMapping("/options")
    public HallOptions.Option add(@RequestBody HallOptions.Option option){return options.add(option);}

    @GetMapping
    public List<HallProfile> list() { return service.list(); }

    @PostMapping("/sync")
    public HallDelta sync(@RequestBody Map<UUID,Long> known) { return service.sync(known); }

    @GetMapping("/{id}")
    public HallProfile get(@PathVariable UUID id) { return service.get(id); }

    @PostMapping @ResponseStatus(CREATED)
    public HallProfile create(@RequestBody HallProfile profile) { return service.create(profile); }

    @PutMapping("/{id}")
    public HallProfile update(@PathVariable UUID id, @RequestBody HallProfile profile) {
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
