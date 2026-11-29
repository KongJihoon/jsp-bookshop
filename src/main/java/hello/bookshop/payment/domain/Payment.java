package hello.bookshop.payment.domain;

import hello.bookshop.payment.type.PaymentMethod;
import hello.bookshop.payment.type.PaymentStatus;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Payment {

    private Long paymentId;

    private Long orderId;

    private String tossOrderId;

    private String paymentKey;

    private Integer amount;

    private PaymentMethod paymentMethod;

    private PaymentStatus paymentStatus;

    private LocalDateTime approvedAt;

    private String failedReason;

    private String approvalIdempotencyKey;

    private String cancelIdempotencyKey;

    private LocalDateTime processingStartedAt;

    private String cancelReason;

    private int retryCount;

    private LocalDateTime nextRetryAt;

    private String lastErrorCode;

    private String lastErrorMessage;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

    @Builder(access = AccessLevel.PRIVATE)
    private Payment(Long orderId, String tossOrderId, Integer amount) {
        this.orderId = orderId;
        this.tossOrderId = tossOrderId;
        this.amount = amount;
        this.paymentStatus = PaymentStatus.READY;
        this.approvalIdempotencyKey = UUID.randomUUID().toString();
        this.cancelIdempotencyKey = UUID.randomUUID().toString();
        this.retryCount = 0;
    }

    public static Payment ready(Long orderId, String tossOrderId, Integer amount) {
        return Payment.builder()
                .orderId(orderId)
                .tossOrderId(tossOrderId)
                .amount(amount)
                .build();
    }
}
