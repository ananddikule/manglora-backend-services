package com.janmeterai.service.mangalora_services.repository;

import com.janmeterai.service.shared.CakeEntity;
import java.util.UUID;
import java.util.List;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CakeRepository extends JpaRepository<CakeEntity, UUID> {
    interface Revision {
        UUID getId();
        Long getVersion();
    }

    @Query("select h.id as id, h.version as version from CakeEntity h order by h.id")
    List<Revision> revisions();
}
