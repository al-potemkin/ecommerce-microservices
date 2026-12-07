package com.sndbx.notification.repository;

import com.sndbx.notification.entity.Notification;
import com.sndbx.notification.entity.NotificationStatus;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;

public interface NotificationRepository extends JpaRepository<Notification, String> {
    @Query("""
            select n from Notification n
            where n.status = :status and n.nextAttemptAt <= :now
            order by n.nextAttemptAt
            """)
    List<Notification> findDue(@Param("status") NotificationStatus status,
                               @Param("now") Instant now,
                               Limit limit);
}
