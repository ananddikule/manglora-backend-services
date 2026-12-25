package com.janmeterai.service.mangalora_services.controller;

import com.janmeterai.service.mangalora_services.model.PrintingProfile;
import com.janmeterai.service.mangalora_services.model.PrintingDelta;
import com.janmeterai.service.mangalora_services.service.PrintingService;
import java.util.List;
import com.janmeterai.service.mangalora_services.serviceimpl.PrintingOptions;
import java.util.UUID;
import java.util.Map;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.ResponseEntity;
import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping("/api/printing-services")
public class PrintingController {
    private final PrintingService service;
    private final PrintingOptions options;
    public PrintingController(PrintingService service,PrintingOptions options) { this.service = service; this.options=options; }

    @GetMapping("/options")
    public Map<String,List<String>> options(){return options.list();}

    @PostMapping("/options")
    public PrintingOptions.Option add(@RequestBody PrintingOptions.Option option){return options.add(option);}

    @GetMapping
    public List<PrintingProfile> list() { return service.list(); }

    @PostMapping("/sync")
    public PrintingDelta sync(@RequestBody Map<UUID,Long> known) { return service.sync(known); }

    @GetMapping("/{id}")
    public PrintingProfile get(@PathVariable UUID id) { return service.get(id); }

    @PostMapping @ResponseStatus(CREATED)
    public PrintingProfile create(@RequestBody PrintingProfile profile) { return service.create(profile); }

    @PutMapping("/{id}")
    public PrintingProfile update(@PathVariable UUID id, @RequestBody PrintingProfile profile) {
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
