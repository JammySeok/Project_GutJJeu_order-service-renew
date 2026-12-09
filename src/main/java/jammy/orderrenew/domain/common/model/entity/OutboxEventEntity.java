package jammy.orderrenew.domain.common.model.entity;

import jakarta.persistence.*;
import jammy.orderrenew.domain.common.model.enums.OutboxStatus;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;

@Getter
@Entity
@Table(name = "Outbox_Event")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class OutboxEventEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "Outbox_Event_IDX")
    private Long id;

    @Column(name = "Msg_Code", nullable = false, unique = true)
    private String msgCode;

    @Column(name = "Topic", nullable = false)
    private String topic;

    @Column(name = "Msg_Key", nullable = false)
    private String msgKey;

    @Column(name = "Payload", nullable = false, columnDefinition = "TEXT")
    private String payload;  // 메시지 JSON

    @Enumerated(EnumType.STRING)
    @Column(name = "Status", nullable = false, length = 20)
    private OutboxStatus status;

    @Column(name = "Sent_at")
    private LocalDateTime sentAt;

    @CreationTimestamp
    @Column(name = "Created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Builder
    public OutboxEventEntity(String msgCode, String topic, String msgKey, String payload) {
        this.msgCode = msgCode;
        this.topic = topic;
        this.msgKey = msgKey;
        this.payload = payload;
        this.status = OutboxStatus.PENDING;
    }

    // 발행 성공
    public void markSent() {
        this.status = OutboxStatus.SENT;
        this.sentAt = LocalDateTime.now();
    }
}