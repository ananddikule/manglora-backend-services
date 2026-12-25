package com.janmeterai.service.mangalora_services.repository;

import com.janmeterai.service.shared.FurnitureEntity;
import java.util.UUID;
import java.util.List;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.JpaRepository;

public interface FurnitureRepository extends JpaRepository<FurnitureEntity, UUID> {
    interface Revision {
        UUID getId();
        Long getVersion();
    }

    @Query("select h.id as id, h.version as version from FurnitureEntity h order by h.id")
    List<Revision> revisions();
}
