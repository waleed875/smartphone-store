package com.smartphonestore.audit;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
public class AuditService {
    private final AuditLogRepository repository;

    public AuditService(AuditLogRepository repository) {
        this.repository = repository;
    }

    @Transactional(propagation = Propagation.REQUIRED)
    public void log(UUID actorUserId, String action, String entityType, String entityId,
                    String oldValue, String newValue, String ipAddress) {
        repository.save(new AuditLog(actorUserId, action, entityType, entityId,
                oldValue, newValue, ipAddress));
    }
}
