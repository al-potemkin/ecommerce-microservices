package com.sndbx.notification.repository;

import com.sndbx.notification.entity.Notification;
import com.sndbx.notification.entity.NotificationStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.Instant;
import java.util.List;

public interface NotificationRepository extends JpaRepository<Notification, String> {
    List<Notification> findTop20ByStatusAndNextAttemptAtLessThanEqualOrderByNextAttemptAt(
            NotificationStatus status, Instant now);
}
