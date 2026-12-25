package com.janmeterai.service.mangalora_services.repository;

import com.janmeterai.service.shared.PrintingEntity;
import java.util.UUID;
import java.util.List;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PrintingRepository extends JpaRepository<PrintingEntity, UUID> {
    interface Revision {
        UUID getId();
        Long getVersion();
    }

    @Query("select h.id as id, h.version as version from PrintingEntity h order by h.id")
    List<Revision> revisions();
}
