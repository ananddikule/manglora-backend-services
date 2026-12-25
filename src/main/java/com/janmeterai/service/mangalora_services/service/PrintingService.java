package com.janmeterai.service.mangalora_services.service;

import com.janmeterai.service.mangalora_services.model.PrintingProfile;
import com.janmeterai.service.mangalora_services.model.PrintingDelta;
import java.util.List;
import java.util.UUID;
import java.util.Map;

public interface PrintingService {
    List<PrintingProfile> list();
    PrintingDelta sync(Map<UUID,Long> known);
    PrintingProfile get(UUID id);
    PrintingProfile create(PrintingProfile profile);
    PrintingProfile update(UUID id, PrintingProfile profile);
    void delete(UUID id, long version);
}
