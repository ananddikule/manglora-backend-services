package com.janmeterai.service.mangalora_services.repository;

import com.janmeterai.service.shared.CatererEntity;
import java.util.UUID;
import java.util.List;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CatererRepository extends JpaRepository<CatererEntity, UUID> {
    interface Revision {
        UUID getId();
        Long getVersion();
    }

    @Query("select h.id as id, h.version as version from CatererEntity h order by h.id")
    List<Revision> revisions();
}
