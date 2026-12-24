package com.handymanhub.audit.repository;

import com.handymanhub.audit.model.AuditEvent;
import org.springframework.data.repository.Repository;

import java.util.List;

// Repository, not JpaRepository: the audit log offers no update or delete.
public interface AuditEventRepository extends Repository<AuditEvent, Long> {

    AuditEvent save(AuditEvent event);

    List<AuditEvent> findByEntityTypeAndEntityIdOrderByIdAsc(String entityType, String entityId);
}
