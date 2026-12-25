package com.janmeterai.service.mangalora_services.repository;

import com.janmeterai.service.shared.TransportEntity;
import java.util.UUID;
import java.util.List;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TransportRepository extends JpaRepository<TransportEntity, UUID> {
    interface Revision {
        UUID getId();
        Long getVersion();
    }

    @Query("select h.id as id, h.version as version from TransportEntity h order by h.id")
    List<Revision> revisions();
}
