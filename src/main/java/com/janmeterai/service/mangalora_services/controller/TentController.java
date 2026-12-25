package com.janmeterai.service.mangalora_services.controller;

import com.janmeterai.service.mangalora_services.model.TentProfile;
import com.janmeterai.service.mangalora_services.model.TentDelta;
import com.janmeterai.service.mangalora_services.service.TentService;
import java.util.List;
import com.janmeterai.service.mangalora_services.serviceimpl.TentOptions;
import java.util.UUID;
import java.util.Map;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.ResponseEntity;
import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping("/api/tent-providers")
public class TentController {
    private final TentService service;
    private final TentOptions options;
    public TentController(TentService service,TentOptions options) { this.service = service; this.options=options; }

    @GetMapping("/options")
    public Map<String,List<String>> options(){return options.list();}

    @PostMapping("/options")
    public TentOptions.Option add(@RequestBody TentOptions.Option option){return options.add(option);}

    @GetMapping
    public List<TentProfile> list() { return service.list(); }

    @PostMapping("/sync")
    public TentDelta sync(@RequestBody Map<UUID,Long> known) { return service.sync(known); }

    @GetMapping("/{id}")
    public TentProfile get(@PathVariable UUID id) { return service.get(id); }

    @PostMapping @ResponseStatus(CREATED)
    public TentProfile create(@RequestBody TentProfile profile) { return service.create(profile); }

    @PutMapping("/{id}")
    public TentProfile update(@PathVariable UUID id, @RequestBody TentProfile profile) {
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
