package com.janmeterai.service.mangalora_services.repository;

import com.janmeterai.service.shared.DecoratorEntity;
import java.util.UUID;
import java.util.List;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DecoratorRepository extends JpaRepository<DecoratorEntity, UUID> {
    interface Revision {
        UUID getId();
        Long getVersion();
    }

    @Query("select h.id as id, h.version as version from DecoratorEntity h order by h.id")
    List<Revision> revisions();
}
